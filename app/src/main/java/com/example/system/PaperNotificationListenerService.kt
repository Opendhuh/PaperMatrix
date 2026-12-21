package com.example.system

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.data.local.ChatReceiptRepository
import com.example.data.local.IncomingNotificationRecord
import com.example.data.model.MessageChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 纸阵桌面系统通知监听服务。
 *
 * 职责：
 * 1. 直接在服务层通过 [ChatReceiptRepository] 将 QQ（`com.tencent.mobileqq`）与微信（`com.tencent.mm`）
 *    新消息及更新持久化至独立聊天缓存库（桌面界面尚未打开也不漏记，重复或更新通知自动去重/原地更新）；
 * 2. 为每条活跃聊天通知提取具体会话标识（`shortcutId` + 发送人）与回复动作指纹（`replyActionToken`），
 *    防止聊天应用复用同一 notificationKey 时误发给其他联系人；
 * 3. 服务重连（[onListenerConnected]）时同步所有当前活跃通知并重建 RemoteInput 句柄；
 * 4. 统计全机可清理通知的按包名未读数量，为牛皮纸档案袋提供克制的专色点阵 / `[99+]` 未读角标。
 */
class PaperNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val chatRepository by lazy { ChatReceiptRepository.getInstance(applicationContext) }

    override fun onListenerConnected() {
        super.onListenerConnected()
        syncAllActiveNotifications()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return
        refreshAllUnreadCounts()

        val parsed = parseChatNotification(sbn) ?: return
        NotificationBridge.registerHandle(parsed.first)

        serviceScope.launch {
            runCatching {
                chatRepository.upsertIncomingNotification(
                    record = parsed.second,
                    markUnreadOnUpdate = true
                )
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        if (sbn != null) {
            NotificationBridge.removeHandle(sbn.key)
        }
        refreshAllUnreadCounts()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    /** 服务重连时全量重建活跃句柄、同步未入库的活跃聊天通知并刷新未读数 */
    private fun syncAllActiveNotifications() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        updateUnreadCountsFrom(active)

        val liveHandles = mutableListOf<LiveNotificationHandle>()
        val chatRecords = mutableListOf<IncomingNotificationRecord>()

        for (item in active) {
            val parsed = parseChatNotification(item) ?: continue
            liveHandles += parsed.first
            chatRecords += parsed.second
        }

        NotificationBridge.replaceAllHandles(liveHandles)

        if (chatRecords.isNotEmpty()) {
            serviceScope.launch {
                runCatching {
                    chatRepository.syncActiveNotifications(chatRecords)
                }
            }
        }
    }

    private fun parseChatNotification(
        sbn: StatusBarNotification
    ): Pair<LiveNotificationHandle, IncomingNotificationRecord>? {
        val channel = MessageChannel.fromPackage(sbn.packageName) ?: return null
        val notification = sbn.notification ?: return null

        // 过滤常驻服务通知与分组汇总摘要通知
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        if (isOngoing || isGroupSummary) return null

        val extras = notification.extras ?: return null
        val senderRaw = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
            .ifBlank { extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty() }
        val body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()
            ?.trim()
            .orEmpty()
        if (senderRaw.isEmpty() && body.isEmpty()) return null

        val cleanSender = senderRaw.ifBlank { channel.displayName }
        val shortcutId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notification.shortcutId?.trim().orEmpty()
        } else {
            ""
        }
        val conversationKey = ReplyTargetBinding.buildConversationKey(
            packageName = sbn.packageName,
            sender = cleanSender,
            shortcutId = shortcutId
        )

        // 检索包含 RemoteInput 的快捷回复 Action，并构建唯一动作指纹
        val replyAction = notification.actions?.firstOrNull { action ->
            !action.remoteInputs.isNullOrEmpty()
        }
        val remoteInput = replyAction?.remoteInputs?.firstOrNull()
        val actionIntent = replyAction?.actionIntent
        val replyActionToken = if (actionIntent != null && remoteInput != null) {
            ReplyTargetBinding.buildReplyActionToken(
                notificationKey = sbn.key,
                conversationKey = conversationKey,
                remoteInputResultKey = remoteInput.resultKey.orEmpty(),
                actionTitle = replyAction.title?.toString().orEmpty(),
                actionIdentityHash = actionIntent.hashCode()
            )
        } else {
            null
        }

        val handle = LiveNotificationHandle(
            notificationKey = sbn.key,
            packageName = sbn.packageName,
            sender = cleanSender,
            conversationKey = conversationKey,
            replyActionToken = replyActionToken,
            replyActionIntent = actionIntent,
            remoteInput = remoteInput,
            contentIntent = notification.contentIntent
        )
        val record = IncomingNotificationRecord(
            notificationKey = sbn.key,
            channel = channel,
            sender = cleanSender,
            content = body.ifBlank { "[收到一条新消息]" },
            timestampMillis = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
        return handle to record
    }

    private fun refreshAllUnreadCounts() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        updateUnreadCountsFrom(active)
    }

    private fun updateUnreadCountsFrom(active: Array<StatusBarNotification>) {
        val counts = mutableMapOf<String, Int>()
        for (item in active) {
            val flags = item.notification?.flags ?: 0
            val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
            val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
            if (!isOngoing && !isGroupSummary) {
                counts[item.packageName] = (counts[item.packageName] ?: 0) + 1
            }
        }
        NotificationBridge.updateUnreadCounts(counts)
    }
}
