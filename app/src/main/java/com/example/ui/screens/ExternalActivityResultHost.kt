package com.example.ui.screens

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.system.AppWidgetConfigurePolicy
import com.example.system.BoundWidgetProviderIdentity
import com.example.system.ConfigureActivityResultOutcome
import com.example.system.ConfigureLaunchFailureOutcome
import com.example.system.InstalledWidgetProviderEntry
import com.example.system.MissingBindStateCleanupOutcome
import com.example.system.PendingAppWidgetBindPayload
import com.example.system.PendingExternalRequestCodec
import com.example.system.PendingWidgetBindReconciler
import com.example.system.PendingWidgetBindStore

private const val KEY_POLAROID_PICK = "papermatrix_polaroid_pick"
private const val KEY_MUSIC_COVER_PICK = "papermatrix_music_cover_pick"
private const val KEY_WIDGET_BIND = "papermatrix_widget_bind"
private const val KEY_WIDGET_CONFIGURE = "papermatrix_widget_configure"

private const val KEY_REG_RCS = "KEY_COMPONENT_ACTIVITY_REGISTERED_RCS"
private const val KEY_REG_KEYS = "KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS"
private const val KEY_REG_LAUNCHED = "KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS"
private const val KEY_REG_PENDING = "KEY_COMPONENT_ACTIVITY_PENDING_RESULTS"

/**
 * 桌面外部 ActivityResult 协调器（拍立得选图、音乐封面选图、系统小组件授权与配置）：
 * - 发起外部小组件授权或配置前，先将待处理的 `appWidgetId` 与在途请求码映射持久化至设备本地 [PendingWidgetBindStore]；
 * - 对已授权并正在异步落盘提交的 `appWidgetId` 通过 `rememberSaveable` 与调用方串行核对共同保护，防止重建期间误删；
 * - 若已用桌面布局读取失败，直接跳过残留清理以保护在用组件；
 * - 仅在系统宿主确认 `deleteAppWidgetId` 成功后才移除待办并提示已清理，删除失败时保留待办记录以便稍后重试；
 * - 提交前强制复核系统 `appWidgetId` 绑定提供方一致性与目标贴板存在性，校验不通过立即回收 ID 并提示失败。
 */
@Stable
class PaperMatrixExternalResultController internal constructor(
    private val launchPolaroidAction: (widgetId: String) -> Unit,
    private val launchMusicCoverAction: () -> Unit,
    private val beginBindPayloadAction: (
        payload: PendingAppWidgetBindPayload,
        boundImmediately: Boolean,
        bindIntent: Intent?
    ) -> Unit,
    private val beginBindEntryAction: (
        targetPageId: String,
        entry: InstalledWidgetProviderEntry,
        printFrame: Boolean,
        desaturate: Boolean
    ) -> Unit
) {
    fun launchPolaroidPicker(widgetId: String) = launchPolaroidAction(widgetId)

    fun launchMusicCoverPicker() = launchMusicCoverAction()

    fun beginBindSystemWidget(
        targetPageId: String,
        entry: InstalledWidgetProviderEntry,
        printFrame: Boolean,
        desaturate: Boolean
    ) = beginBindEntryAction(targetPageId, entry, printFrame, desaturate)

    internal fun beginBindSystemWidgetPayload(
        payload: PendingAppWidgetBindPayload,
        boundImmediately: Boolean,
        bindIntent: Intent?
    ) = beginBindPayloadAction(payload, boundImmediately, bindIntent)
}

@Stable
private class KeyedActivityResultLauncher<I> {
    var delegate: ActivityResultLauncher<I>? = null

    fun launch(input: I) {
        val launcher = checkNotNull(delegate) { "ActivityResultLauncher has not been initialized" }
        launcher.launch(input)
    }
}

@Composable
private fun <I, O> rememberKeyedActivityResultLauncher(
    registry: ActivityResultRegistry,
    registryKey: String,
    contract: ActivityResultContract<I, O>,
    onResult: (O) -> Unit
): KeyedActivityResultLauncher<I> {
    val currentOnResult by rememberUpdatedState(onResult)
    val currentContract = remember(registryKey) { contract }
    val holder = remember(registryKey) { KeyedActivityResultLauncher<I>() }

    DisposableEffect(registry, registryKey, currentContract) {
        val registered = registry.register(registryKey, currentContract) { output ->
            currentOnResult(output)
        }
        holder.delegate = registered
        onDispose {
            registered.unregister()
            holder.delegate = null
        }
    }
    return holder
}

