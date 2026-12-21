package com.example

import com.example.data.local.ChatCacheDatabase
import com.example.data.local.ChatReceiptSyncPlanner
import com.example.data.local.FolderAppCrossRef
import com.example.data.local.IncomingNotificationRecord
import com.example.data.local.KraftFolderEntity
import com.example.data.local.LauncherConfigDatabase
import com.example.data.local.LauncherStartupCoordinator
import com.example.data.local.LegacyConfigMigrationPlanner
import com.example.data.local.LegacyConfigSnapshot
import com.example.data.local.LegacyLauncherDbMigrator
import com.example.data.local.LegacyMigrationPlan
import com.example.data.local.LegacyMigrationStatus
import com.example.data.local.LegacyMigrationStore
import com.example.data.local.BoardWorkspaceCodec
import com.example.data.local.NotificationPersistAction
import com.example.data.model.BoardWidgetItem
import com.example.data.model.BoardWidgetKind
import com.example.data.model.BoardWorkspaceState
import com.example.data.model.LauncherPageConfig
import com.example.data.model.LauncherPageType
import com.example.data.model.LauncherPreferences
import com.example.data.model.MessageChannel
import com.example.data.model.MessageReceiptItem
import com.example.data.model.OfflineWeatherCatalog
import com.example.data.model.PolaroidRenderMode
import com.example.data.model.PrintThemeId
import com.example.data.model.PrivacyMaskStyle
import com.example.data.model.PunchWidgetMode
import com.example.data.model.ReceiptTodoItem
import com.example.data.model.WeatherCondition
import com.example.data.model.WidgetGridSize
import com.example.system.AppWidgetConfigurePolicy
import com.example.system.BoardWorkspaceLoadState
import com.example.system.BoardWorkspaceMutationExecutor
import com.example.system.BoardWorkspaceStore
import com.example.system.BoundWidgetProviderIdentity
import com.example.system.ColdStartHomePageAligner
import com.example.system.ConfigureActivityResultOutcome
import com.example.system.ConfigureLaunchFailureOutcome
import com.example.system.CoverFileStorage
import com.example.system.CoverImageLoader
import com.example.system.FailedCoverUriTracker
import com.example.system.LiveReplyTargetSnapshot
import com.example.system.LiveWeatherService
import com.example.system.MissingBindStateCleanupOutcome
import com.example.system.PendingAppWidgetBindPayload
import com.example.system.PendingExternalRequestCodec
import com.example.system.PendingWidgetBindReconciler
import com.example.system.PreparedReplyAction
import com.example.system.PrivacyRedactionPolicy
import com.example.system.QuickReplySessionController
import com.example.system.RemoteInputSendResult
import com.example.system.ReplyTargetBinding
import com.example.system.ReplyValidationResult
import com.example.system.SystemTelemetryReader
import com.example.system.SystemWidgetCommitValidator
import com.example.system.WidgetCommitPrecheckResult
import com.example.system.WidgetResourceCleaner
import com.example.system.WorkspaceMutationResult
import com.example.ui.screens.GridBoardRow
import com.example.ui.screens.LauncherBackAction
import com.example.ui.screens.packGridBoardRows
import com.example.ui.screens.resolveLauncherBackAction
import com.example.ui.theme.PrintThemeCatalog
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 《纸阵桌面》1.0.2 交付验收单元测试（纯 JVM 确定性测试，支持离线洁净环境直接运行）。
 *
 * 覆盖：
 * 1. 快捷回复草稿绑定具体会话与回复动作、不同会话复用同一 notificationKey 回归拦截、
 *    「重选会话」按钮实际调用路径进入待选择态并等待用户点选后再启用发送；
 * 2. 锁定态消息隐私纯占位文案 + 全局提示条严格无联系人姓名（锁屏/超时锁零姓名泄露）；
 * 3. 新旧 Android 备份规则仅允许新配置库 papermatrix_config.db 与 DataStore，自安装起即排除 1.0.1 旧库与聊天缓存库；
 * 4. 1.0.1 旧库迁移失败暂停默认初始化并保留旧库、重启后重试原子提交完成标记再清理旧库；
 * 5. 音乐封面容错与自定义封面原子落盘（写盘失败保留原封面不损坏）；
 * 6. 通知去重、原地更新与复用 notificationKey 区分不同会话；
 * 7. 天气默认手动城市、第三方隐私披露、Room Schema 导出文件、Manifest 与应用名校验。
 */
class PaperMatrixAcceptanceUnitTest {

    // ==================== 1. 快捷回复收件人固定、复用 key 与「重选会话」按钮回归 ====================

    @Test
    fun `quick reply keeps contact A pinned when contact B arrives with different notificationKey`() {
        val controller = QuickReplySessionController()
        val msgA = sampleMessage(key = "wx:contactA", sender = "联系人A", content = "在吗？", ts = 1000L, token = "tokA")
        val msgB = sampleMessage(key = "qq:contactB", sender = "联系人B", content = "开会了", ts = 2000L, channel = MessageChannel.QQ, token = "tokB")
        val liveSnapshots = mutableMapOf(
            "wx:contactA" to snapshotOf(msgA),
            "qq:contactB" to snapshotOf(msgB)
        )

        controller.onMessagesUpdated(listOf(msgA)) { liveSnapshots[it] }
        controller.onDraftChanged("马上回你", listOf(msgA), isLocked = false)
        assertEquals("wx:contactA", controller.state.pinnedTarget?.notificationKey)
        assertEquals("联系人A", controller.state.pinnedBinding?.sender)
        assertTrue(controller.state.isTargetPinned)
        assertTrue(controller.state.canSend)

        controller.onMessagesUpdated(listOf(msgB, msgA)) { liveSnapshots[it] }
        assertEquals("wx:contactA", controller.state.pinnedTarget?.notificationKey)
        assertEquals("联系人A", controller.state.pinnedTarget?.sender)
        assertEquals("马上回你", controller.state.draftText)
        assertFalse(controller.state.requiresRecipientReconfirmation)
        assertTrue(controller.state.canSend)
    }

    @Test
    fun `regression - different conversation reusing same notificationKey blocks send, keeps draft, and prompts reselection`() {
        val controller = QuickReplySessionController()
        val sharedKey = "0|com.tencent.mm|4097|null|1000"
        val msgA = sampleMessage(
            key = sharedKey,
            sender = "联系人A",
            content = "合同发你了",
            ts = 1000L,
            token = "action_A_v1"
        )
        val msgB = sampleMessage(
            key = sharedKey,
            sender = "联系人B",
            content = "晚上一起吃饭？",
            ts = 2000L,
            token = "action_B_v1"
        )

        var activeSnapshot: LiveReplyTargetSnapshot? = snapshotOf(msgA)
        controller.onMessagesUpdated(listOf(msgA)) { if (it == sharedKey) activeSnapshot else null }
        controller.onDraftChanged("发给A的机密合同意见", listOf(msgA), isLocked = false)
        assertEquals("联系人A", controller.state.pinnedBinding?.sender)
        assertEquals("action_A_v1", controller.state.pinnedBinding?.replyActionToken)

        // 聊天应用复用同一 notificationKey 推送联系人 B 的通知
        activeSnapshot = snapshotOf(msgB)
        val updatedState = controller.onMessagesUpdated(
            messages = listOf(msgB, msgA.copy(hasLiveRemoteInput = false, replyActionToken = null)),
            snapshotProvider = { if (it == sharedKey) activeSnapshot else null }
        )

        assertEquals("联系人A", updatedState.pinnedTarget?.sender)
        assertEquals("发给A的机密合同意见", updatedState.draftText)
        assertTrue(updatedState.requiresRecipientReconfirmation)
        assertFalse(updatedState.canSend)
        val notice = updatedState.notice
        assertNotNull(notice)
        assertTrue(notice!!.requiresReconfirmation)
        assertTrue(notice.message.contains("重新选择会话"))

        val sendAction = controller.prepareSend(
            isLocked = false,
            messages = listOf(msgB, msgA),
            validator = { binding -> activeSnapshot?.validateAgainst(binding) ?: ReplyValidationResult.NOTIFICATION_EXPIRED }
        )
        assertTrue(sendAction is PreparedReplyAction.BlockedWithNotice)
        val blocked = sendAction as PreparedReplyAction.BlockedWithNotice
        assertEquals("发给A的机密合同意见", controller.state.draftText)
        assertFalse(blocked.bannerMessage.contains("联系人A"))
        assertFalse(blocked.bannerMessage.contains("联系人B"))
        assertFalse(blocked.bannerMessage.contains("发给A的机密合同意见"))
    }

