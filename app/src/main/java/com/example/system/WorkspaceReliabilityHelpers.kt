package com.example.system

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import com.example.data.model.BoardWidgetItem
import com.example.data.model.BoardWidgetKind
import com.example.data.model.BoardWorkspaceState
import com.example.data.model.LauncherPageType
import com.example.data.model.WidgetGridSize
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// ==================== 1. 冷启动自定义主页定位状态机 ====================

/** 活页工作区从 DataStore 加载的生命周期状态，避免未加载前误把默认 DECK 锁定为初始页 */
sealed class BoardWorkspaceLoadState {
    data object Loading : BoardWorkspaceLoadState()
    data class Ready(val workspace: BoardWorkspaceState) : BoardWorkspaceLoadState()
}

/**
 * 冷启动初始主页定位解析器：
 * - 在 DataStore 尚未完成首次读取（[BoardWorkspaceLoadState.Loading]）期间绝不锁定页面；
 * - 首次收到持久化工作区（[BoardWorkspaceLoadState.Ready]）时返回用户指定的默认主页索引（如 FILE 或自定义贴板页）；
 * - 完成首次定位后不再因后续页面增删意外抢夺用户当前停留页。
 */
class ColdStartHomePageAligner {
    var hasAlignedInitialHome: Boolean = false
        private set

    fun resolveInitialHomeIndex(state: BoardWorkspaceLoadState): Int? {
        if (hasAlignedInitialHome) return null
        if (state !is BoardWorkspaceLoadState.Ready) return null
        hasAlignedInitialHome = true
        val pages = state.workspace.pages.ifEmpty { BoardWorkspaceState.defaultPages() }
        return state.workspace.homePageIndex().coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    }
}

// ==================== 2. 跨 Activity 重建的外部请求状态序列化 ====================

/**
 * 第三方小组件授权 / 配置期间的可持久化待办请求（纯基础字段，支持 rememberSaveable / Bundle 恢复）。
 * 即使在系统授权页或配置页打开期间 PaperMatrix Activity 发生配置变更或进程回收重建，
 * 返回后仍可精准恢复目标贴板页、已分配的 appWidgetId 与装裱选项。
 */
data class PendingAppWidgetBindPayload(
    val pageId: String,
    val appWidgetId: Int,
    val providerPackage: String,
    val providerClassName: String,
    val appLabel: String,
    val widgetLabel: String,
    val recommendedSize: WidgetGridSize,
    val printFrame: Boolean,
    val desaturate: Boolean
) {
    fun displayLabel(): String {
        return if (widgetLabel.equals(appLabel, ignoreCase = true) || appLabel.isBlank()) {
            widgetLabel.ifBlank { providerPackage }
        } else {
            "$appLabel · $widgetLabel"
        }
    }

    companion object {
        fun fromEntry(
            pageId: String,
            appWidgetId: Int,
            entry: InstalledWidgetProviderEntry,
            printFrame: Boolean,
            desaturate: Boolean
        ): PendingAppWidgetBindPayload = PendingAppWidgetBindPayload(
            pageId = pageId,
            appWidgetId = appWidgetId,
            providerPackage = entry.packageName,
            providerClassName = entry.className,
            appLabel = entry.appLabel,
            widgetLabel = entry.widgetLabel,
            recommendedSize = entry.recommendedSize,
            printFrame = printFrame,
            desaturate = desaturate
        )
    }
}

/** 轻量无依赖编解码器，将待办外部请求安全编码进 SavedState Bundle（支持特殊字符与换行） */
object PendingExternalRequestCodec {

    fun encodeBindPayload(payload: PendingAppWidgetBindPayload?): String {
        if (payload == null) return ""
        val fields = listOf(
            payload.pageId,
            payload.appWidgetId.toString(),
            payload.providerPackage,
            payload.providerClassName,
            payload.appLabel,
            payload.widgetLabel,
            payload.recommendedSize.name,
            payload.printFrame.toString(),
            payload.desaturate.toString()
        )
        return fields.joinToString("\n") { escapeField(it) }
    }