private fun decodeWidgetIdSet(raw: String): Set<Int> {
    if (raw.isBlank()) return emptySet()
    return raw.split(',')
        .mapNotNull { it.trim().toIntOrNull() }
        .filter { it >= 0 }
        .toSet()
}

private fun encodeWidgetIdSet(ids: Set<Int>): String {
    if (ids.isEmpty()) return ""
    return ids.filter { it >= 0 }.sorted().joinToString(",")
}

private fun captureRegistryRequestCode(registry: ActivityResultRegistry, key: String): Int? {
    val snapshot = Bundle()
    registry.onSaveInstanceState(snapshot)
    val keys = snapshot.getStringArrayList(KEY_REG_KEYS) ?: return null
    val rcs = snapshot.getIntegerArrayList(KEY_REG_RCS) ?: return null
    val idx = keys.indexOf(key)
    if (idx < 0 || idx >= rcs.size) return null
    return rcs[idx]
}

@Suppress("DEPRECATION")
private fun restoreRegistryMappingsIfBundleLost(
    registry: ActivityResultRegistry,
    store: PendingWidgetBindStore
) {
    val persisted = store.getLaunchedRegistryMappings()
    if (persisted.isEmpty()) return

    val probe = Bundle()
    registry.onSaveInstanceState(probe)
    val existingKeys = probe.getStringArrayList(KEY_REG_KEYS) ?: ArrayList()
    val existingRcs = probe.getIntegerArrayList(KEY_REG_RCS) ?: ArrayList()
    val existingLaunched = probe.getStringArrayList(KEY_REG_LAUNCHED) ?: ArrayList()
    val existingPending = probe.getBundle(KEY_REG_PENDING) ?: Bundle()

    val existingKeySet = existingKeys.toSet()
    val missing = persisted.filter { (key, rc) -> key !in existingKeySet && rc >= 0 }
    if (missing.isEmpty()) return

    val mergedKeys = ArrayList(existingKeys)
    val mergedRcs = ArrayList(existingRcs)
    val mergedLaunched = ArrayList(existingLaunched)
    missing.forEach { (key, rc) ->
        mergedKeys.add(key)
        mergedRcs.add(rc)
        if (key !in mergedLaunched) {
            mergedLaunched.add(key)
        }
    }

    val restoreBundle = Bundle().apply {
        putIntegerArrayList(KEY_REG_RCS, mergedRcs)
        putStringArrayList(KEY_REG_KEYS, mergedKeys)
        putStringArrayList(KEY_REG_LAUNCHED, mergedLaunched)
        putBundle(KEY_REG_PENDING, existingPending)
    }
    registry.onRestoreInstanceState(restoreBundle)
}