    @Test
    fun `regression - clicking reselect button enters awaiting-selection state without auto-picking latest contact until explicit tap`() {
        val controller = QuickReplySessionController()
        val sharedKey = "0|com.tencent.mm|4097|null|1000"
        val msgA = sampleMessage(key = sharedKey, sender = "联系人A", content = "先看下文档", ts = 1000L, token = "actA")
        val msgB = sampleMessage(key = sharedKey, sender = "联系人B", content = "新来信覆盖了key", ts = 2000L, token = "actB")
        val msgC = sampleMessage(key = "qq:contactC", sender = "联系人C", content = "又来了新消息", ts = 3000L, channel = MessageChannel.QQ, token = "actC")

        val liveMap = mutableMapOf<String, LiveReplyTargetSnapshot>(sharedKey to snapshotOf(msgA))
        controller.onMessagesUpdated(listOf(msgA)) { liveMap[it] }
        controller.onDraftChanged("仅发给A的报价单", listOf(msgA), isLocked = false)

        // 会话变化触发拦截
        liveMap[sharedKey] = snapshotOf(msgB)
        controller.onMessagesUpdated(listOf(msgB, msgA.copy(hasLiveRemoteInput = false, replyActionToken = null))) { liveMap[it] }
        assertTrue(controller.state.requiresRecipientReconfirmation)
        assertFalse(controller.state.canSend)

        // 模拟点击「重选会话」按钮实际调用路径：releasePinnedTarget(isLocked = false)
        val awaitingState = controller.releasePinnedTarget(isLocked = false)
        assertTrue("Reselect button must enter awaiting-recipient-selection state", awaitingState.isAwaitingRecipientSelection)
        assertNull("Reselect button must NOT auto-select latest contact B", awaitingState.pinnedTarget)
        assertNull("Reselect button must clear pinnedBinding until explicit selection", awaitingState.pinnedBinding)
        assertFalse("Send button must stay disabled until explicit selection", awaitingState.canSend)
        assertEquals("仅发给A的报价单", awaitingState.draftText)

        // 待选期间收到更新（如联系人 C 到来）或修改草稿，仍绝不自动绑定最新来信
        liveMap["qq:contactC"] = snapshotOf(msgC)
        val afterNewMsg = controller.onMessagesUpdated(listOf(msgC, msgB, msgA)) { liveMap[it] }
        assertTrue(afterNewMsg.isAwaitingRecipientSelection)
        assertNull(afterNewMsg.pinnedTarget)
        assertFalse(afterNewMsg.canSend)

        val afterEdit = controller.onDraftChanged("仅发给A的报价单(已核对)", listOf(msgC, msgB, msgA), isLocked = false)
        assertTrue(afterEdit.isAwaitingRecipientSelection)
        assertNull(afterEdit.pinnedTarget)
        assertFalse(afterEdit.canSend)

        // 待选期间即使触发 prepareSend 也必须拦截、保留草稿且全局提示条无姓名
        val blockedSend = controller.prepareSend(
            isLocked = false,
            messages = listOf(msgC, msgB, msgA),
            validator = { binding -> liveMap[binding.notificationKey]?.validateAgainst(binding) ?: ReplyValidationResult.NOTIFICATION_EXPIRED }
        )
        assertTrue(blockedSend is PreparedReplyAction.BlockedWithNotice)
        val blockedBanner = (blockedSend as PreparedReplyAction.BlockedWithNotice).bannerMessage
        assertEquals("仅发给A的报价单(已核对)", controller.state.draftText)
        assertFalse(blockedBanner.contains("联系人A"))
        assertFalse(blockedBanner.contains("联系人B"))
        assertFalse(blockedBanner.contains("联系人C"))

        // 只有用户明确点选会话（例如联系人 B）后才解除待选态并启用发送
        val selectedState = controller.selectTarget(msgB, isLocked = false)
        assertFalse(selectedState.isAwaitingRecipientSelection)
        assertFalse(selectedState.requiresRecipientReconfirmation)
        assertEquals("联系人B", selectedState.pinnedTarget?.sender)
        assertEquals("联系人B", selectedState.pinnedBinding?.sender)
        assertEquals("仅发给A的报价单(已核对)", selectedState.draftText)
        assertTrue("Send should be enabled only after explicit target selection", selectedState.canSend)

        val ready = controller.prepareSend(
            isLocked = false,
            messages = listOf(msgC, msgB, msgA),
            validator = { binding -> liveMap[binding.notificationKey]?.validateAgainst(binding) ?: ReplyValidationResult.NOTIFICATION_EXPIRED }
        )
        assertTrue(ready is PreparedReplyAction.ReadyToSend)
        assertEquals("联系人B", (ready as PreparedReplyAction.ReadyToSend).binding.sender)
    }

    @Test
    fun `quick reply blocks send and preserves draft when reply action token changes on same conversation`() {
        val controller = QuickReplySessionController()
        val msgA = sampleMessage(key = "wx:a", sender = "联系人A", content = "第一条", ts = 1000L, token = "action_v1")
        val initialSnap = snapshotOf(msgA)

        controller.onMessagesUpdated(listOf(msgA)) { if (it == "wx:a") initialSnap else null }
        controller.onDraftChanged("待发草稿", listOf(msgA), isLocked = false)

        val changedActionSnap = initialSnap.copy(replyActionToken = "action_v2")
        val action = controller.prepareSend(
            isLocked = false,
            messages = listOf(msgA),
            validator = { binding -> changedActionSnap.validateAgainst(binding) }
        )

        assertTrue(action is PreparedReplyAction.BlockedWithNotice)
        val blocked = action as PreparedReplyAction.BlockedWithNotice
        assertTrue(blocked.notice.requiresReconfirmation)
        assertEquals("待发草稿", controller.state.draftText)
        assertFalse(blocked.bannerMessage.contains("联系人A"))
    }

    @Test
    fun `quick reply preserves draft and surfaces fallback notice when contact A notification expires`() {
        val controller = QuickReplySessionController()
        val msgA = sampleMessage(key = "wx:contactA", sender = "联系人A", content = "发你文件了", ts = 1000L, token = "tokA")

        controller.onMessagesUpdated(listOf(msgA)) { snapshotOf(msgA) }
        controller.onDraftChanged("收到，谢谢！", listOf(msgA), isLocked = false)

        val action = controller.prepareSend(
            isLocked = false,
            messages = listOf(msgA),
            validator = { ReplyValidationResult.NOTIFICATION_EXPIRED }
        )

        assertTrue(action is PreparedReplyAction.BlockedWithNotice)
        val blocked = action as PreparedReplyAction.BlockedWithNotice
        assertEquals(MessageChannel.WECHAT, blocked.notice.fallbackChannel)
        assertTrue(blocked.notice.message.contains("联系人A"))
        assertTrue(blocked.notice.message.contains("草稿已保留"))
        assertEquals("收到，谢谢！", controller.state.draftText)
        assertFalse(controller.state.pinnedTarget?.hasLiveRemoteInput ?: true)
        assertFalse(blocked.bannerMessage.contains("联系人A"))
    }

    @Test
    fun `quick reply preserves draft on send failure and clears draft only after confirmed send`() {
        val controller = QuickReplySessionController()
        val msgA = sampleMessage(key = "qq:contactA", sender = "王工", content = "版本确认了吗", ts = 1000L, channel = MessageChannel.QQ, token = "tokQ")

        controller.onMessagesUpdated(listOf(msgA)) { snapshotOf(msgA) }
        controller.onDraftChanged("已确认可以发布", listOf(msgA), isLocked = false)

        val prepared = controller.prepareSend(
            isLocked = false,
            messages = listOf(msgA),
            validator = { ReplyValidationResult.VALID }
        )
        assertTrue(prepared is PreparedReplyAction.ReadyToSend)

        val (failedState, failedBanner) = controller.onSendCompleted(RemoteInputSendResult.FAILED, msgA)
        assertEquals("已确认可以发布", failedState.draftText)
        assertNotNull(failedState.notice)
        assertEquals(MessageChannel.QQ, failedState.notice?.fallbackChannel)
        assertFalse("Global failure banner must not contain contact name", failedBanner.contains("王工"))

        val (sentState, sentBanner) = controller.onSendCompleted(RemoteInputSendResult.SENT, msgA)
        assertEquals("", sentState.draftText)
        assertNull(sentState.notice)
        assertFalse(sentState.isTargetPinned)
        assertFalse("Global success banner must not contain contact name", sentBanner.contains("王工"))
    }

    @Test
    fun `quick reply blocks target switch, draft edits, and sending while privacy lock is active`() {
        val controller = QuickReplySessionController()
        val msgA = sampleMessage(key = "wx:a", sender = "秘密联系人", content = "机密内容", ts = 1000L, token = "tA")
        val msgB = sampleMessage(key = "wx:b", sender = "另一个人", content = "普通内容", ts = 2000L, token = "tB")

        controller.onMessagesUpdated(listOf(msgA)) { snapshotOf(msgA) }
        controller.onDraftChanged("机密草稿", listOf(msgA), isLocked = false)

        controller.onDraftChanged("尝试篡改", listOf(msgA), isLocked = true)
        controller.selectTarget(msgB, isLocked = true)
        controller.releasePinnedTarget(isLocked = true)
        val action = controller.prepareSend(isLocked = true, messages = listOf(msgA)) { ReplyValidationResult.VALID }

        assertEquals("机密草稿", controller.state.draftText)
        assertEquals("wx:a", controller.state.pinnedTarget?.notificationKey)
        assertFalse(controller.state.isAwaitingRecipientSelection)
        assertTrue(action is PreparedReplyAction.Ignore)
    }