    fun decodeBindPayload(raw: String?): PendingAppWidgetBindPayload? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split('\n')
        if (parts.size < 9) return null
        val appWidgetId = unescapeField(parts[1]).toIntOrNull() ?: return null
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || appWidgetId < 0) return null
        val size = runCatching { WidgetGridSize.valueOf(unescapeField(parts[6])) }
            .getOrDefault(WidgetGridSize.SIZE_4X2)
        return PendingAppWidgetBindPayload(
            pageId = unescapeField(parts[0]),
            appWidgetId = appWidgetId,
            providerPackage = unescapeField(parts[2]),
            providerClassName = unescapeField(parts[3]),
            appLabel = unescapeField(parts[4]),
            widgetLabel = unescapeField(parts[5]),
            recommendedSize = size,
            printFrame = unescapeField(parts[7]).toBooleanStrictOrNull() ?: true,
            desaturate = unescapeField(parts[8]).toBooleanStrictOrNull() ?: true
        )
    }

    private fun escapeField(value: String): String = buildString(value.length + 8) {
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(ch)
            }
        }
    }

    private fun unescapeField(value: String): String = buildString(value.length) {
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    'n' -> append('\n')
                    'r' -> append('\r')
                    '\\' -> append('\\')
                    else -> append(value[i + 1])
                }
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }
}

// ==================== 3. 第三方小组件必填配置页策略 ====================

enum class ConfigureLaunchFailureOutcome {
    /** 配置页为必填：立即删除已分配的 appWidgetId、拒绝添加不可用卡片并明确提示失败 */
    ABORT_AND_DELETE_WIDGET_ID,

    /** 仅当系统显式声明 WIDGET_FEATURE_CONFIGURATION_OPTIONAL 时允许降级按默认配置添加 */
    ADD_WITH_DEFAULT_CONFIG
}

enum class ConfigureActivityResultOutcome {
    ADD_WIDGET,
    ABORT_AND_DELETE_WIDGET_ID
}

/**
 * Android 原生 AppWidget 配置页强制校验策略：
 * - `WIDGET_FEATURE_CONFIGURATION_OPTIONAL`（常量值 4）自 Android 12（API 31 / `Build.VERSION_CODES.S`）起引入；
 * - 若小组件声明了 configure Activity 且当前系统版本 < 31 或未标记可选配置标志，
 *   则配置页为必填：启动失败或用户取消时必须清理 appWidgetId 并中止添加，绝不在桌面留下不可用卡片。
 */
object AppWidgetConfigurePolicy {

    /** 对应 Android 12+ (API 31) AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL (0x4) */
    const val FEATURE_CONFIGURATION_OPTIONAL = 4

    /** WIDGET_FEATURE_CONFIGURATION_OPTIONAL 引入的最低系统版本（Build.VERSION_CODES.S = 31） */
    const val MIN_SDK_CONFIGURATION_OPTIONAL = 31

    fun isConfigurationRequired(
        hasConfigureComponent: Boolean,
        sdkInt: Int,
        widgetFeatures: Int
    ): Boolean {
        if (!hasConfigureComponent) return false
        val isExplicitlyOptional = sdkInt >= MIN_SDK_CONFIGURATION_OPTIONAL &&
            (widgetFeatures and FEATURE_CONFIGURATION_OPTIONAL) != 0
        return !isExplicitlyOptional
    }

    fun resolveLaunchFailure(isConfigurationRequired: Boolean): ConfigureLaunchFailureOutcome {
        return if (isConfigurationRequired) {
            ConfigureLaunchFailureOutcome.ABORT_AND_DELETE_WIDGET_ID
        } else {
            ConfigureLaunchFailureOutcome.ADD_WITH_DEFAULT_CONFIG
        }
    }