@Composable
internal fun rememberPaperMatrixExternalResultController(
    onImportPolaroidPhoto: (widgetId: String, uri: Uri) -> Unit,
    onImportMusicCover: (Uri) -> Unit,
    onCheckWidgetBinding: (appWidgetId: Int) -> BoundWidgetProviderIdentity?,
    onVerifyTargetBoardExists: (pageId: String, onResult: (Boolean) -> Unit) -> Unit,
    onCreateConfigureIntent: (appWidgetId: Int) -> Intent?,
    onIsConfigurationRequired: (appWidgetId: Int) -> Boolean,
    onCommitSystemWidget: (PendingAppWidgetBindPayload) -> Unit,
    onDeleteAppWidgetId: (Int) -> Unit,
    onScheduleJumpPage: (String) -> Unit,
    onNotifyUser: (String) -> Unit,
    onAllocateAppWidgetId: () -> Int,
    onBindIfAllowed: (appWidgetId: Int, entry: InstalledWidgetProviderEntry) -> Boolean,
    onCreateBindIntent: (appWidgetId: Int, entry: InstalledWidgetProviderEntry) -> Intent,
    onGetCommittedWidgetIds: (onResult: (Set<Int>?) -> Unit) -> Unit = { it(emptySet()) },
    clearPendingOnCommit: Boolean = true
): PaperMatrixExternalResultController {
    val context = LocalContext.current
    val pendingBindStore = remember(context) { PendingWidgetBindStore(context) }
    val sessionRecycledIds = remember { mutableSetOf<Int>() }
    val sessionPreservedCommittedIds = remember { mutableSetOf<Int>() }

    val registryOwner = checkNotNull(LocalActivityResultRegistryOwner.current) {
        "No ActivityResultRegistryOwner was provided via LocalActivityResultRegistryOwner"
    }
    val registry = registryOwner.activityResultRegistry

    // 在注册 4 个固定键启动器之前，若因完整 Bundle 丢失导致 ActivityResultRegistry 未恢复映射，则补回在途请求码映射
    remember(registry, pendingBindStore) {
        restoreRegistryMappingsIfBundleLost(registry, pendingBindStore)
        true
    }

    val latestImportPolaroid by rememberUpdatedState(onImportPolaroidPhoto)
    val latestImportMusicCover by rememberUpdatedState(onImportMusicCover)
    val latestCheckBinding by rememberUpdatedState(onCheckWidgetBinding)
    val latestVerifyBoard by rememberUpdatedState(onVerifyTargetBoardExists)
    val latestCreateConfigureIntent by rememberUpdatedState(onCreateConfigureIntent)
    val latestIsConfigRequired by rememberUpdatedState(onIsConfigurationRequired)
    val latestCommitWidget by rememberUpdatedState(onCommitSystemWidget)
    val latestDeleteWidgetId by rememberUpdatedState(onDeleteAppWidgetId)
    val latestScheduleJump by rememberUpdatedState(onScheduleJumpPage)
    val latestNotify by rememberUpdatedState(onNotifyUser)
    val latestAllocateId by rememberUpdatedState(onAllocateAppWidgetId)
    val latestBindIfAllowed by rememberUpdatedState(onBindIfAllowed)
    val latestCreateBindIntent by rememberUpdatedState(onCreateBindIntent)
    val latestGetCommittedWidgetIds by rememberUpdatedState(onGetCommittedWidgetIds)

    // 无条件在根部注册 rememberSaveable，早于任何 Loading/Ready 分支恢复
    var pendingPolaroidWidgetId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingWidgetBindEncoded by rememberSaveable { mutableStateOf("") }
    // 已授权并正在异步落盘的 appWidgetId 集合，防止落盘期间 Activity 重建触发启动核对误删
    var inFlightCommitIdsRaw by rememberSaveable { mutableStateOf("") }

    fun attemptDeleteWidgetId(appWidgetId: Int): Boolean {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || appWidgetId < 0) return false
        return runCatching {
            latestDeleteWidgetId(appWidgetId)
            true
        }.getOrDefault(false)
    }

    fun deleteAndClearPending(appWidgetId: Int): Boolean {
        val deleted = attemptDeleteWidgetId(appWidgetId)
        if (deleted) {
            pendingBindStore.removePendingWidgetId(appWidgetId)
        }
        return deleted
    }

    fun commitWidgetAndSyncPending(payload: PendingAppWidgetBindPayload) {
        if (clearPendingOnCommit) {
            pendingBindStore.removePendingWidgetId(payload.appWidgetId)
        } else {
            val updated = decodeWidgetIdSet(inFlightCommitIdsRaw) + payload.appWidgetId
            inFlightCommitIdsRaw = encodeWidgetIdSet(updated)
        }
        latestScheduleJump(payload.pageId)
        latestCommitWidget(payload)
    }

    fun requestCommittedIdsSafely(onLoaded: (Set<Int>?) -> Unit) {
        val invoked = runCatching {
            latestGetCommittedWidgetIds(onLoaded)
            true
        }.getOrDefault(false)
        if (!invoked) {
            onLoaded(null)
        }
    }

    fun reconcileMissingSavedStateBind(resultData: Intent?) {
        val rawId = resultData?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val callbackWidgetId = rawId.takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID && it >= 0 }

        requestCommittedIdsSafely { committedIds ->
            // ② 已用桌面布局读取失败时跳过清理，保护在用组件并保留待办待下次重试
            if (committedIds == null) {
                latestNotify(
                    PendingWidgetBindReconciler.formatMissingStateNotice(
                        outcome = MissingBindStateCleanupOutcome.LAYOUT_READ_FAILED,
                        recycledCount = 0
                    )
                )
                return@requestCommittedIdsSafely
            }

            val currentActiveId = PendingExternalRequestCodec
                .decodeBindPayload(pendingWidgetBindEncoded)
                ?.appWidgetId
            val persistedPending = pendingBindStore.getPendingWidgetIds()
            val protectedInFlight = decodeWidgetIdSet(inFlightCommitIdsRaw)
                .filter { it in persistedPending && it !in committedIds }
                .toSet()
            inFlightCommitIdsRaw = encodeWidgetIdSet(protectedInFlight)

            val plan = PendingWidgetBindReconciler.planReconciliation(
                persistedPendingIds = persistedPending,
                callbackWidgetId = callbackWidgetId,
                committedWidgetIds = committedIds,
                activePendingWidgetId = currentActiveId,
                alreadyRecycledInSession = sessionRecycledIds,
                inFlightCommitWidgetIds = protectedInFlight
            )

            // ③ 仅在系统确认删除成功后才移除待办并计入已清理；删除失败则保留待办以便稍后重试
            val recycledNow = mutableListOf<Int>()
            val failedDeletes = mutableListOf<Int>()
            plan.widgetIdsToRecycle.forEach { orphanId ->
                if (attemptDeleteWidgetId(orphanId)) {
                    recycledNow += orphanId
                    sessionRecycledIds += orphanId
                } else {
                    failedDeletes += orphanId
                }
            }
            plan.committedWidgetIdsToKeep.forEach { committedId ->
                sessionPreservedCommittedIds += committedId
            }
            pendingBindStore.removePendingWidgetIds(
                recycledNow + plan.committedWidgetIdsToKeep
            )

            val outcome = PendingWidgetBindReconciler.resolveMissingStateOutcome(
                plan = plan,
                callbackWidgetId = callbackWidgetId,
                alreadyRecycledInSession = sessionRecycledIds,
                alreadyPreservedCommittedInSession = sessionPreservedCommittedIds,
                recycledNowCount = recycledNow.size,
                failedDeleteCount = failedDeletes.size
            )
            latestNotify(
                PendingWidgetBindReconciler.formatMissingStateNotice(
                    outcome = outcome,
                    recycledCount = recycledNow.size,
                    failedCount = failedDeletes.size
                )
            )
        }
    }

    // 桌面重启或状态丢失启动时：在宿主挂载阶段立即与已保存桌面布局核对持久化待办 ID，保护在途授权与正在落盘的 ID，布局读取失败跳过清理，删除失败保留重试
    DisposableEffect(pendingBindStore) {
        val initialActiveId = PendingExternalRequestCodec
            .decodeBindPayload(pendingWidgetBindEncoded)
            ?.appWidgetId
        if (initialActiveId == null) {
            // 在途请求码已提前恢复到当前 Activity 的内存 registry 中，清理磁盘旧映射避免污染后续全新启动
            pendingBindStore.clearAllLaunchedRegistryMappings()
        }
        val persistedAtStart = pendingBindStore.getPendingWidgetIds()
        if (persistedAtStart.isNotEmpty()) {
            requestCommittedIdsSafely { committedIds ->
                // ② 已用布局读取失败时直接跳过清理，避免误删在用组件
                if (committedIds == null) return@requestCommittedIdsSafely

                val activeIdNow = PendingExternalRequestCodec
                    .decodeBindPayload(pendingWidgetBindEncoded)
                    ?.appWidgetId
                val currentPersisted = pendingBindStore.getPendingWidgetIds()
                val protectedInFlight = decodeWidgetIdSet(inFlightCommitIdsRaw)
                    .filter { it in currentPersisted && it !in committedIds }
                    .toSet()
                inFlightCommitIdsRaw = encodeWidgetIdSet(protectedInFlight)

                val plan = PendingWidgetBindReconciler.planReconciliation(
                    persistedPendingIds = currentPersisted,
                    callbackWidgetId = null,
                    committedWidgetIds = committedIds,
                    activePendingWidgetId = activeIdNow,
                    alreadyRecycledInSession = sessionRecycledIds,
                    inFlightCommitWidgetIds = protectedInFlight
                )

                val recycledNow = mutableListOf<Int>()
                val failedDeletes = mutableListOf<Int>()
                plan.widgetIdsToRecycle.forEach { orphanId ->
                    if (attemptDeleteWidgetId(orphanId)) {
                        recycledNow += orphanId
                        sessionRecycledIds += orphanId
                    } else {
                        failedDeletes += orphanId
                    }
                }
                plan.committedWidgetIdsToKeep.forEach { committedId ->
                    sessionPreservedCommittedIds += committedId
                }
                pendingBindStore.removePendingWidgetIds(
                    recycledNow + plan.committedWidgetIdsToKeep
                )

                PendingWidgetBindReconciler.formatStartupReconcileNotice(
                    recycledCount = recycledNow.size,
                    failedCount = failedDeletes.size
                )?.let { latestNotify(it) }
            }
        }
        onDispose {}
    }

    fun isBoundToExpectedProvider(payload: PendingAppWidgetBindPayload): Boolean {
        val actual = latestCheckBinding(payload.appWidgetId) ?: return false
        return actual.packageName == payload.providerPackage &&
            actual.className == payload.providerClassName
    }

    // 1. 拍立得相框选图（零权限 Photo Picker）
    val polaroidPickerLauncher = rememberKeyedActivityResultLauncher(
        registry = registry,
        registryKey = KEY_POLAROID_PICK,
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val widgetId = pendingPolaroidWidgetId
        pendingPolaroidWidgetId = null
        if (uri == null) return@rememberKeyedActivityResultLauncher
        if (widgetId.isNullOrBlank()) {
            latestNotify("页面状态已重置，请重试选择拍立得照片")
            return@rememberKeyedActivityResultLauncher
        }
        latestImportPolaroid(widgetId, uri)
    }

    // 2. 音乐卡片自定义封面选图（零权限 Photo Picker）
    val musicCoverPickerLauncher = rememberKeyedActivityResultLauncher(
        registry = registry,
        registryKey = KEY_MUSIC_COVER_PICK,
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            latestImportMusicCover(uri)
        }
    }

    // 3. 系统第三方小组件配置页回执（ACTION_APPWIDGET_CONFIGURE）
    val widgetConfigureLauncher = rememberKeyedActivityResultLauncher(
        registry = registry,
        registryKey = KEY_WIDGET_CONFIGURE,
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        pendingBindStore.clearLaunchedRegistryMapping(KEY_WIDGET_CONFIGURE)
        val pending = PendingExternalRequestCodec.decodeBindPayload(pendingWidgetBindEncoded)
        pendingWidgetBindEncoded = ""
        if (pending == null) {
            reconcileMissingSavedStateBind(result.data)
            return@rememberKeyedActivityResultLauncher
        }

        val isRequired = latestIsConfigRequired(pending.appWidgetId)
        when (
            AppWidgetConfigurePolicy.resolveConfigureResult(
                resultOk = result.resultCode == Activity.RESULT_OK,
                isConfigurationRequired = isRequired
            )
        ) {
            ConfigureActivityResultOutcome.ADD_WIDGET -> {
                if (!isBoundToExpectedProvider(pending)) {
                    deleteAndClearPending(pending.appWidgetId)
                    latestNotify("小组件「${pending.widgetLabel}」未绑定到预期提供方，添加失败")
                    return@rememberKeyedActivityResultLauncher
                }
                latestVerifyBoard(pending.pageId) { boardExists ->
                    if (!boardExists) {
                        deleteAndClearPending(pending.appWidgetId)
                        latestNotify("目标贴板已不存在，小组件「${pending.widgetLabel}」添加失败")
                    } else {
                        commitWidgetAndSyncPending(pending)
                    }
                }
            }
            ConfigureActivityResultOutcome.ABORT_AND_DELETE_WIDGET_ID -> {
                deleteAndClearPending(pending.appWidgetId)
                latestNotify("已取消配置小组件「${pending.widgetLabel}」")
            }
        }
    }

    fun verifyThenConfigureOrCommit(payload: PendingAppWidgetBindPayload) {
        if (!isBoundToExpectedProvider(payload)) {
            pendingWidgetBindEncoded = ""
            deleteAndClearPending(payload.appWidgetId)
            latestNotify("小组件「${payload.widgetLabel}」未绑定到预期提供方，添加失败")
            return
        }
        latestVerifyBoard(payload.pageId) { boardExists ->
            if (!boardExists) {
                pendingWidgetBindEncoded = ""
                deleteAndClearPending(payload.appWidgetId)
                latestNotify("目标贴板已不存在，小组件「${payload.widgetLabel}」添加失败")
                return@latestVerifyBoard
            }

            val configIntent = latestCreateConfigureIntent(payload.appWidgetId)
            if (configIntent == null) {
                pendingWidgetBindEncoded = ""
                commitWidgetAndSyncPending(payload)
                return@latestVerifyBoard
            }

            val isRequired = latestIsConfigRequired(payload.appWidgetId)
            pendingBindStore.recordPendingWidgetId(payload.appWidgetId)
            pendingWidgetBindEncoded = PendingExternalRequestCodec.encodeBindPayload(payload)
            val launched = runCatching {
                widgetConfigureLauncher.launch(configIntent)
                captureRegistryRequestCode(registry, KEY_WIDGET_CONFIGURE)?.let { rc ->
                    pendingBindStore.saveLaunchedRegistryMapping(KEY_WIDGET_CONFIGURE, rc)
                }
                true
            }.getOrDefault(false)

            if (!launched) {
                pendingWidgetBindEncoded = ""
                pendingBindStore.clearLaunchedRegistryMapping(KEY_WIDGET_CONFIGURE)
                when (AppWidgetConfigurePolicy.resolveLaunchFailure(isConfigurationRequired = isRequired)) {
                    ConfigureLaunchFailureOutcome.ABORT_AND_DELETE_WIDGET_ID -> {
                        deleteAndClearPending(payload.appWidgetId)
                        latestNotify("小组件「${payload.widgetLabel}」配置页启动失败，已取消添加")
                    }
                    ConfigureLaunchFailureOutcome.ADD_WITH_DEFAULT_CONFIG -> {
                        commitWidgetAndSyncPending(payload)
                        latestNotify("配置页暂不可用，已按默认样式添加「${payload.widgetLabel}」")
                    }
                }
            }
        }
    }

    // 4. 系统第三方小组件绑定授权回执（ACTION_APPWIDGET_BIND）
    val widgetBindLauncher = rememberKeyedActivityResultLauncher(
        registry = registry,
        registryKey = KEY_WIDGET_BIND,
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        pendingBindStore.clearLaunchedRegistryMapping(KEY_WIDGET_BIND)
        val pending = PendingExternalRequestCodec.decodeBindPayload(pendingWidgetBindEncoded)
        pendingWidgetBindEncoded = ""
        if (pending == null) {
            reconcileMissingSavedStateBind(result.data)
            return@rememberKeyedActivityResultLauncher
        }

        if (result.resultCode == Activity.RESULT_OK) {
            verifyThenConfigureOrCommit(pending)
        } else {
            deleteAndClearPending(pending.appWidgetId)
            latestNotify("未授予系统小组件绑定权限")
        }
    }

    fun beginBindPayload(
        payload: PendingAppWidgetBindPayload,
        boundImmediately: Boolean,
        bindIntent: Intent?
    ) {
        // 在发起外部授权或配置前，先将本次待处理的 appWidgetId 同步持久化到本地
        pendingBindStore.recordPendingWidgetId(payload.appWidgetId)

        if (boundImmediately) {
            verifyThenConfigureOrCommit(payload)
            return
        }
        if (bindIntent == null) {
            deleteAndClearPending(payload.appWidgetId)
            latestNotify("当前系统不支持拉起小组件绑定授权页")
            return
        }
        pendingWidgetBindEncoded = PendingExternalRequestCodec.encodeBindPayload(payload)
        val launched = runCatching {
            widgetBindLauncher.launch(bindIntent)
            captureRegistryRequestCode(registry, KEY_WIDGET_BIND)?.let { rc ->
                pendingBindStore.saveLaunchedRegistryMapping(KEY_WIDGET_BIND, rc)
            }
            true
        }.getOrDefault(false)
        if (!launched) {
            pendingWidgetBindEncoded = ""
            pendingBindStore.clearLaunchedRegistryMapping(KEY_WIDGET_BIND)
            deleteAndClearPending(payload.appWidgetId)
            latestNotify("当前系统不支持拉起小组件绑定授权页")
        }
    }

    return remember(polaroidPickerLauncher, musicCoverPickerLauncher, widgetBindLauncher, widgetConfigureLauncher) {
        PaperMatrixExternalResultController(
            launchPolaroidAction = { widgetId ->
                pendingPolaroidWidgetId = widgetId
                polaroidPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            launchMusicCoverAction = {
                musicCoverPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            beginBindPayloadAction = ::beginBindPayload,
            beginBindEntryAction = { targetPageId, entry, printFrame, desaturate ->
                val widgetId = latestAllocateId()
                if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
                    latestNotify("系统暂未分配小组件句柄，请重试")
                } else {
                    val payload = PendingAppWidgetBindPayload.fromEntry(
                        pageId = targetPageId,
                        appWidgetId = widgetId,
                        entry = entry,
                        printFrame = printFrame,
                        desaturate = desaturate
                    )
                    val bound = latestBindIfAllowed(widgetId, entry)
                    val bindIntent = if (bound) null else latestCreateBindIntent(widgetId, entry)
                    beginBindPayload(payload, bound, bindIntent)
                }
            }
        )
    }
}