    // ==================== 2. 锁定态隐私遮蔽 + 全局提示条零姓名校验 ====================

    @Test
    fun `privacy redaction defaults to locked and global quick-reply banners never contain contact names`() {
        assertTrue(PrivacyRedactionPolicy.DEFAULT_LOCKED_ON_PROCESS_START)

        val secretSender = "张三丰"
        val secretBody = "银行卡验证码 998123"
        val secretDraft = "已收到验证码"

        for (style in PrivacyMaskStyle.entries) {
            val texts = listOf(
                PrivacyRedactionPolicy.peekHeaderPlaceholder(style),
                PrivacyRedactionPolicy.peekBodyPlaceholder(style),
                PrivacyRedactionPolicy.expandedMaskTitle(style),
                PrivacyRedactionPolicy.lockedInputPlaceholder(),
                PrivacyRedactionPolicy.lockedAccessibilityLabel(style)
            )
            texts.forEach { placeholder ->
                assertTrue("Placeholder should not be blank for $style", placeholder.isNotBlank())
                assertFalse(placeholder.contains(secretSender))
                assertFalse(placeholder.contains(secretBody))
                assertFalse(placeholder.contains(secretDraft))
            }
        }

        val controller = QuickReplySessionController()
        val target = sampleMessage(key = "wx:secret", sender = secretSender, content = secretBody, ts = 1000L, token = "tok")
        controller.onMessagesUpdated(listOf(target)) { snapshotOf(target) }
        controller.onDraftChanged(secretDraft, listOf(target), isLocked = false)

        val standaloneBanners = listOf(
            PrivacyRedactionPolicy.globalQuickReplyNoTargetBanner(),
            PrivacyRedactionPolicy.globalQuickReplyAwaitingSelectionBanner()
        )
        standaloneBanners.forEach { banner ->
            assertTrue(banner.isNotBlank())
            assertFalse(banner.contains(secretSender))
            assertFalse(banner.contains(secretBody))
            assertFalse(banner.contains(secretDraft))
        }
        for (validation in ReplyValidationResult.entries) {
            val banner = PrivacyRedactionPolicy.globalQuickReplyBanner(validation)
            assertTrue(banner.isNotBlank())
            assertFalse(banner.contains(secretSender))
            assertFalse(banner.contains(secretBody))
            assertFalse(banner.contains(secretDraft))
        }
        for (sendResult in RemoteInputSendResult.entries) {
            val (_, banner) = controller.onSendCompleted(sendResult, target)
            assertTrue(banner.isNotBlank())
            assertFalse("Global banner for $sendResult must not expose sender", banner.contains(secretSender))
            assertFalse("Global banner for $sendResult must not expose body", banner.contains(secretBody))
            assertFalse("Global banner for $sendResult must not expose draft", banner.contains(secretDraft))
        }
    }

    // ==================== 3. 新配置库隔离、1.0.1 迁移失败重试与备份规则校验 ====================

    @Test
    fun `databases are strictly separated across new config db, legacy 1_0_1 db, and chat cache db`() {
        assertEquals("papermatrix_config.db", LauncherConfigDatabase.DB_NAME)
        assertEquals("papermatrix_launcher.db", LauncherConfigDatabase.LEGACY_DB_NAME)
        assertEquals("papermatrix_chat_cache.db", ChatCacheDatabase.DB_NAME)
        assertEquals(3, setOf(LauncherConfigDatabase.DB_NAME, LauncherConfigDatabase.LEGACY_DB_NAME, ChatCacheDatabase.DB_NAME).size)
    }

    @Test
    fun `legacy 1_0_1 migration planner relies strictly on transactional completion marker`() {
        val legacySnapshot = LegacyConfigSnapshot(
            folders = listOf(
                KraftFolderEntity(id = 1, serialCode = "NO.01", title = "工作沟通", sortOrder = 0),
                KraftFolderEntity(id = 2, serialCode = "NO.02", title = "摄影与音乐", sortOrder = 1),
                KraftFolderEntity(id = 3, serialCode = "NO.03", title = "日常效率", sortOrder = 2)
            ),
            folderApps = listOf(
                FolderAppCrossRef(folderId = 1, packageName = "com.tencent.mm", addedAtMillis = 100L),
                FolderAppCrossRef(folderId = 2, packageName = "com.spotify.music", addedAtMillis = 200L),
                FolderAppCrossRef(folderId = 99, packageName = "com.orphan.app", addedAtMillis = 300L)
            )
        )

        val plan = LegacyConfigMigrationPlanner.plan(isMigrationMarkedCompleted = false, legacySnapshot = legacySnapshot)
        assertTrue(plan is LegacyMigrationPlan.MigrateFoldersAndMarkCompleted)
        val migrate = plan as LegacyMigrationPlan.MigrateFoldersAndMarkCompleted
        assertEquals(listOf("工作沟通", "摄影与音乐", "日常效率"), migrate.folders.map { it.title })
        assertEquals(2, migrate.folderApps.size)
        assertTrue(migrate.folderApps.any { it.folderId == 1 && it.packageName == "com.tencent.mm" })
        assertTrue(migrate.folderApps.any { it.folderId == 2 && it.packageName == "com.spotify.music" })

        // 仅当事务完成标记为 true 时，才进入清理残余旧库分支
        val completedPlan = LegacyConfigMigrationPlanner.plan(isMigrationMarkedCompleted = true, legacySnapshot = legacySnapshot)
        assertTrue(completedPlan is LegacyMigrationPlan.AlreadyCompletedCleanLegacy)
    }

    @Test
    fun `regression - first migration failure pauses default seeding, preserves legacy db, and retries cleanly on restart`() = runTest {
        val legacyFolders = listOf(
            KraftFolderEntity(id = 1, serialCode = "NO.01", title = "自定义社交袋", sortOrder = 0),
            KraftFolderEntity(id = 2, serialCode = "NO.02", title = "自定义影音袋", sortOrder = 1),
            KraftFolderEntity(id = 3, serialCode = "NO.03", title = "自定义效率袋", sortOrder = 2)
        )
        val legacyApps = listOf(
            FolderAppCrossRef(folderId = 1, packageName = "com.tencent.mm", addedAtMillis = 101L),
            FolderAppCrossRef(folderId = 2, packageName = "com.netease.cloudmusic", addedAtMillis = 102L)
        )

        val store = FakeLegacyMigrationStore(
            legacySnapshotData = LegacyConfigSnapshot(legacyFolders, legacyApps)
        )
        var defaultSeedTriggeredCount = 0
        suspend fun simulateDefaultSeeder() {
            defaultSeedTriggeredCount++
            if (store.newFolders.isEmpty()) {
                store.newFolders += KraftFolderEntity(id = 1, serialCode = "NO.01", title = "社交通讯", sortOrder = 0)
            }
        }

        // ===== 第 1 次启动：模拟迁移事务写入失败 =====
        store.failNextCommit = true
        val firstRunStatus = LauncherStartupCoordinator.runStartupInitialization(
            store = store,
            seedDefaultFoldersIfNeeded = { simulateDefaultSeeder() },
            clock = { 10_000L }
        )

        assertEquals(LegacyMigrationStatus.FAILED_PRESERVED_LEGACY, firstRunStatus)
        assertFalse(firstRunStatus.allowDefaultFolderSeeding)
        assertEquals("Default seeding MUST be paused when migration fails", 0, defaultSeedTriggeredCount)
        assertTrue("Legacy DB MUST be preserved on failure", store.legacyExists)
        assertEquals("Cleanup MUST NOT run on failure", 0, store.cleanupCalls)
        assertFalse("Completion marker MUST remain false after failed commit", store.migrationCompletedMarker)
        assertTrue("New DB MUST stay empty so retry is clean", store.newFolders.isEmpty())

        // ===== 第 2 次启动（重启后重试）：故障恢复，原子提交迁移数据与完成标记后再清理旧库 =====
        store.failNextCommit = false
        val secondRunStatus = LauncherStartupCoordinator.runStartupInitialization(
            store = store,
            seedDefaultFoldersIfNeeded = { simulateDefaultSeeder() },
            clock = { 20_000L }
        )

        assertEquals(LegacyMigrationStatus.MIGRATED_AND_CLEANED, secondRunStatus)
        assertTrue(secondRunStatus.allowDefaultFolderSeeding)
        assertTrue("Completion marker MUST be committed with migrated data", store.migrationCompletedMarker)
        assertFalse("Legacy DB MUST be cleaned only after completion marker is committed", store.legacyExists)
        assertEquals(1, store.cleanupCalls)
        assertEquals(1, defaultSeedTriggeredCount)
        // 验证 1.0.1 用户的自定义档案袋名称与归档应用完整保留，未被默认档案袋覆盖
        assertEquals(listOf("自定义社交袋", "自定义影音袋", "自定义效率袋"), store.newFolders.map { it.title })
        assertEquals(legacyApps, store.newFolderApps)

        // ===== 边界复核：若提交完成标记后、删旧库前进程崩溃，重启后凭完成标记安全清理旧库且不破坏数据 =====
        store.legacyExists = true
        val crashRecoveryStatus = LegacyLauncherDbMigrator.executeMigration(store)
        assertEquals(LegacyMigrationStatus.ALREADY_COMPLETED_CLEANED_LEGACY, crashRecoveryStatus)
        assertFalse(store.legacyExists)
        assertEquals(listOf("自定义社交袋", "自定义影音袋", "自定义效率袋"), store.newFolders.map { it.title })
    }