    fun resolveConfigureResult(
        resultOk: Boolean,
        isConfigurationRequired: Boolean
    ): ConfigureActivityResultOutcome {
        return if (resultOk) {
            ConfigureActivityResultOutcome.ADD_WIDGET
        } else if (isConfigurationRequired) {
            ConfigureActivityResultOutcome.ABORT_AND_DELETE_WIDGET_ID
        } else {
            ConfigureActivityResultOutcome.ABORT_AND_DELETE_WIDGET_ID
        }
    }
}

/** 当前系统中 appWidgetId 实际绑定的提供方组件身份 */
data class BoundWidgetProviderIdentity(
    val packageName: String,
    val className: String
)

/** 系统小组件提交前校验结果 */
enum class WidgetCommitPrecheckResult {
    VALID,
    ALREADY_ADDED,
    PROVIDER_BINDING_MISMATCH_OR_MISSING,
    TARGET_BOARD_MISSING
}

/**
 * 在授权回执、配置回执及最终落盘前统一校验：
 * 1. appWidgetId 尚未重复添加到工作区（保证幂等、仅添加一次）；
 * 2. appWidgetId 在系统中仍实际绑定到预期的 providerPackage / providerClassName；
 * 3. 目标方格贴板页（GRID_BOARD）仍存在于持久化工作区中。
 */
object SystemWidgetCommitValidator {

    fun validate(
        payload: PendingAppWidgetBindPayload,
        actualBoundProvider: BoundWidgetProviderIdentity?,
        workspace: BoardWorkspaceState
    ): WidgetCommitPrecheckResult {
        val alreadyExists = workspace.widgets.any {
            it.kind == BoardWidgetKind.SYSTEM_APP_WIDGET && it.appWidgetId == payload.appWidgetId
        }
        if (alreadyExists) {
            return WidgetCommitPrecheckResult.ALREADY_ADDED
        }
        if (actualBoundProvider == null ||
            actualBoundProvider.packageName != payload.providerPackage ||
            actualBoundProvider.className != payload.providerClassName
        ) {
            return WidgetCommitPrecheckResult.PROVIDER_BINDING_MISMATCH_OR_MISSING
        }
        val targetBoardExists = workspace.pages.any {
            it.id == payload.pageId && it.type == LauncherPageType.GRID_BOARD
        }
        if (!targetBoardExists) {
            return WidgetCommitPrecheckResult.TARGET_BOARD_MISSING
        }
        return WidgetCommitPrecheckResult.VALID
    }
}

// ==================== 4. 先持久化布局、再清理关联资源的事务执行器 ====================

/** 活页工作区持久化读写接口（生产接入 PreferencesRepository，单测可注入故障替身） */
interface BoardWorkspaceStore {
    suspend fun read(): BoardWorkspaceState
    suspend fun save(state: BoardWorkspaceState)
}

/** 组件外部资源清理接口（删除 system appWidgetId 与拍立得本地相片文件） */
interface WidgetResourceCleaner {
    fun deleteAppWidgetId(appWidgetId: Int)
    fun deletePolaroidPhoto(fileName: String)
}

/** 变更规划结果：纯计算输出新布局与待提交成功后才可清理的组件资源清单 */
data class WorkspaceMutationPlan(
    val nextState: BoardWorkspaceState,
    val widgetsToCleanupAfterCommit: List<BoardWidgetItem> = emptyList(),
    val changed: Boolean = true
)

sealed class WorkspaceMutationResult {
    data class Committed(
        val state: BoardWorkspaceState,
        val cleanedWidgets: List<BoardWidgetItem>
    ) : WorkspaceMutationResult()

    data class NoOp(val state: BoardWorkspaceState) : WorkspaceMutationResult()

    data class PersistFailed(
        val originalState: BoardWorkspaceState,
        val error: Throwable
    ) : WorkspaceMutationResult()
}

