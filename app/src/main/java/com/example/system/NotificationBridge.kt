package com.example.system

import android.app.PendingIntent
import android.app.RemoteInput
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import com.example.data.model.MessageChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** 监听到的实时聊天通知事件 */
data class IncomingChatEvent(
    val notificationKey: String,
    val channel: MessageChannel,
    val sender: String,
    val content: String,
    val timestampMillis: Long,
    val hasRemoteInput: Boolean
)

/** 内存中持有的通知快捷回复与跳转句柄（绑定具体会话标识与回复动作指纹） */
data class LiveNotificationHandle(
    val notificationKey: String,
    val packageName: String,
    val sender: String,
    val conversationKey: String,
    val replyActionToken: String?,
    val replyActionIntent: PendingIntent?,
    val remoteInput: RemoteInput?,
    val contentIntent: PendingIntent?
) {
    fun toSnapshot(): LiveReplyTargetSnapshot = LiveReplyTargetSnapshot(
        notificationKey = notificationKey,
        packageName = packageName,
        conversationKey = conversationKey,
        sender = sender,
        replyActionToken = replyActionToken,
        hasRemoteInput = replyActionIntent != null && remoteInput != null && replyActionToken != null
    )
}

/** 快捷回复或原应用降级执行结果 */
sealed class QuickReplyResult {
    data object SentViaRemoteInput : QuickReplyResult()
    data object FallbackOpenedApp : QuickReplyResult()
    data object Failed : QuickReplyResult()
}

/**
 * 通知服务与 UI/ViewModel 之间的线程安全桥接层。
 * 负责维护活跃的 RemoteInput 句柄（含具体会话与回复动作指纹）、句柄变更版本号以及全机未读计数。
 */
object NotificationBridge {

    private val handles = ConcurrentHashMap<String, LiveNotificationHandle>()
    private val versionCounter = AtomicLong(0L)

    private val _handleVersion = MutableStateFlow(0L)
    val handleVersion: StateFlow<Long> = _handleVersion.asStateFlow()

    private val _unreadByPackage = MutableStateFlow<Map<String, Int>>(emptyMap())
    val unreadByPackage: StateFlow<Map<String, Int>> = _unreadByPackage.asStateFlow()

    fun registerHandle(handle: LiveNotificationHandle) {
        handles[handle.notificationKey] = handle
        _handleVersion.value = versionCounter.incrementAndGet()
    }

    fun removeHandle(notificationKey: String) {
        if (handles.remove(notificationKey) != null) {
            _handleVersion.value = versionCounter.incrementAndGet()
        }
    }

    /** 服务重连时以最新活跃通知集合替换旧句柄，清除已失效通知 */
    fun replaceAllHandles(activeHandles: List<LiveNotificationHandle>) {
        handles.clear()
        for (handle in activeHandles) {
            handles[handle.notificationKey] = handle
        }
        _handleVersion.value = versionCounter.incrementAndGet()
    }

    fun getLiveSnapshot(notificationKey: String): LiveReplyTargetSnapshot? {
        return handles[notificationKey]?.toSnapshot()
    }

    /** 发送前校验具体会话绑定与 RemoteInput 快捷回复动作指纹是否仍然一致且有效 */
    fun validateReplyBinding(binding: ReplyTargetBinding): ReplyValidationResult {
        val snapshot = handles[binding.notificationKey]?.toSnapshot()
            ?: return ReplyValidationResult.NOTIFICATION_EXPIRED
        return snapshot.validateAgainst(binding)
    }

    fun updateUnreadCounts(counts: Map<String, Int>) {
        _unreadByPackage.value = counts
    }

    fun clearPackageUnread(packageName: String) {
        val mutable = _unreadByPackage.value.toMutableMap()
        mutable.remove(packageName)
        _unreadByPackage.value = mutable
    }