    @Test
    fun `legacy and modern backup rules allowlist only new config db and datastore while excluding legacy 1_0_1 db and chat cache db`() {
        val projectRoot = resolveAppModuleDir()
        val legacyRulesFile = File(projectRoot, "src/main/res/xml/backup_rules.xml")
        val modernRulesFile = File(projectRoot, "src/main/res/xml/data_extraction_rules.xml")

        assertTrue("backup_rules.xml must exist", legacyRulesFile.exists())
        assertTrue("data_extraction_rules.xml must exist", modernRulesFile.exists())

        val expectedAllowlist = setOf(
            "database:papermatrix_config.db",
            "database:papermatrix_config.db-wal",
            "database:papermatrix_config.db-shm",
            "file:datastore/"
        )
        val forbiddenPaths = listOf(
            "database:.",
            "sharedpref:.",
            "root:.",
            "file:.",
            "database:papermatrix_launcher.db",
            "database:papermatrix_chat_cache.db",
            "sharedpref:papermatrix_live_weather_cache.xml"
        )

        fun assertRuleSection(sectionName: String, sectionElement: Element) {
            val includes = extractPaths(sectionElement, "include")
            val excludes = extractPaths(sectionElement, "exclude")

            assertEquals(
                "$sectionName must strictly allowlist only config DB and datastore (actual=$includes)",
                expectedAllowlist,
                includes.toSet()
            )
            forbiddenPaths.forEach { forbidden ->
                assertFalse("$sectionName must NEVER include $forbidden", includes.contains(forbidden))
            }
            assertTrue(
                "$sectionName must not declare out-of-scope <exclude> rules that fail Android Lint FullBackupContent (actual=$excludes)",
                excludes.isEmpty()
            )
        }

        val legacyDoc = parseXml(legacyRulesFile)
        assertRuleSection("backup_rules.xml", legacyDoc.documentElement)

        val modernDoc = parseXml(modernRulesFile)
        val cloudBackup = modernDoc.getElementsByTagName("cloud-backup").item(0) as? Element
        val deviceTransfer = modernDoc.getElementsByTagName("device-transfer").item(0) as? Element
        assertNotNull("<cloud-backup> section must exist", cloudBackup)
        assertNotNull("<device-transfer> section must exist", deviceTransfer)
        assertRuleSection("cloud-backup", cloudBackup!!)
        assertRuleSection("device-transfer", deviceTransfer!!)
    }

    // ==================== 4. 音乐封面容错与原子落盘保护 ====================

    @Test
    fun `cover image loader enforces scheme allowlist, download size cap, and dimension bounds`() {
        assertTrue(CoverImageLoader.isSupportedNetworkUrl("https://cdn.example.com/cover.jpg"))
        assertTrue(CoverImageLoader.isSupportedNetworkUrl("http://cdn.example.com/cover.png"))
        assertFalse(CoverImageLoader.isSupportedNetworkUrl("file:///etc/passwd"))
        assertFalse(CoverImageLoader.isSupportedNetworkUrl("javascript:alert(1)"))

        assertTrue(CoverImageLoader.isSupportedLocalUri("content://media/external/audio/albumart/1"))
        assertTrue(CoverImageLoader.isSupportedLocalUri("file:///data/user/0/app/files/cover.jpg"))
        assertTrue(CoverImageLoader.isSupportedLocalUri("android.resource://com.example/drawable/ic_cover"))
        assertFalse(CoverImageLoader.isSupportedLocalUri("https://cdn.example.com/cover.jpg"))

        val withinLimit = ByteArray(1024) { 0x42 }
        val readOk = CoverImageLoader.readBoundedBytes(ByteArrayInputStream(withinLimit), maxBytes = 2048)
        assertNotNull(readOk)
        assertEquals(1024, readOk!!.size)

        val overLimit = ByteArray(4096) { 0x42 }
        val readBlocked = CoverImageLoader.readBoundedBytes(ByteArrayInputStream(overLimit), maxBytes = 2048)
        assertNull("Oversized download stream must be rejected", readBlocked)

        val emptyBlocked = CoverImageLoader.readBoundedBytes(ByteArrayInputStream(ByteArray(0)), maxBytes = 2048)
        assertNull("Empty download stream must be rejected", emptyBlocked)

        assertFalse(CoverImageLoader.areImageBoundsValid(0, 500))
        assertFalse(CoverImageLoader.areImageBoundsValid(-1, 500))
        assertFalse(CoverImageLoader.areImageBoundsValid(12000, 12000))
        assertTrue(CoverImageLoader.areImageBoundsValid(1024, 1024))
        assertEquals(4, CoverImageLoader.computeInSampleSize(1600, 1600, 384))
        assertEquals(1, CoverImageLoader.computeInSampleSize(320, 320, 384))
    }