/**
 * 活页工作区串行事务执行器：
 * 严格遵循「先纯计算新布局 -> 写入持久化存储 -> 确认落盘成功后再清理照片与系统 appWidgetId」。
 * 若布局写入失败（例如磁盘空间不足或 DataStore I/O 异常），绝不删除原组件关联的相片文件或系统小组件绑定。
 */
class BoardWorkspaceMutationExecutor(
    private val store: BoardWorkspaceStore,
    private val cleaner: WidgetResourceCleaner
) {
    private val mutex = Mutex()

    /** 与所有工作区提交串行读取已持久化布局，失败时返回 Result.failure 供调用方跳过清理 */
    suspend fun readCommittedWorkspace(): Result<BoardWorkspaceState> = mutex.withLock {
        runCatching { store.read() }
    }

    suspend fun execute(
        planMutation: (BoardWorkspaceState) -> WorkspaceMutationPlan
    ): WorkspaceMutationResult = mutex.withLock {
        val current = store.read()
        val plan = planMutation(current)
        if (!plan.changed) {
            return@withLock WorkspaceMutationResult.NoOp(current)
        }
        val persistOutcome = runCatching {
            store.save(plan.nextState)
        }
        if (persistOutcome.isFailure) {
            return@withLock WorkspaceMutationResult.PersistFailed(
                originalState = current,
                error = persistOutcome.exceptionOrNull() ?: IllegalStateException("Workspace save failed")
            )
        }

        // 仅在布局成功持久化之后，才清理被移除组件的外部资源（系统小组件绑定 & 拍立得相片）
        plan.widgetsToCleanupAfterCommit.forEach { widget ->
            runCatching {
                if (widget.kind == BoardWidgetKind.SYSTEM_APP_WIDGET && widget.appWidgetId >= 0) {
                    cleaner.deleteAppWidgetId(widget.appWidgetId)
                }
                if (widget.kind == BoardWidgetKind.HALFTONE_POLAROID && widget.polaroidPhotoFileName.isNotBlank()) {
                    cleaner.deletePolaroidPhoto(widget.polaroidPhotoFileName)
                }
            }
        }
        WorkspaceMutationResult.Committed(
            state = plan.nextState,
            cleanedWidgets = plan.widgetsToCleanupAfterCommit
        )
    }

    suspend fun removeWidget(widgetId: String): WorkspaceMutationResult = execute { state ->
        val removed = state.widgets.firstOrNull { it.id == widgetId }
            ?: return@execute WorkspaceMutationPlan(nextState = state, changed = false)
        WorkspaceMutationPlan(
            nextState = state.copy(widgets = state.widgets.filterNot { it.id == widgetId }),
            widgetsToCleanupAfterCommit = listOf(removed),
            changed = true
        )
    }

    suspend fun deletePage(pageId: String): WorkspaceMutationResult = execute { state ->
        val target = state.pages.firstOrNull { it.id == pageId }
        if (target == null || target.isBuiltIn) {
            return@execute WorkspaceMutationPlan(nextState = state, changed = false)
        }
        val removedWidgets = state.widgets.filter { it.pageId == pageId }
        val remainingPages = state.pages.filterNot { it.id == pageId }
        val remainingWidgets = state.widgets.filterNot { it.pageId == pageId }
        val nextHome = if (state.defaultHomePageId == pageId) {
            BoardWorkspaceState.PAGE_ID_DECK
        } else {
            state.defaultHomePageId
        }
        WorkspaceMutationPlan(
            nextState = state.copy(
                pages = remainingPages,
                defaultHomePageId = nextHome,
                widgets = remainingWidgets
            ),
            widgetsToCleanupAfterCommit = removedWidgets,
            changed = true
        )
    }
}

// ==================== 5. 持久化待办 appWidgetId 核对与残留绑定清理策略 ====================

