package com.example.data.local

import android.content.Context
import com.example.data.model.MessageChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 待入库的标准化聊天通知快照 */
data class IncomingNotificationRecord(
    val notificationKey: String,
    val channel: MessageChannel,
    val sender: String,
    val content: String,
    val timestampMillis: Long
)

/** 去重与更新决策结果 */
sealed class NotificationPersistAction {
    data object SkipDuplicate : NotificationPersistAction()
    data class UpdateExisting(
        val id: Long,
        val sender: String,
        val content: String,
        val timestampMillis: Long,
        val isUnread: Boolean
    ) : NotificationPersistAction()

    data class InsertNew(val entity: CachedMessageEntity) : NotificationPersistAction()
}

/**
 * 纯 Kotlin 通知去重与更新规划器（便于独立单元测试）：
 * - 相同 notificationKey 且同一发送人、正文完全一致：视为重复投递或重连重刷，直接跳过；
 * - 相同 notificationKey 且同一发送人但正文已更新：原地更新该会话的最新来信记录；
 * - 相同 notificationKey 但发送人不同（聊天应用复用同一通知标识给不同会话）：
 *   绝不覆盖原会话记录，而是插入新会话记录，避免联系人 A 的记录被联系人 B 篡改；
 * - 全新 notificationKey：写入新回执记录。
 */
object ChatReceiptSyncPlanner {

    fun decide(
        existing: CachedMessageEntity?,
        incoming: IncomingNotificationRecord,
        markUnreadOnUpdate: Boolean = true
    ): NotificationPersistAction {
        val cleanSender = incoming.sender.trim().ifBlank { incoming.channel.displayName }
        val cleanContent = incoming.content.trim().ifBlank { "[收到一条新消息]" }

        if (existing != null && existing.sender == cleanSender) {
            if (existing.content == cleanContent) {
                return NotificationPersistAction.SkipDuplicate
            }
            return NotificationPersistAction.UpdateExisting(
                id = existing.id,
                sender = cleanSender,
                content = cleanContent,
                timestampMillis = maxOf(existing.timestampMillis, incoming.timestampMillis),
                isUnread = if (markUnreadOnUpdate) true else existing.isUnread
            )
        }

        return NotificationPersistAction.InsertNew(
            CachedMessageEntity(
                notificationKey = incoming.notificationKey,
                channelPackage = incoming.channel.packageName,
                sender = cleanSender,
                content = cleanContent,
                timestampMillis = incoming.timestampMillis,
                isOutgoing = false,
                isUnread = true,
                isSimulated = false
            )
        )
    }
}

/**
 * 独立聊天通知回执数据层（由 NotificationListenerService 与 LauncherViewModel 共享）。
 *
 * 解决三大问题：
 * 1. 桌面 UI 尚未打开或进程仅拉起通知服务时，通知仍能直接持久化至独立聊天缓存库，不漏记；
 * 2. 同一会话通知多次更新或重复投递时，通过互斥锁 + [ChatReceiptSyncPlanner] 去重/原地更新；
 *    不同会话复用同一 notificationKey 时按 (notificationKey, sender) 区分，不互相覆盖；
 * 3. 通知服务重连（`onListenerConnected`）时，可安全同步当前所有活跃通知而不重复入库。
 */
class ChatReceiptRepository private constructor(
    private val messageDao: MessageDao
) {

    private val writeMutex = Mutex()

    fun observeRecentMessages(): Flow<List<CachedMessageEntity>> = messageDao.observeRecentMessages()

    /** 单条新通知或更新通知入库（线程安全、自动去重/更新，且不混淆复用 key 的不同会话） */
    suspend fun upsertIncomingNotification(
        record: IncomingNotificationRecord,
        markUnreadOnUpdate: Boolean = true
    ): Boolean = writeMutex.withLock {
        val cleanSender = record.sender.trim().ifBlank { record.channel.displayName }
        val existing = messageDao.findLatestIncomingByKeyAndSender(record.notificationKey, cleanSender)
        when (val action = ChatReceiptSyncPlanner.decide(existing, record, markUnreadOnUpdate)) {
            is NotificationPersistAction.SkipDuplicate -> false
            is NotificationPersistAction.UpdateExisting -> {
                messageDao.updateIncomingMessage(
                    id = action.id,
                    sender = action.sender,
                    content = action.content,
                    timestampMillis = action.timestampMillis,
                    isUnread = action.isUnread
                )
                true
            }
            is NotificationPersistAction.InsertNew -> {
                messageDao.insertMessage(action.entity)
                messageDao.trimOldMessages()
                true
            }
        }
    }

    /** 服务重连时批量同步所有仍活跃的 QQ / 微信通知（按时间升序合并，已存在且无变更的自动跳过） */
    suspend fun syncActiveNotifications(records: List<IncomingNotificationRecord>): Int {
        var changedCount = 0
        val sorted = records.sortedBy { it.timestampMillis }
        for (record in sorted) {
            if (upsertIncomingNotification(record, markUnreadOnUpdate = false)) {
                changedCount++
            }
        }
        return changedCount
    }

    /** 记录已通过 RemoteInput 成功发出的快捷回复回执 */
    suspend fun recordOutgoingReply(
        notificationKey: String,
        channel: MessageChannel,
        recipientName: String,
        replyText: String,
        timestampMillis: Long = System.currentTimeMillis()
    ) = writeMutex.withLock {
        messageDao.markConversationRead(notificationKey)
        messageDao.insertMessage(
            CachedMessageEntity(
                notificationKey = notificationKey,
                channelPackage = channel.packageName,
                sender = "我 → $recipientName",
                content = replyText,
                timestampMillis = timestampMillis,
                isOutgoing = true,
                isUnread = false,
                isSimulated = false
            )
        )
        messageDao.trimOldMessages()
    }

    suspend fun markAllRead() = messageDao.markAllRead()

    suspend fun markConversationRead(notificationKey: String) = messageDao.markConversationRead(notificationKey)

    suspend fun purgeSimulatedMessages() = messageDao.deleteSimulatedMessages()

    suspend fun clearAll() = messageDao.clearAll()

    companion object {
        @Volatile
        private var instance: ChatReceiptRepository? = null

        fun getInstance(context: Context): ChatReceiptRepository {
            return instance ?: synchronized(this) {
                instance ?: ChatReceiptRepository(
                    ChatCacheDatabase.getInstance(context.applicationContext).messageDao()
                ).also { instance = it }
            }
        }
    }
}