    @Test
    fun `custom cover atomic storage preserves original cover when write fails and replaces only on confirmed write`() {
        val tempDir = Files.createTempDirectory("papermatrix_cover_test").toFile()
        try {
            val coverFile = File(tempDir, "custom_music_cover.jpg")
            val originalBytes = "ORIGINAL_COVER_BYTES".toByteArray()
            coverFile.writeBytes(originalBytes)

            val failedWrite = CoverFileStorage.persistAtomically(coverFile) { tmp ->
                tmp.writeBytes("PARTIAL_BAD".toByteArray())
                false
            }
            assertFalse(failedWrite)
            assertTrue(coverFile.exists())
            assertArrayEquals(originalBytes, coverFile.readBytes())

            val thrownWrite = CoverFileStorage.persistAtomically(coverFile) {
                throw IllegalStateException("Disk full")
            }
            assertFalse(thrownWrite)
            assertTrue(coverFile.exists())
            assertArrayEquals(originalBytes, coverFile.readBytes())

            val newBytes = "NEW_VALID_COVER_BYTES".toByteArray()
            val okWrite = CoverFileStorage.persistAtomically(coverFile) { tmp ->
                tmp.writeBytes(newBytes)
                true
            }
            assertTrue(okWrite)
            assertArrayEquals(newBytes, coverFile.readBytes())
            assertFalse(File(tempDir, "custom_music_cover.jpg.tmp").exists())
            assertFalse(File(tempDir, "custom_music_cover.jpg.bak").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `failed cover URI tracker cools down repeated failures and expires cleanly`() {
        var fakeNow = 10_000L
        val tracker = FailedCoverUriTracker(cooldownMs = 60_000L, clock = { fakeNow })
        val brokenUri = "https://expired.example.com/missing.jpg"

        assertFalse(tracker.isInCooldown(brokenUri))
        tracker.recordFailure(brokenUri)
        assertTrue(tracker.isInCooldown(brokenUri))

        fakeNow += 30_000L
        assertTrue(tracker.isInCooldown(brokenUri))

        fakeNow += 30_000L
        assertFalse("Cooldown should expire after 60s", tracker.isInCooldown(brokenUri))
    }

    // ==================== 5. 通知去重、更新与复用 key 保护 ====================

    @Test
    fun `chat receipt sync planner deduplicates reposts, updates same sender in place, and inserts new row when different sender reuses key`() {
        val incoming = IncomingNotificationRecord(
            notificationKey = "0|com.tencent.mm|100|null|1000",
            channel = MessageChannel.WECHAT,
            sender = "产品经理",
            content = "晚上发版吗？",
            timestampMillis = 5000L
        )

        val insertAction = ChatReceiptSyncPlanner.decide(existing = null, incoming = incoming)
        assertTrue(insertAction is NotificationPersistAction.InsertNew)
        val inserted = (insertAction as NotificationPersistAction.InsertNew).entity

        val existingRow = inserted.copy(id = 42L)
        val dupAction = ChatReceiptSyncPlanner.decide(existing = existingRow, incoming = incoming)
        assertTrue(dupAction is NotificationPersistAction.SkipDuplicate)

        val updatedIncoming = incoming.copy(content = "已确认 20:00 发版", timestampMillis = 6500L)
        val updateAction = ChatReceiptSyncPlanner.decide(existing = existingRow, incoming = updatedIncoming)
        assertTrue(updateAction is NotificationPersistAction.UpdateExisting)
        val upd = updateAction as NotificationPersistAction.UpdateExisting
        assertEquals(42L, upd.id)
        assertEquals("已确认 20:00 发版", upd.content)

        val reusedKeyOtherSender = incoming.copy(sender = "设计师", content = "新图发你了", timestampMillis = 7000L)
        val otherSenderAction = ChatReceiptSyncPlanner.decide(existing = existingRow, incoming = reusedKeyOtherSender)
        assertTrue(otherSenderAction is NotificationPersistAction.InsertNew)
        assertEquals("设计师", (otherSenderAction as NotificationPersistAction.InsertNew).entity.sender)
    }

    // ==================== 6. 天气默认手动城市与隐私披露 ====================

    @Test
    fun `weather defaults to manual city instead of auto location and discloses third-party endpoints`() {
        val defaults = LauncherPreferences()
        assertEquals(LiveWeatherService.DEFAULT_MANUAL_CITY_ID, defaults.selectedCityId)
        assertFalse(defaults.selectedCityId == LiveWeatherService.AUTO_CITY_ID)

        val disclosure = LiveWeatherService.PRIVACY_DISCLOSURE_SUMMARY
        assertTrue(disclosure.contains("api.open-meteo.com"))
        assertTrue(disclosure.contains("ipwho.is"))
        assertTrue(disclosure.contains("get.geojs.io"))
        assertTrue(disclosure.contains("ipapi.co"))

        assertEquals(WeatherCondition.CLEAR, LiveWeatherService.mapWmoWeatherCode(0).first)
        assertEquals(WeatherCondition.RAIN, LiveWeatherService.mapWmoWeatherCode(63).first)
        assertEquals(WeatherCondition.SNOW, LiveWeatherService.mapWmoWeatherCode(73).first)
        assertEquals(WeatherCondition.FOG, LiveWeatherService.mapWmoWeatherCode(45).first)
    }

    // ==================== 7. 清单、应用名、主题与 Room Schema 导出校验 ====================

    @Test
    fun `manifest, app name, themes, offline cities, and exported room schemas are intact`() {
        val appDir = resolveAppModuleDir()

        val stringsXml = parseXml(File(appDir, "src/main/res/values/strings.xml"))
        val stringNodes = stringsXml.getElementsByTagName("string")
        var appName: String? = null
        for (i in 0 until stringNodes.length) {
            val elem = stringNodes.item(i) as Element
            if (elem.getAttribute("name") == "app_name") {
                appName = elem.textContent
            }
        }
        assertEquals("纸阵桌面", appName)

        val manifestText = File(appDir, "src/main/AndroidManifest.xml").readText()
        assertTrue(manifestText.contains("android.intent.category.HOME"))
        assertTrue(manifestText.contains("android.intent.category.DEFAULT"))
        assertTrue(manifestText.contains("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"))
        assertTrue(manifestText.contains("@xml/backup_rules"))
        assertTrue(manifestText.contains("@xml/data_extraction_rules"))

        assertEquals(4, PrintThemeCatalog.allThemes.size)
        assertEquals(PrintThemeId.MATTE_WHITE, PrintThemeCatalog.byId(PrintThemeId.MATTE_WHITE).id)
        assertTrue(OfflineWeatherCatalog.cities.size >= 8)

        val configSchemaV1 = File(appDir, "schemas/com.example.data.local.LauncherConfigDatabase/1.json")
        val configSchemaV2 = File(appDir, "schemas/com.example.data.local.LauncherConfigDatabase/2.json")
        val chatSchema = File(appDir, "schemas/com.example.data.local.ChatCacheDatabase/1.json")
        assertTrue("LauncherConfigDatabase schema 1.json must be preserved", configSchemaV1.exists())
        assertTrue("LauncherConfigDatabase schema 2.json must be exported", configSchemaV2.exists())
        assertTrue("ChatCacheDatabase schema 1.json must be exported", chatSchema.exists())

        val configSchemaV1Text = configSchemaV1.readText()
        assertFalse("LauncherConfigDatabase v1 must never contain cached_messages", configSchemaV1Text.contains("cached_messages"))
        assertTrue("LauncherConfigDatabase v1 must contain kraft_folders", configSchemaV1Text.contains("kraft_folders"))
        assertTrue("LauncherConfigDatabase v1 must contain folder_apps", configSchemaV1Text.contains("folder_apps"))
        assertFalse("LauncherConfigDatabase v1 must remain the previous 1.0.2 schema without config_migration_meta", configSchemaV1Text.contains("config_migration_meta"))
        assertTrue("LauncherConfigDatabase v1 identityHash must match previous 1.0.2 schema", configSchemaV1Text.contains("b0368f7a05727be7d4da373e561bf17f"))

        val configSchemaV2Text = configSchemaV2.readText()
        assertFalse("LauncherConfigDatabase v2 must never contain cached_messages", configSchemaV2Text.contains("cached_messages"))
        assertTrue("LauncherConfigDatabase v2 must contain kraft_folders", configSchemaV2Text.contains("kraft_folders"))
        assertTrue("LauncherConfigDatabase v2 must contain folder_apps", configSchemaV2Text.contains("folder_apps"))
        assertTrue("LauncherConfigDatabase v2 must contain config_migration_meta", configSchemaV2Text.contains("config_migration_meta"))
        assertTrue("LauncherConfigDatabase v2 identityHash must match v2 schema", configSchemaV2Text.contains("a309654f5eb33204ce3a2645bae72333"))

        assertTrue("ChatCacheDatabase must contain cached_messages", chatSchema.readText().contains("cached_messages"))
        assertTrue("MainActivity must declare singleTask launchMode to prevent back-stack exit", manifestText.contains("android:launchMode=\"singleTask\""))
    }

    // ==================== 8. 返回键拦截、活页工作区持久化、方格布局与硬件遥测 ====================

    @Test
    fun `back handler priority closes overlays first, exits edit mode, returns to home page, and consumes noop on home`() {
        assertEquals(
            LauncherBackAction.CLOSE_OVERLAY,
            resolveLauncherBackAction(
                hasOpenOverlay = true,
                isEditMode = true,
                currentPageIndex = 3,
                defaultHomePageIndex = 1
            )
        )
        assertEquals(
            LauncherBackAction.EXIT_EDIT_MODE,
            resolveLauncherBackAction(
                hasOpenOverlay = false,
                isEditMode = true,
                currentPageIndex = 3,
                defaultHomePageIndex = 1
            )
        )
        assertEquals(
            LauncherBackAction.SCROLL_TO_HOME,
            resolveLauncherBackAction(
                hasOpenOverlay = false,
                isEditMode = false,
                currentPageIndex = 0,
                defaultHomePageIndex = 1
            )
        )
        assertEquals(
            LauncherBackAction.CONSUME_NOOP,
            resolveLauncherBackAction(
                hasOpenOverlay = false,
                isEditMode = false,
                currentPageIndex = 2,
                defaultHomePageIndex = 2
            )
        )
    }

    @Test
    fun `board workspace codec round-trips custom pages, default home, 4 built-in widgets, and third-party print frame settings`() {
        val customBoard = LauncherPageConfig(
            id = "board_studio",
            type = LauncherPageType.GRID_BOARD,
            title = "设计\"贴板\"\\01",
            shortTabLabel = "B.01"
        )
        val original = BoardWorkspaceState(
            pages = BoardWorkspaceState.defaultPages() + customBoard,
            defaultHomePageId = customBoard.id,
            widgets = listOf(
                BoardWidgetItem(
                    id = "w_rcpt",
                    pageId = customBoard.id,
                    kind = BoardWidgetKind.THERMAL_RECEIPT,
                    size = WidgetGridSize.SIZE_4X2,
                    sortOrder = 0,
                    receiptTitle = "STUDIO RECEIPT",
                    receiptItems = listOf(
                        ReceiptTodoItem("t1", "核对印刷打样 \"CMYK\"", checked = false),
                        ReceiptTodoItem("t2", "发送打包版本", checked = true)
                    ),
                    receiptArchivedCount = 5
                ),
                BoardWidgetItem(
                    id = "w_punch",
                    pageId = customBoard.id,
                    kind = BoardWidgetKind.PUNCH_YEAR_DOTS,
                    size = WidgetGridSize.SIZE_2X2,
                    sortOrder = 1,
                    punchMode = PunchWidgetMode.PUNCH_CARD,
                    punchHabitTitle = "晨间阅读",
                    punchedDates = listOf("2026-12-07", "2026-12-08"),
                    countdownTitle = "发布日",
                    countdownTargetDate = "2026-12-31"
                ),
                BoardWidgetItem(
                    id = "w_film",
                    pageId = customBoard.id,
                    kind = BoardWidgetKind.HALFTONE_POLAROID,
                    size = WidgetGridSize.SIZE_4X4,
                    sortOrder = 2,
                    polaroidPhotoFileName = "polaroid_w_film.jpg",
                    polaroidRenderMode = PolaroidRenderMode.ASCII,
                    polaroidCaption = "TOKYO // 2026"
                ),
                BoardWidgetItem(
                    id = "w_ext",
                    pageId = customBoard.id,
                    kind = BoardWidgetKind.SYSTEM_APP_WIDGET,
                    size = WidgetGridSize.SIZE_4X2,
                    sortOrder = 3,
                    appWidgetId = 1042,
                    providerPackage = "com.example.calendar",
                    providerClassName = "com.example.calendar.WidgetProvider",
                    providerLabel = "日历 · 本周日程",
                    printFrameEnabled = true,
                    printFrameDesaturate = false
                )
            )
        )

        val encoded = BoardWorkspaceCodec.encode(original)
        val decoded = BoardWorkspaceCodec.decode(encoded)

        assertEquals(4, decoded.pages.size)
        assertEquals(customBoard.id, decoded.defaultHomePageId)
        assertEquals(3, decoded.homePageIndex())
        assertEquals("设计\"贴板\"\\01", decoded.pages[3].title)

        assertEquals(4, decoded.widgets.size)
        val rcpt = decoded.widgets[0]
        assertEquals(BoardWidgetKind.THERMAL_RECEIPT, rcpt.kind)
        assertEquals(2, rcpt.receiptItems.size)
        assertEquals("核对印刷打样 \"CMYK\"", rcpt.receiptItems[0].text)
        assertTrue(rcpt.receiptItems[1].checked)
        assertEquals(5, rcpt.receiptArchivedCount)

        val punch = decoded.widgets[1]
        assertEquals(PunchWidgetMode.PUNCH_CARD, punch.punchMode)
        assertEquals(listOf("2026-12-07", "2026-12-08"), punch.punchedDates)
        assertEquals("2026-12-31", punch.countdownTargetDate)

        val film = decoded.widgets[2]
        assertEquals(PolaroidRenderMode.ASCII, film.polaroidRenderMode)
        assertEquals("polaroid_w_film.jpg", film.polaroidPhotoFileName)
        assertEquals("TOKYO // 2026", film.polaroidCaption)

        val ext = decoded.widgets[3]
        assertEquals(1042, ext.appWidgetId)
        assertEquals("com.example.calendar", ext.providerPackage)
        assertTrue(ext.printFrameEnabled)
        assertFalse(ext.printFrameDesaturate)

        // 损坏或空白输入应安全回退默认三页（DIR / DECK / FILE）
        val fallback = BoardWorkspaceCodec.decode("{broken_json")
        assertEquals(3, fallback.pages.size)
        assertEquals(BoardWorkspaceState.PAGE_ID_DECK, fallback.defaultHomePageId)
    }

    @Test
    fun `grid board packs adjacent 2x2 widgets into pairs and keeps 4x2 and 4x4 full width`() {
        val w1 = BoardWidgetItem("1", "b1", BoardWidgetKind.ASCII_TELEMETRY, WidgetGridSize.SIZE_2X2, 0)
        val w2 = BoardWidgetItem("2", "b1", BoardWidgetKind.PUNCH_YEAR_DOTS, WidgetGridSize.SIZE_2X2, 1)
        val w3 = BoardWidgetItem("3", "b1", BoardWidgetKind.THERMAL_RECEIPT, WidgetGridSize.SIZE_4X2, 2)
        val w4 = BoardWidgetItem("4", "b1", BoardWidgetKind.HALFTONE_POLAROID, WidgetGridSize.SIZE_2X2, 3)

        val rows = packGridBoardRows(listOf(w1, w2, w3, w4))
        assertEquals(3, rows.size)
        assertTrue(rows[0] is GridBoardRow.PairRow)
        assertEquals("1", (rows[0] as GridBoardRow.PairRow).left.id)
        assertEquals("2", (rows[0] as GridBoardRow.PairRow).right?.id)
        assertTrue(rows[1] is GridBoardRow.FullRow)
        assertEquals("3", (rows[1] as GridBoardRow.FullRow).widget.id)
        assertTrue(rows[2] is GridBoardRow.PairRow)
        assertEquals("4", (rows[2] as GridBoardRow.PairRow).left.id)
        assertNull((rows[2] as GridBoardRow.PairRow).right)
    }

    @Test
    fun `ascii telemetry reader formats deterministic progress bars and GB labels`() {
        assertEquals("[▓▓▓▓▓▓░░]", SystemTelemetryReader.formatAsciiBar(78, segments = 8))
        assertEquals("[░░░░░░░░]", SystemTelemetryReader.formatAsciiBar(0, segments = 8))
        assertEquals("[▓▓▓▓▓▓▓▓]", SystemTelemetryReader.formatAsciiBar(100, segments = 8))
        assertEquals("4.0G", SystemTelemetryReader.formatGb(4L * 1024L * 1024L * 1024L))
    }

    // ==================== 9. 专项回归：冷启动主页定位、Activity 重建恢复、必填配置页失败与先存后删 ====================

    @Test
    fun `regression - cold start waits for DataStore Ready before aligning to custom FILE or Grid Board home page`() {
        // 场景 A：用户把 FILE 设为主页后重启纸阵
        val fileAligner = ColdStartHomePageAligner()
        assertNull("Must NOT align to default DECK while DataStore is still Loading", fileAligner.resolveInitialHomeIndex(BoardWorkspaceLoadState.Loading))
        assertFalse(fileAligner.hasAlignedInitialHome)

        val fileHomeWorkspace = BoardWorkspaceState(
            pages = BoardWorkspaceState.defaultPages(),
            defaultHomePageId = BoardWorkspaceState.PAGE_ID_FILE
        )
        val alignedFileIdx = fileAligner.resolveInitialHomeIndex(BoardWorkspaceLoadState.Ready(fileHomeWorkspace))
        assertEquals("Cold start must land directly on FILE (index 2) instead of DECK", 2, alignedFileIdx)
        assertTrue(fileAligner.hasAlignedInitialHome)
        // 首次对齐完成后，后续工作区更新不再抢夺用户当前页
        assertNull(fileAligner.resolveInitialHomeIndex(BoardWorkspaceLoadState.Ready(fileHomeWorkspace)))

        // 场景 B：用户把自定义方格贴板页设为主页后重启纸阵
        val boardAligner = ColdStartHomePageAligner()
        assertNull(boardAligner.resolveInitialHomeIndex(BoardWorkspaceLoadState.Loading))
        val customBoard = LauncherPageConfig(
            id = "board_custom_home",
            type = LauncherPageType.GRID_BOARD,
            title = "工作贴板",
            shortTabLabel = "工作"
        )
        val boardHomeWorkspace = BoardWorkspaceState(
            pages = BoardWorkspaceState.defaultPages() + customBoard,
            defaultHomePageId = customBoard.id
        )
        val alignedBoardIdx = boardAligner.resolveInitialHomeIndex(BoardWorkspaceLoadState.Ready(boardHomeWorkspace))
        assertEquals("Cold start must land directly on custom Grid Board (index 3)", 3, alignedBoardIdx)
    }

    @Test
    fun `regression - pending photo pick and system widget bind payload survive Activity recreation`() {
        val originalPayload = PendingAppWidgetBindPayload(
            pageId = "board_77",
            appWidgetId = 908,
            providerPackage = "com.example.weather",
            providerClassName = "com.example.weather.ForecastWidget",
            appLabel = "气象台\\Pro",
            widgetLabel = "4×2 预报\n实时",
            recommendedSize = WidgetGridSize.SIZE_4X2,
            printFrame = true,
            desaturate = false
        )

        val encoded = PendingExternalRequestCodec.encodeBindPayload(originalPayload)
        assertTrue(encoded.isNotBlank())

        // 模拟 Activity 重建后从 rememberSaveable / Bundle 恢复字符串并解码
        val restored = PendingExternalRequestCodec.decodeBindPayload(encoded)
        assertNotNull("Pending widget bind payload must restore cleanly after Activity recreation", restored)
        assertEquals(originalPayload, restored)
        assertEquals("气象台\\Pro · 4×2 预报\n实时", restored!!.displayLabel())

        // 空值或损坏字符串应安全返回 null，避免误添脏卡片
        assertNull(PendingExternalRequestCodec.decodeBindPayload(""))
        assertNull(PendingExternalRequestCodec.decodeBindPayload("broken\nonly_two_fields"))
        assertNull(PendingExternalRequestCodec.decodeBindPayload("board_1\n-1\npkg\ncls\napp\nw\nSIZE_4X2\ntrue\ntrue"))

        // 核对 PaperMatrixApp 与 ExternalActivityResultHost 在根部（早于 Loading/Ready 分支）使用 rememberSaveable
        val appDir = resolveAppModuleDir()
        val appSource = File(appDir, "src/main/java/com/example/ui/screens/PaperMatrixApp.kt").readText()
        val hostSource = File(appDir, "src/main/java/com/example/ui/screens/ExternalActivityResultHost.kt").readText()
        val controllerPos = appSource.indexOf("rememberPaperMatrixExternalResultController(")
        val loadingBranchPos = appSource.indexOf("is BoardWorkspaceLoadState.Loading")
        assertTrue("PaperMatrixApp must register external result controller before Loading/Ready branch", controllerPos in 1 until loadingBranchPos)
        assertTrue("pendingPolaroidWidgetId must use rememberSaveable", hostSource.contains("pendingPolaroidWidgetId by rememberSaveable"))
        assertTrue("pendingWidgetBindEncoded must use rememberSaveable", hostSource.contains("pendingWidgetBindEncoded by rememberSaveable"))
    }

    @Test
    fun `regression - mandatory widget configure uses API 31 threshold and pre-commit validator enforces binding and board existence`() {
        // 声明了 configure 且未标记 OPTIONAL：无论 Android 版本，均视为必填配置
        assertTrue(
            AppWidgetConfigurePolicy.isConfigurationRequired(
                hasConfigureComponent = true,
                sdkInt = 35,
                widgetFeatures = 0
            )
        )
        assertEquals(
            ConfigureLaunchFailureOutcome.ABORT_AND_DELETE_WIDGET_ID,
            AppWidgetConfigurePolicy.resolveLaunchFailure(isConfigurationRequired = true)
        )
        assertEquals(
            ConfigureActivityResultOutcome.ABORT_AND_DELETE_WIDGET_ID,
            AppWidgetConfigurePolicy.resolveConfigureResult(resultOk = false, isConfigurationRequired = true)
        )
        assertEquals(
            ConfigureActivityResultOutcome.ADD_WIDGET,
            AppWidgetConfigurePolicy.resolveConfigureResult(resultOk = true, isConfigurationRequired = true)
        )

        // Android 11 (API 30) 尚未引入 WIDGET_FEATURE_CONFIGURATION_OPTIONAL，仍必须按必填处理
        assertEquals(31, AppWidgetConfigurePolicy.MIN_SDK_CONFIGURATION_OPTIONAL)
        assertTrue(
            AppWidgetConfigurePolicy.isConfigurationRequired(
                hasConfigureComponent = true,
                sdkInt = 30,
                widgetFeatures = AppWidgetConfigurePolicy.FEATURE_CONFIGURATION_OPTIONAL
            )
        )

        // Android 12+ (API 31+) 显式声明 WIDGET_FEATURE_CONFIGURATION_OPTIONAL 时，启动失败才允许降级默认配置添加
        assertFalse(
            AppWidgetConfigurePolicy.isConfigurationRequired(
                hasConfigureComponent = true,
                sdkInt = 31,
                widgetFeatures = AppWidgetConfigurePolicy.FEATURE_CONFIGURATION_OPTIONAL
            )
        )
        assertEquals(
            ConfigureLaunchFailureOutcome.ADD_WITH_DEFAULT_CONFIG,
            AppWidgetConfigurePolicy.resolveLaunchFailure(isConfigurationRequired = false)
        )

        // 无配置页的小组件不要求配置
        assertFalse(
            AppWidgetConfigurePolicy.isConfigurationRequired(
                hasConfigureComponent = false,
                sdkInt = 35,
                widgetFeatures = 0
            )
        )

        // 提交前校验：必须同时确认 appWidgetId 仍绑定到预期提供方、目标贴板仍存在，且未重复添加
        val boardPage = LauncherPageConfig("board_ok", LauncherPageType.GRID_BOARD, "贴板", "B.01")
        val payload = PendingAppWidgetBindPayload(
            pageId = "board_ok",
            appWidgetId = 601,
            providerPackage = "com.example.calendar",
            providerClassName = "com.example.calendar.MonthWidget",
            appLabel = "日历",
            widgetLabel = "月视图",
            recommendedSize = WidgetGridSize.SIZE_4X2,
            printFrame = true,
            desaturate = true
        )
        val workspaceWithBoard = BoardWorkspaceState(
            pages = BoardWorkspaceState.defaultPages() + boardPage
        )
        val expectedProvider = BoundWidgetProviderIdentity("com.example.calendar", "com.example.calendar.MonthWidget")
        val wrongProvider = BoundWidgetProviderIdentity("com.other.app", "com.other.app.OtherWidget")

        assertEquals(
            WidgetCommitPrecheckResult.VALID,
            SystemWidgetCommitValidator.validate(payload, expectedProvider, workspaceWithBoard)
        )
        assertEquals(
            WidgetCommitPrecheckResult.PROVIDER_BINDING_MISMATCH_OR_MISSING,
            SystemWidgetCommitValidator.validate(payload, null, workspaceWithBoard)
        )
        assertEquals(
            WidgetCommitPrecheckResult.PROVIDER_BINDING_MISMATCH_OR_MISSING,
            SystemWidgetCommitValidator.validate(payload, wrongProvider, workspaceWithBoard)
        )
        assertEquals(
            WidgetCommitPrecheckResult.TARGET_BOARD_MISSING,
            SystemWidgetCommitValidator.validate(payload, expectedProvider, BoardWorkspaceState())
        )
        val workspaceAlreadyAdded = workspaceWithBoard.copy(
            widgets = listOf(
                BoardWidgetItem(
                    id = "ext_1",
                    pageId = "board_ok",
                    kind = BoardWidgetKind.SYSTEM_APP_WIDGET,
                    appWidgetId = 601
                )
            )
        )
        assertEquals(
            WidgetCommitPrecheckResult.ALREADY_ADDED,
            SystemWidgetCommitValidator.validate(payload, expectedProvider, workspaceAlreadyAdded)
        )
    }

    @Test
    fun `regression - removing widget or deleting page persists layout BEFORE cleaning photos or appWidgetIds and cleans nothing on save failure`() = runTest {
        val boardPage = LauncherPageConfig(
            id = "board_1",
            type = LauncherPageType.GRID_BOARD,
            title = "方格贴板 01",
            shortTabLabel = "B.01"
        )
        val systemWidget = BoardWidgetItem(
            id = "w_sys",
            pageId = boardPage.id,
            kind = BoardWidgetKind.SYSTEM_APP_WIDGET,
            size = WidgetGridSize.SIZE_4X2,
            sortOrder = 0,
            appWidgetId = 501,
            providerPackage = "com.example.clock",
            providerClassName = "com.example.clock.ClockProvider",
            providerLabel = "时钟"
        )
        val polaroidWidget = BoardWidgetItem(
            id = "w_film",
            pageId = boardPage.id,
            kind = BoardWidgetKind.HALFTONE_POLAROID,
            size = WidgetGridSize.SIZE_4X4,
            sortOrder = 1,
            polaroidPhotoFileName = "polaroid_w_film.jpg"
        )
        val initialWorkspace = BoardWorkspaceState(
            pages = BoardWorkspaceState.defaultPages() + boardPage,
            defaultHomePageId = boardPage.id,
            widgets = listOf(systemWidget, polaroidWidget)
        )

        val callOrder = mutableListOf<String>()
        var persistedState = initialWorkspace
        var failNextSave = true

        val store = object : BoardWorkspaceStore {
            override suspend fun read(): BoardWorkspaceState = persistedState
            override suspend fun save(state: BoardWorkspaceState) {
                if (failNextSave) {
                    callOrder += "save_failed"
                    throw java.io.IOException("Simulated DataStore write failure")
                }
                callOrder += "save_ok"
                persistedState = state
            }
        }
        val cleaner = object : WidgetResourceCleaner {
            override fun deleteAppWidgetId(appWidgetId: Int) {
                callOrder += "delete_widget_id:$appWidgetId"
            }

            override fun deletePolaroidPhoto(fileName: String) {
                callOrder += "delete_photo:$fileName"
            }
        }
        val executor = BoardWorkspaceMutationExecutor(store = store, cleaner = cleaner)

        // 1) 删除单个组件时布局写入失败：原组件仍在，且 appWidgetId 与照片绝不被删除
        val failedWidgetRemove = executor.removeWidget(systemWidget.id)
        assertTrue(failedWidgetRemove is WorkspaceMutationResult.PersistFailed)
        assertEquals(2, persistedState.widgets.size)
        assertEquals(listOf("save_failed"), callOrder)

        // 2) 删除整个贴板页时布局写入失败：原页面、组件、照片和系统绑定全部完整保留
        callOrder.clear()
        val failedPageDelete = executor.deletePage(boardPage.id)
        assertTrue(failedPageDelete is WorkspaceMutationResult.PersistFailed)
        assertEquals(4, persistedState.pages.size)
        assertEquals(2, persistedState.widgets.size)
        assertEquals(listOf("save_failed"), callOrder)

        // 3) 恢复写入成功后再删除拍立得组件：严格先 save_ok，再 delete_photo
        failNextSave = false
        callOrder.clear()
        val okWidgetRemove = executor.removeWidget(polaroidWidget.id)
        assertTrue(okWidgetRemove is WorkspaceMutationResult.Committed)
        assertEquals(1, persistedState.widgets.size)
        assertEquals(listOf("save_ok", "delete_photo:polaroid_w_film.jpg"), callOrder)

        // 4) 删除剩余贴板页成功：严格先 save_ok（同时主页安全回落 DECK），再清理系统 appWidgetId
        callOrder.clear()
        val okPageDelete = executor.deletePage(boardPage.id)
        assertTrue(okPageDelete is WorkspaceMutationResult.Committed)
        assertEquals(3, persistedState.pages.size)
        assertTrue(persistedState.widgets.isEmpty())
        assertEquals(BoardWorkspaceState.PAGE_ID_DECK, persistedState.defaultHomePageId)
        assertEquals(listOf("save_ok", "delete_widget_id:501"), callOrder)
    }

    @Test
    fun `regression - pending widget reconciler recycles only uncommitted lost requests, preserves committed and active bindings, and formats truthful notices`() {
        val plan = PendingWidgetBindReconciler.planReconciliation(
            persistedPendingIds = setOf(10, 20, 30, 40),
            callbackWidgetId = 50,
            committedWidgetIds = setOf(10),
            activePendingWidgetId = 20,
            alreadyRecycledInSession = setOf(30)
        )
        assertEquals(listOf(40, 50), plan.widgetIdsToRecycle)
        assertEquals(listOf(10), plan.committedWidgetIdsToKeep)
        assertEquals(listOf(20), plan.activeWidgetIdsToKeep)

        val recycledNotice = PendingWidgetBindReconciler.formatMissingStateNotice(
            MissingBindStateCleanupOutcome.RECYCLED_ORPHANS,
            recycledCount = 2
        )
        assertTrue(recycledNotice.contains("已清理 2 个残留绑定"))

        val preservedNotice = PendingWidgetBindReconciler.formatMissingStateNotice(
            MissingBindStateCleanupOutcome.PRESERVED_COMMITTED_WIDGET,
            recycledCount = 0
        )
        assertTrue(preservedNotice.contains("已保留"))
        assertFalse(preservedNotice.contains("已清理残留绑定"))

        val noOrphanNotice = PendingWidgetBindReconciler.formatMissingStateNotice(
            MissingBindStateCleanupOutcome.NO_ORPHAN_FOUND,
            recycledCount = 0
        )
        assertTrue(noOrphanNotice.contains("未发现需清理的残留绑定"))
        assertFalse(noOrphanNotice.contains("已清理残留绑定"))

        val failedDeleteNotice = PendingWidgetBindReconciler.formatMissingStateNotice(
            MissingBindStateCleanupOutcome.DELETE_FAILED_KEPT_FOR_RETRY,
            recycledCount = 0,
            failedCount = 1
        )
        assertFalse("Deletion failure notice must not claim cleaned", failedDeleteNotice.contains("已清理"))
        assertTrue(failedDeleteNotice.contains("重试"))

        val layoutReadFailedNotice = PendingWidgetBindReconciler.formatMissingStateNotice(
            MissingBindStateCleanupOutcome.LAYOUT_READ_FAILED,
            recycledCount = 0
        )
        assertFalse("Layout read failure notice must not claim cleaned", layoutReadFailedNotice.contains("已清理"))
        assertTrue(layoutReadFailedNotice.contains("跳过清理"))
    }

    @Test
    fun `regression - workspace executor serializes committed layout read after in-flight commit and surfaces read failure cleanly`() = runTest {
        val boardPage = LauncherPageConfig("board_sync", LauncherPageType.GRID_BOARD, "同步贴板", "B.01")
        var stored = BoardWorkspaceState(pages = BoardWorkspaceState.defaultPages() + boardPage)
        var failReads = false
        val saveStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
        val allowSaveFinish = kotlinx.coroutines.CompletableDeferred<Unit>()

        val store = object : BoardWorkspaceStore {
            override suspend fun read(): BoardWorkspaceState {
                if (failReads) throw java.io.IOException("Simulated layout read I/O error")
                return stored
            }

            override suspend fun save(state: BoardWorkspaceState) {
                saveStarted.complete(Unit)
                allowSaveFinish.await()
                stored = state
            }
        }
        val cleaner = object : WidgetResourceCleaner {
            override fun deleteAppWidgetId(appWidgetId: Int) = Unit
            override fun deletePolaroidPhoto(fileName: String) = Unit
        }
        val executor = BoardWorkspaceMutationExecutor(store = store, cleaner = cleaner)

        // 1. 启动中的布局提交持有互斥锁期间，串行启动核对读取必须等待提交完成，从而看到已提交的新小组件 765
        val commitJob = async {
            executor.execute { current ->
                com.example.system.WorkspaceMutationPlan(
                    nextState = current.copy(
                        widgets = current.widgets + BoardWidgetItem(
                            id = "ext_765",
                            pageId = "board_sync",
                            kind = BoardWidgetKind.SYSTEM_APP_WIDGET,
                            appWidgetId = 765
                        )
                    ),
                    changed = true
                )
            }
        }
        saveStarted.await()
        val readJob = async { executor.readCommittedWorkspace() }
        kotlinx.coroutines.yield()
        assertFalse("Committed layout read must wait for in-flight commit mutex", readJob.isCompleted)

        allowSaveFinish.complete(Unit)
        assertTrue(commitJob.await() is WorkspaceMutationResult.Committed)
        val readResult = readJob.await()
        assertTrue(readResult.isSuccess)
        assertTrue(
            "Serialized read must observe newly committed appWidgetId 765",
            readResult.getOrThrow().widgets.any { it.appWidgetId == 765 }
        )

        // 2. 已用布局读取失败时返回 Result.failure（而非伪装空布局），供上层跳过清理
        failReads = true
        val failedRead = executor.readCommittedWorkspace()
        assertTrue("Layout read error must return Result.failure", failedRead.isFailure)
    }

    // ==================== 辅助测试替身与工具 ====================

    private class FakeLegacyMigrationStore(
        private val legacySnapshotData: LegacyConfigSnapshot
    ) : LegacyMigrationStore {
        var legacyExists: Boolean = true
        var migrationCompletedMarker: Boolean = false
        var failNextCommit: Boolean = false
        var cleanupCalls: Int = 0
        val newFolders = mutableListOf<KraftFolderEntity>()
        val newFolderApps = mutableListOf<FolderAppCrossRef>()

        override suspend fun legacyDatabaseExists(): Boolean = legacyExists

        override suspend fun readLegacySnapshot(): LegacyConfigSnapshot? =
            if (legacyExists) legacySnapshotData else null

        override suspend fun isMigrationMarkedCompleted(): Boolean = migrationCompletedMarker

        override suspend fun commitMigrationAtomically(
            folders: List<KraftFolderEntity>,
            folderApps: List<FolderAppCrossRef>,
            completedAtMillis: Long
        ) {
            if (failNextCommit) {
                throw IllegalStateException("Simulated transient SQLite I/O failure")
            }
            newFolders.clear()
            newFolders.addAll(folders)
            newFolderApps.clear()
            newFolderApps.addAll(folderApps)
            migrationCompletedMarker = true
        }

        override suspend fun cleanupLegacyDatabaseFiles() {
            cleanupCalls++
            legacyExists = false
        }
    }

    private fun sampleMessage(
        key: String,
        sender: String,
        content: String,
        ts: Long,
        channel: MessageChannel = MessageChannel.WECHAT,
        token: String? = "token_$key"
    ): MessageReceiptItem = MessageReceiptItem(
        id = ts,
        notificationKey = key,
        channel = channel,
        sender = sender,
        content = content,
        timestampMillis = ts,
        isOutgoing = false,
        isUnread = true,
        hasLiveRemoteInput = token != null,
        conversationKey = ReplyTargetBinding.buildConversationKey(channel.packageName, sender),
        replyActionToken = token
    )

    private fun snapshotOf(msg: MessageReceiptItem): LiveReplyTargetSnapshot = LiveReplyTargetSnapshot(
        notificationKey = msg.notificationKey,
        packageName = msg.channel.packageName,
        conversationKey = msg.conversationKey.ifBlank {
            ReplyTargetBinding.buildConversationKey(msg.channel.packageName, msg.sender)
        },
        sender = msg.sender,
        replyActionToken = msg.replyActionToken,
        hasRemoteInput = msg.hasLiveRemoteInput && msg.replyActionToken != null
    )

    private fun resolveAppModuleDir(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "src/main/AndroidManifest.xml").exists()) {
            cwd
        } else {
            File(cwd, "app")
        }
    }

    private fun parseXml(file: File) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)

    private fun extractPaths(parent: Element, tagName: String): List<String> {
        val nodes = parent.getElementsByTagName(tagName)
        val result = mutableListOf<String>()
        for (i in 0 until nodes.length) {
            val elem = nodes.item(i) as Element
            result += "${elem.getAttribute("domain")}:${elem.getAttribute("path")}"
        }
        return result
    }
}