/** 已落盘的组件可以结束恢复记录；仍由当前进程提交的组件必须保留该记录。 */
data class WidgetCommitSnapshot(
    val committedIds: Set<Int>,
    val inFlightIds: Set<Int>
)

/** 待办小组件绑定与已保存桌面布局核对后的清理计划 */
data class PendingWidgetReconciliationPlan(
    val widgetIdsToRecycle: List<Int>,
    val committedWidgetIdsToKeep: List<Int>,
    val activeWidgetIdsToKeep: List<Int>
)

/** 无保存状态回执处理后的实际清理结果分类（确保提示文案如实反映清理结果） */
enum class MissingBindStateCleanupOutcome {
    /** 本次实际回收了至少 1 个未提交的残留 appWidgetId */
    RECYCLED_ORPHANS,

    /** 本次部分残留回收成功、部分系统删除失败（失败项已保留待重试） */
    PARTIAL_RECYCLE_FAILED,

    /** 系统删除失败，已保留待办记录以便稍后重试（绝不谎称已清理） */
    DELETE_FAILED_KEPT_FOR_RETRY,

    /** 已用桌面布局读取失败，已跳过清理以保护在用组件 */
    LAYOUT_READ_FAILED,

    /** 该残留 appWidgetId 已在本会话启动核对阶段被回收，不重复删除 */
    ALREADY_RECYCLED_IN_SESSION,

    /** 对应 appWidgetId 已在桌面布局中使用，已完整保留未删除 */
    PRESERVED_COMMITTED_WIDGET,

    /** 核对后未发现任何待回收的残留 appWidgetId */
    NO_ORPHAN_FOUND
}

/**
 * 桌面重启 / 空回执核对器：
 * - 将持久化待办 appWidgetId 及回调携带 ID 与已保存桌面布局中正在使用的 committedWidgetIds 逐一核对；
 * - 严格保留「仍有活跃请求 / 正在落盘提交」与「已在桌面布局中使用」的组件绑定；
 * - 仅回收「已失去请求且尚未提交到布局」的残留绑定，并避免同一会话内重复删除；
 * - 提示文案严格依据实际清理结果生成，系统删除失败或布局读取失败时绝不谎称已清理。
 */
object PendingWidgetBindReconciler {

    fun planReconciliation(
        persistedPendingIds: Set<Int>,
        callbackWidgetId: Int?,
        committedWidgetIds: Set<Int>,
        activePendingWidgetId: Int?,
        alreadyRecycledInSession: Set<Int> = emptySet(),
        inFlightCommitWidgetIds: Set<Int> = emptySet()
    ): PendingWidgetReconciliationPlan {
        val protectedActiveIds = buildSet {
            if (activePendingWidgetId != null && activePendingWidgetId >= 0) {
                add(activePendingWidgetId)
            }
            inFlightCommitWidgetIds.filter { it >= 0 }.forEach { add(it) }
        }
        val candidates = buildSet {
            persistedPendingIds.filter { it >= 0 }.forEach { add(it) }
            if (callbackWidgetId != null && callbackWidgetId >= 0) {
                add(callbackWidgetId)
            }
        }
        val toRecycle = mutableListOf<Int>()
        val committedToKeep = mutableListOf<Int>()
        val activeToKeep = mutableListOf<Int>()

        candidates.sorted().forEach { id ->
            when {
                id in protectedActiveIds -> activeToKeep += id
                id in committedWidgetIds -> committedToKeep += id
                id in alreadyRecycledInSession -> Unit
                else -> toRecycle += id
            }
        }
        return PendingWidgetReconciliationPlan(
            widgetIdsToRecycle = toRecycle,
            committedWidgetIdsToKeep = committedToKeep,
            activeWidgetIdsToKeep = activeToKeep
        )
    }