    /**
     * 仅执行真实系统 [RemoteInput] 快捷回复：
     * - 发送前再次原子校验具体会话与回复动作指纹，防止聊天应用复用 notificationKey 导致错发给他人；
     * - 不擅自跳转或吞掉失效异常，以便上层精准保留草稿并提示用户重新选择或打开原应用。
     */
    fun sendRemoteInputOnly(
        context: Context,
        binding: ReplyTargetBinding,
        replyText: String
    ): RemoteInputSendResult {
        val handle = handles[binding.notificationKey] ?: return RemoteInputSendResult.NOTIFICATION_EXPIRED
        when (handle.toSnapshot().validateAgainst(binding)) {
            ReplyValidationResult.CONVERSATION_CHANGED -> return RemoteInputSendResult.CONVERSATION_CHANGED
            ReplyValidationResult.REPLY_ACTION_CHANGED -> return RemoteInputSendResult.REPLY_ACTION_CHANGED
            ReplyValidationResult.NO_REMOTE_INPUT -> return RemoteInputSendResult.NO_REMOTE_INPUT
            ReplyValidationResult.NOTIFICATION_EXPIRED -> return RemoteInputSendResult.NOTIFICATION_EXPIRED
            ReplyValidationResult.VALID -> Unit
        }

        val replyIntent = handle.replyActionIntent
        val remoteInput = handle.remoteInput
        if (replyIntent == null || remoteInput == null) {
            return RemoteInputSendResult.NO_REMOTE_INPUT
        }

        return try {
            val fillInIntent = Intent()
            val bundle = Bundle().apply {
                putCharSequence(remoteInput.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), fillInIntent, bundle)
            replyIntent.send(context, 0, fillInIntent)
            RemoteInputSendResult.SENT
        } catch (_: PendingIntent.CanceledException) {
            removeHandle(binding.notificationKey)
            RemoteInputSendResult.NOTIFICATION_EXPIRED
        } catch (_: SecurityException) {
            removeHandle(binding.notificationKey)
            RemoteInputSendResult.FAILED
        } catch (_: Exception) {
            RemoteInputSendResult.FAILED
        }
    }

    /** 打开原通知会话或拉起对应聊天应用（降级入口） */
    fun openConversationFallback(
        context: Context,
        notificationKey: String?,
        targetPackage: String
    ): QuickReplyResult {
        val handle = notificationKey?.takeIf { it.isNotBlank() }?.let { handles[it] }
        val contentIntent = handle?.contentIntent
        if (contentIntent != null) {
            val sent = runCatching {
                contentIntent.send()
                true
            }.getOrDefault(false)
            if (sent) return QuickReplyResult.FallbackOpenedApp
        }
        val launchIntent = context.packageManager.getLaunchIntentForPackage(targetPackage)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(launchIntent)
                QuickReplyResult.FallbackOpenedApp
            }.getOrDefault(QuickReplyResult.Failed)
        }
        return QuickReplyResult.Failed
    }

    /** 检查当前应用是否已获授系统「通知使用权」 */
    fun isNotificationAccessEnabled(context: Context): Boolean {
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val expected = ComponentName(context, PaperNotificationListenerService::class.java).flattenToString()
        val shortName = ComponentName(context, PaperNotificationListenerService::class.java).flattenToShortString()
        return enabledListeners.contains(expected) || enabledListeners.contains(shortName)
    }

    /** 检查当前桌面是否已成为系统默认主屏幕（Launcher） */
    fun isDefaultHomeLauncher(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
        val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.resolveActivity(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return resolveInfo?.activityInfo?.packageName == context.packageName
    }

    /** 打开系统通知使用权授权页 */
    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    /** 打开系统默认桌面选择页（Android 10+ 优先 RoleManager，降级至 ACTION_HOME_SETTINGS） */
    fun openDefaultHomeSettings(context: Context) {
        val opened = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME) && !roleManager.isRoleHeld(RoleManager.ROLE_HOME)) {
                runCatching {
                    val intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
            } else {
                false
            }
        } else {
            false
        }
        if (!opened) {
            val fallback = Intent(Settings.ACTION_HOME_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }
        }
    }
}