    fun resolveMissingStateOutcome(
        plan: PendingWidgetReconciliationPlan,
        callbackWidgetId: Int?,
        alreadyRecycledInSession: Set<Int>,
        alreadyPreservedCommittedInSession: Set<Int>,
        recycledNowCount: Int = plan.widgetIdsToRecycle.size,
        failedDeleteCount: Int = 0
    ): MissingBindStateCleanupOutcome = when {
        recycledNowCount > 0 && failedDeleteCount > 0 -> MissingBindStateCleanupOutcome.PARTIAL_RECYCLE_FAILED
        recycledNowCount > 0 -> MissingBindStateCleanupOutcome.RECYCLED_ORPHANS
        failedDeleteCount > 0 -> MissingBindStateCleanupOutcome.DELETE_FAILED_KEPT_FOR_RETRY
        plan.committedWidgetIdsToKeep.isNotEmpty() ||
            (callbackWidgetId != null && callbackWidgetId in alreadyPreservedCommittedInSession) ||
            (callbackWidgetId == null && alreadyPreservedCommittedInSession.isNotEmpty() && alreadyRecycledInSession.isEmpty()) ->
            MissingBindStateCleanupOutcome.PRESERVED_COMMITTED_WIDGET
        (callbackWidgetId != null && callbackWidgetId in alreadyRecycledInSession) ||
            (callbackWidgetId == null && alreadyRecycledInSession.isNotEmpty()) ->
            MissingBindStateCleanupOutcome.ALREADY_RECYCLED_IN_SESSION
        else -> MissingBindStateCleanupOutcome.NO_ORPHAN_FOUND
    }

    fun formatMissingStateNotice(
        outcome: MissingBindStateCleanupOutcome,
        recycledCount: Int,
        failedCount: Int = 0
    ): String = when (outcome) {
        MissingBindStateCleanupOutcome.RECYCLED_ORPHANS -> {
            if (recycledCount > 1) {
                "授权状态未能恢复，已清理 ${recycledCount} 个残留绑定，请重试添加小组件"
            } else {
                "授权状态未能恢复，已清理残留绑定，请重试添加小组件"
            }
        }
        MissingBindStateCleanupOutcome.PARTIAL_RECYCLE_FAILED ->
            "授权状态未能恢复，已清理 ${recycledCount} 个残留绑定，另有 ${failedCount} 个回收失败已保留以便重试"
        MissingBindStateCleanupOutcome.DELETE_FAILED_KEPT_FOR_RETRY ->
            "授权状态未能恢复，残留绑定回收失败，已保留记录以便稍后重试"
        MissingBindStateCleanupOutcome.LAYOUT_READ_FAILED ->
            "授权状态未能恢复，读取桌面布局失败，已跳过清理以保护在用组件，请稍后重试"
        MissingBindStateCleanupOutcome.ALREADY_RECYCLED_IN_SESSION ->
            "授权状态未能恢复，残留绑定已清理，请重试添加小组件"
        MissingBindStateCleanupOutcome.PRESERVED_COMMITTED_WIDGET ->
            "授权状态未能恢复，已在使用的组件已保留，请检查桌面或重试"
        MissingBindStateCleanupOutcome.NO_ORPHAN_FOUND ->
            "授权状态未能恢复，未发现需清理的残留绑定，请重试添加小组件"
    }

    fun formatStartupReconcileNotice(
        recycledCount: Int,
        failedCount: Int = 0
    ): String? = when {
        recycledCount > 0 && failedCount > 0 ->
            "检测到未完成的小组件授权，已清理 ${recycledCount} 个残留绑定，另有 ${failedCount} 个回收失败已保留以便重试"
        recycledCount > 1 ->
            "检测到未完成的小组件授权，已清理 ${recycledCount} 个残留绑定，请重试添加小组件"
        recycledCount == 1 ->
            "检测到未完成的小组件授权，已清理残留绑定，请重试添加小组件"
        failedCount > 0 ->
            "检测到未完成的小组件授权，残留绑定回收失败，已保留记录以便稍后重试"
        else -> null
    }
}

