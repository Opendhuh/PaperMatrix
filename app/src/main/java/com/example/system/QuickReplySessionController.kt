package com.example.system

import com.example.data.model.MessageChannel
import com.example.data.model.MessageReceiptItem
import com.example.data.model.PrivacyMaskStyle

/** 快捷回复前置校验结果 */
enum class ReplyValidationResult {
    VALID,
    NOTIFICATION_EXPIRED,
    NO_REMOTE_INPUT,
    CONVERSATION_CHANGED,
    REPLY_ACTION_CHANGED
}

/** RemoteInput 实际发送执行结果 */
enum class RemoteInputSendResult {
    SENT,
    NOTIFICATION_EXPIRED,
    NO_REMOTE_INPUT,
    CONVERSATION_CHANGED,
    REPLY_ACTION_CHANGED,
    FAILED
}

/**
 * 草稿绑定的具体会话与回复动作指纹：
 * 即使聊天应用对不同会话复用了同一个 notificationKey，conversationKey / sender / replyActionToken
 * 仍能立即识别对象或回复动作变化，阻止误发并保留草稿。
 */
data class ReplyTargetBinding(
    val notificationKey: String,
    val channel: MessageChannel,
    val conversationKey: String,
    val sender: String,
    val replyActionToken: String?
) {
    companion object {
        fun buildConversationKey(
            packageName: String,
            sender: String,
            shortcutId: String? = null
        ): String {
            val cleanShortcut = shortcutId?.trim().orEmpty()
            val cleanSender = sender.trim()
            return if (cleanShortcut.isNotEmpty()) {
                "$packageName|shortcut:$cleanShortcut|sender:$cleanSender"
            } else {
                "$packageName|sender:$cleanSender"
            }
        }

        fun buildReplyActionToken(
            notificationKey: String,
            conversationKey: String,
            remoteInputResultKey: String,
            actionTitle: String,
            actionIdentityHash: Int
        ): String = "$notificationKey|$conversationKey|$remoteInputResultKey|$actionTitle|$actionIdentityHash"

        fun fromMessage(item: MessageReceiptItem): ReplyTargetBinding {
            val resolvedConversationKey = item.conversationKey.ifBlank {
                buildConversationKey(item.channel.packageName, item.sender)
            }
            return ReplyTargetBinding(
                notificationKey = item.notificationKey,
                channel = item.channel,
                conversationKey = resolvedConversationKey,
                sender = item.sender,
                replyActionToken = item.replyActionToken
            )
        }
    }
}

/** 当前系统通知栏中某个 notificationKey 对应的实时快照（纯 Kotlin，便于测试） */
data class LiveReplyTargetSnapshot(
    val notificationKey: String,
    val packageName: String,
    val conversationKey: String,
    val sender: String,
    val replyActionToken: String?,
    val hasRemoteInput: Boolean
) {
    fun validateAgainst(binding: ReplyTargetBinding): ReplyValidationResult {
        if (packageName != binding.channel.packageName ||
            conversationKey != binding.conversationKey ||
            sender != binding.sender
        ) {
            return ReplyValidationResult.CONVERSATION_CHANGED
        }
        if (!hasRemoteInput || replyActionToken == null) {
            return ReplyValidationResult.NO_REMOTE_INPUT
        }
        if (binding.replyActionToken != null && replyActionToken != binding.replyActionToken) {
            return ReplyValidationResult.REPLY_ACTION_CHANGED
        }
        return ReplyValidationResult.VALID
    }
}

/** 卡片 2 快捷回复栏的明确提示条（仅在解锁后的消息卡内展示，绝不进入锁定态界面或全局无姓名提示条） */
data class QuickReplyNotice(
    val message: String,
    val isError: Boolean,
    val requiresReconfirmation: Boolean = false,
    val fallbackChannel: MessageChannel? = null,
    val fallbackNotificationKey: String? = null
)

/**
 * 卡片 2 快捷回复会话与草稿状态：
 * - 绑定具体会话与回复动作，变更/失效/失败时完整保留草稿；
 * - 点击「重选会话 / 重选」后进入 [isAwaitingRecipientSelection] 待选择状态，
 *   清空当前收件人并禁用发送，直到用户在消息列表中明确点选联系人后才重新启用发送。
 */
data class QuickReplySessionState(
    val draftText: String = "",
    val pinnedTarget: MessageReceiptItem? = null,
    val pinnedBinding: ReplyTargetBinding? = null,
    val isTargetPinned: Boolean = false,
    val isAwaitingRecipientSelection: Boolean = false,
    val requiresRecipientReconfirmation: Boolean = false,
    val notice: QuickReplyNotice? = null
) {
    /** 仅当存在已确认收件人、非待选态、非待重确认态且草稿非空时允许启用发送 */
    val canSend: Boolean
        get() = draftText.trim().isNotEmpty() &&
            pinnedTarget != null &&
            pinnedBinding != null &&
            !isAwaitingRecipientSelection &&
            !requiresRecipientReconfirmation
}

/** 发送前决策（bannerMessage 严格不含联系人姓名或消息正文） */
sealed class PreparedReplyAction {
    data object Ignore : PreparedReplyAction()
    data class BlockedWithNotice(
        val notice: QuickReplyNotice,
        val bannerMessage: String
    ) : PreparedReplyAction()

    data class ReadyToSend(
        val target: MessageReceiptItem,
        val binding: ReplyTargetBinding,
        val text: String
    ) : PreparedReplyAction()
}

/**
 * 纯 Kotlin 快捷回复会话状态机（无 Android 依赖，便于单元测试验收）：
 * 1. 开始编辑或主动点选会话时，将草稿绑定至具体会话（conversationKey + sender）与回复动作指纹（replyActionToken）；
 * 2. 即使聊天应用复用同一个 notificationKey 给新会话（如联系人 B 复用联系人 A 的通知标识），或替换了回复动作，
 *    也绝不静默切换对象，而是立即拦截发送、保留草稿并要求用户重新确认收件人；
 * 3. 点击「重选会话 / 重选」按钮（[releasePinnedTarget]）后，进入明确待选择状态（`isAwaitingRecipientSelection = true`），
 *    不自动选中最新来信、保持草稿并禁用发送，直到用户显式调用 [selectTarget] 选中目标联系人后才恢复发送；
 * 4. 全局提示条文案严格无联系人姓名，会话详情仅在解锁后的消息卡内展示；
 * 5. 仅当 RemoteInput 真实发送成功后才清空草稿并解除编辑绑定。
 */
class QuickReplySessionController {

    var state: QuickReplySessionState = QuickReplySessionState()
        private set

    fun onMessagesUpdated(
        messages: List<MessageReceiptItem>,
        snapshotProvider: (String) -> LiveReplyTargetSnapshot?
    ): QuickReplySessionState {
        val current = state
        // 处于「等待用户点选收件人」状态时，绝不因新消息到达而自动选中最新来信
        if (current.isAwaitingRecipientSelection) {
            return state
        }

        val pinned = current.pinnedTarget
        val binding = current.pinnedBinding ?: pinned?.let { ReplyTargetBinding.fromMessage(it) }
        val shouldKeepPinned = current.isTargetPinned || current.draftText.isNotEmpty()

        if (shouldKeepPinned && pinned != null && binding != null) {
            // 按 notificationKey + sender 精确匹配原会话行，绝不把复用同一 key 的其他联系人误认为原会话
            val matchedSameConversation = messages.firstOrNull {
                !it.isOutgoing &&
                    it.notificationKey == binding.notificationKey &&
                    it.channel == binding.channel &&
                    it.sender == binding.sender
            }
            val liveSnapshot = snapshotProvider(binding.notificationKey)
            val validation = liveSnapshot?.validateAgainst(binding)
                ?: ReplyValidationResult.NOTIFICATION_EXPIRED

            return when (validation) {
                ReplyValidationResult.CONVERSATION_CHANGED -> {
                    val notice = QuickReplyNotice(
                        message = "原通知标识已被新会话替换，已拦截发往「${binding.sender}」并保留草稿；请重新选择会话或打开${binding.channel.displayName}",
                        isError = true,
                        requiresReconfirmation = true,
                        fallbackChannel = binding.channel,
                        fallbackNotificationKey = null
                    )
                    state = current.copy(
                        pinnedTarget = (matchedSameConversation ?: pinned).copy(hasLiveRemoteInput = false),
                        pinnedBinding = binding,
                        requiresRecipientReconfirmation = true,
                        notice = notice
                    )
                    state
                }

                ReplyValidationResult.REPLY_ACTION_CHANGED -> {
                    val notice = QuickReplyNotice(
                        message = "「${binding.sender}」的回复动作已变更，已暂停发送并保留草稿；请重新选择或确认收件人",
                        isError = true,
                        requiresReconfirmation = true,
                        fallbackChannel = binding.channel,
                        fallbackNotificationKey = binding.notificationKey
                    )
                    state = current.copy(
                        pinnedTarget = (matchedSameConversation ?: pinned).copy(hasLiveRemoteInput = false),
                        pinnedBinding = binding,
                        requiresRecipientReconfirmation = true,
                        notice = notice
                    )
                    state
                }

                ReplyValidationResult.VALID -> {
                    val updatedTarget = (matchedSameConversation ?: pinned).copy(
                        hasLiveRemoteInput = true,
                        conversationKey = binding.conversationKey,
                        replyActionToken = binding.replyActionToken ?: liveSnapshot?.replyActionToken
                    )
                    state = current.copy(
                        pinnedTarget = updatedTarget,
                        pinnedBinding = binding.copy(
                            replyActionToken = binding.replyActionToken ?: liveSnapshot?.replyActionToken
                        )
                    )
                    state
                }

                ReplyValidationResult.NOTIFICATION_EXPIRED,
                ReplyValidationResult.NO_REMOTE_INPUT -> {
                    state = current.copy(
                        pinnedTarget = (matchedSameConversation ?: pinned).copy(hasLiveRemoteInput = false),
                        pinnedBinding = binding
                    )
                    state
                }
            }
        }

        // 未编辑、未手动固定且非待选态时，默认指向最新来信并同步绑定
        val defaultTarget = messages.firstOrNull { !it.isOutgoing }
        state = current.copy(
            pinnedTarget = defaultTarget,
            pinnedBinding = defaultTarget?.let { ReplyTargetBinding.fromMessage(it) },
            isTargetPinned = false,
            isAwaitingRecipientSelection = false,
            requiresRecipientReconfirmation = false
        )
        return state
    }

    /** 用户在消息列表中明确点选某一来信会话：绑定该具体会话与回复动作，解除待选择限制并保留草稿 */
    fun selectTarget(
        target: MessageReceiptItem,
        isLocked: Boolean
    ): QuickReplySessionState {
        if (isLocked || target.isOutgoing) return state
        state = state.copy(
            pinnedTarget = target,
            pinnedBinding = ReplyTargetBinding.fromMessage(target),
            isTargetPinned = true,
            isAwaitingRecipientSelection = false,
            requiresRecipientReconfirmation = false,
            notice = null
        )
        return state
    }

    /**
     * 「重选会话 / 重选」按钮实际调用路径：
     * 进入待选择收件人状态，清除原收件人绑定、不自动选中最新来信、保持草稿并禁止发送，
     * 必须等用户显式点击上方某条消息（[selectTarget]）后才能重新启用发送。
     */
    fun releasePinnedTarget(isLocked: Boolean = false): QuickReplySessionState {
        if (isLocked) return state
        state = state.copy(
            pinnedTarget = null,
            pinnedBinding = null,
            isTargetPinned = false,
            isAwaitingRecipientSelection = true,
            requiresRecipientReconfirmation = true,
            notice = QuickReplyNotice(
                message = "已进入重选状态并保留草稿，请点击上方列表中的目标联系人后再发送",
                isError = false,
                requiresReconfirmation = false
            )
        )
        return state
    }

    fun onDraftChanged(
        newText: String,
        messages: List<MessageReceiptItem>,
        isLocked: Boolean
    ): QuickReplySessionState {
        if (isLocked) return state
        val current = state
        // 待选择收件人期间允许继续编辑草稿，但绝不自动绑定最新来信
        if (current.isAwaitingRecipientSelection) {
            state = current.copy(draftText = newText)
            return state
        }
        val targetToPin = current.pinnedTarget ?: messages.firstOrNull { !it.isOutgoing }
        val bindingToPin = current.pinnedBinding ?: targetToPin?.let { ReplyTargetBinding.fromMessage(it) }
        val pinActive = newText.isNotEmpty() || current.isTargetPinned
        state = current.copy(
            draftText = newText,
            pinnedTarget = targetToPin,
            pinnedBinding = bindingToPin,
            isTargetPinned = pinActive && targetToPin != null,
            notice = if (newText != current.draftText && !current.requiresRecipientReconfirmation) null else current.notice
        )
        return state
    }

    fun dismissNotice(): QuickReplySessionState {
        state = state.copy(notice = null)
        return state
    }

    fun clearAllOnMessagesCleared(): QuickReplySessionState {
        state = state.copy(
            pinnedTarget = null,
            pinnedBinding = null,
            isTargetPinned = false,
            isAwaitingRecipientSelection = false,
            requiresRecipientReconfirmation = false,
            notice = null
        )
        return state
    }

    /** 发送前校验：检查隐私锁、待选择状态、收件会话绑定、回复动作指纹及 RemoteInput 有效性 */
    fun prepareSend(
        isLocked: Boolean,
        messages: List<MessageReceiptItem>,
        validator: (ReplyTargetBinding) -> ReplyValidationResult
    ): PreparedReplyAction {
        if (isLocked) return PreparedReplyAction.Ignore

        val trimmed = state.draftText.trim()
        if (trimmed.isEmpty()) return PreparedReplyAction.Ignore

        // 处于「重选会话待点选」状态时严格阻止发送，绝不自动回退到最新来信
        if (state.isAwaitingRecipientSelection) {
            val notice = QuickReplyNotice(
                message = "尚未选定收件人，草稿已保留；请在上方消息列表中点选目标联系人后再发送",
                isError = true,
                requiresReconfirmation = false
            )
            state = state.copy(notice = notice)
            return PreparedReplyAction.BlockedWithNotice(
                notice = notice,
                bannerMessage = PrivacyRedactionPolicy.globalQuickReplyAwaitingSelectionBanner()
            )
        }

        val target = state.pinnedTarget ?: messages.firstOrNull { !it.isOutgoing }
        if (target == null) {
            val notice = QuickReplyNotice(
                message = "暂无可回复的会话，草稿已保留，请收到新通知后重新选择会话",
                isError = true
            )
            state = state.copy(notice = notice)
            return PreparedReplyAction.BlockedWithNotice(
                notice = notice,
                bannerMessage = PrivacyRedactionPolicy.globalQuickReplyNoTargetBanner()
            )
        }

        val binding = state.pinnedBinding ?: ReplyTargetBinding.fromMessage(target)

        // 若此前已检测到会话或回复动作变化，用户未重新选择确认前一律阻止发送
        if (state.requiresRecipientReconfirmation) {
            val notice = state.notice ?: QuickReplyNotice(
                message = "会话或回复动作已变化，草稿已保留；请重新选择收件人后再发送",
                isError = true,
                requiresReconfirmation = true,
                fallbackChannel = binding.channel,
                fallbackNotificationKey = null
            )
            state = state.copy(pinnedTarget = target, pinnedBinding = binding, isTargetPinned = true, notice = notice)
            return PreparedReplyAction.BlockedWithNotice(
                notice = notice,
                bannerMessage = PrivacyRedactionPolicy.globalQuickReplyBanner(ReplyValidationResult.CONVERSATION_CHANGED)
            )
        }

        // 发送前固定该绑定，防止发送期间切换
        state = state.copy(pinnedTarget = target, pinnedBinding = binding, isTargetPinned = true)

        return when (val result = validator(binding)) {
            ReplyValidationResult.VALID -> PreparedReplyAction.ReadyToSend(target, binding, trimmed)

            ReplyValidationResult.CONVERSATION_CHANGED -> {
                val msg = "原通知标识已变更为其他会话，已拦截发往「${binding.sender}」并保留草稿；请重新选择会话或打开${binding.channel.displayName}"
                val notice = QuickReplyNotice(
                    message = msg,
                    isError = true,
                    requiresReconfirmation = true,
                    fallbackChannel = binding.channel,
                    fallbackNotificationKey = null
                )
                state = state.copy(
                    pinnedTarget = target.copy(hasLiveRemoteInput = false),
                    requiresRecipientReconfirmation = true,
                    notice = notice
                )
                PreparedReplyAction.BlockedWithNotice(
                    notice = notice,
                    bannerMessage = PrivacyRedactionPolicy.globalQuickReplyBanner(result)
                )
            }

            ReplyValidationResult.REPLY_ACTION_CHANGED -> {
                val msg = "「${binding.sender}」的回复动作已更新，已阻止发送并保留草稿；请重新选择会话确认收件人"
                val notice = QuickReplyNotice(
                    message = msg,
                    isError = true,
                    requiresReconfirmation = true,
                    fallbackChannel = binding.channel,
                    fallbackNotificationKey = binding.notificationKey
                )
                state = state.copy(
                    pinnedTarget = target.copy(hasLiveRemoteInput = false),
                    requiresRecipientReconfirmation = true,
                    notice = notice
                )
                PreparedReplyAction.BlockedWithNotice(
                    notice = notice,
                    bannerMessage = PrivacyRedactionPolicy.globalQuickReplyBanner(result)
                )
            }

            ReplyValidationResult.NOTIFICATION_EXPIRED -> {
                val msg = "「${binding.sender}」的通知已失效，草稿已保留；请重新选择会话或打开${binding.channel.displayName}"
                val notice = QuickReplyNotice(
                    message = msg,
                    isError = true,
                    requiresReconfirmation = true,
                    fallbackChannel = binding.channel,
                    fallbackNotificationKey = null
                )
                state = state.copy(
                    pinnedTarget = target.copy(hasLiveRemoteInput = false),
                    notice = notice
                )
                PreparedReplyAction.BlockedWithNotice(
                    notice = notice,
                    bannerMessage = PrivacyRedactionPolicy.globalQuickReplyBanner(result)
                )
            }

            ReplyValidationResult.NO_REMOTE_INPUT -> {
                val msg = "「${binding.sender}」的通知不支持快捷回复，草稿已保留；请打开${binding.channel.displayName}回复"
                val notice = QuickReplyNotice(
                    message = msg,
                    isError = true,
                    fallbackChannel = binding.channel,
                    fallbackNotificationKey = binding.notificationKey
                )
                state = state.copy(
                    pinnedTarget = target.copy(hasLiveRemoteInput = false),
                    notice = notice
                )
                PreparedReplyAction.BlockedWithNotice(
                    notice = notice,
                    bannerMessage = PrivacyRedactionPolicy.globalQuickReplyBanner(result)
                )
            }
        }
    }

    /**
     * 发送结果回写：
     * - 仅成功发送才清空草稿；任何变更/失效/失败均完整保留草稿；
     * - 返回的全局提示文案（Pair.second）严格不含联系人姓名，确保锁屏或超时锁后无姓名泄露。
     */
    fun onSendCompleted(
        result: RemoteInputSendResult,
        target: MessageReceiptItem
    ): Pair<QuickReplySessionState, String> {
        val globalBanner = PrivacyRedactionPolicy.globalQuickReplySendBanner(result)
        return when (result) {
            RemoteInputSendResult.SENT -> {
                state = state.copy(
                    draftText = "",
                    isTargetPinned = false,
                    isAwaitingRecipientSelection = false,
                    requiresRecipientReconfirmation = false,
                    notice = null
                )
                state to globalBanner
            }

            RemoteInputSendResult.CONVERSATION_CHANGED -> {
                val msg = "原通知标识已被其他会话占用，已拦截发往「${target.sender}」并保留草稿；请重新选择会话或打开${target.channel.displayName}"
                state = state.copy(
                    pinnedTarget = target.copy(hasLiveRemoteInput = false),
                    isTargetPinned = true,
                    requiresRecipientReconfirmation = true,
                    notice = QuickReplyNotice(
                        message = msg,
                        isError = true,
                        requiresReconfirmation = true,
                        fallbackChannel = target.channel,
                        fallbackNotificationKey = null
                    )
                )
                state to globalBanner
            }

            RemoteInputSendResult.REPLY_ACTION_CHANGED -> {
                val msg = "「${target.sender}」的回复动作已变化，已阻止发送并保留草稿；请重新选择会话确认收件人"
                state = state.copy(
                    pinnedTarget = target.copy(hasLiveRemoteInput = false),
                    isTargetPinned = true,
                    requiresRecipientReconfirmation = true,
                    notice = QuickReplyNotice(
                        message = msg,
                        isError = true,
                        requiresReconfirmation = true,
                        fallbackChannel = target.channel,
                        fallbackNotificationKey = target.notificationKey
                    )
                )
                state to globalBanner
            }

            RemoteInputSendResult.NOTIFICATION_EXPIRED -> {
                val msg = "「${target.sender}」的通知已失效，草稿已保留；请重新选择会话或打开${target.channel.displayName}"
                state = state.copy(
                    pinnedTarget = target.copy(hasLiveRemoteInput = false),
                    isTargetPinned = true,
                    requiresRecipientReconfirmation = true,
                    notice = QuickReplyNotice(
                        message = msg,
                        isError = true,
                        requiresReconfirmation = true,
                        fallbackChannel = target.channel,
                        fallbackNotificationKey = null
                    )
                )
                state to globalBanner
            }

            RemoteInputSendResult.NO_REMOTE_INPUT -> {
                val msg = "该通知不含快捷回复动作，草稿已保留；请点击下方按钮打开${target.channel.displayName}"
                state = state.copy(
                    pinnedTarget = target.copy(hasLiveRemoteInput = false),
                    isTargetPinned = true,
                    notice = QuickReplyNotice(
                        message = msg,
                        isError = true,
                        fallbackChannel = target.channel,
                        fallbackNotificationKey = target.notificationKey
                    )
                )
                state to globalBanner
            }

            RemoteInputSendResult.FAILED -> {
                val msg = "回复「${target.sender}」失败，草稿已保留；可重试、重选会话或打开${target.channel.displayName}"
                state = state.copy(
                    isTargetPinned = true,
                    notice = QuickReplyNotice(
                        message = msg,
                        isError = true,
                        fallbackChannel = target.channel,
                        fallbackNotificationKey = target.notificationKey
                    )
                )
                state to globalBanner
            }
        }
    }
}

/**
 * 隐私遮蔽占位文案与全局无姓名提示策略：
 * - 所有锁定态占位文案严禁混入发送人、正文或草稿；
 * - 所有全局提示条文案（快捷回复成功/失败/拦截/待选收件人）统一不含联系人姓名，即使提示条正在展示时触发息屏锁或超时锁，
 *   界面与读屏无障碍语义中也不会出现任何联系人姓名。
 */
object PrivacyRedactionPolicy {

    const val DEFAULT_LOCKED_ON_PROCESS_START = true

    fun peekHeaderPlaceholder(style: PrivacyMaskStyle): String = when (style) {
        PrivacyMaskStyle.TRACING_PAPER_BLUR -> "02 // [VELLUM LOCKED] 隐私已锁"
        PrivacyMaskStyle.DOT_MATRIX_MOSAIC -> "02 // [DOT.MOSAIC] 隐私已锁"
        PrivacyMaskStyle.ASCII_REDACTION -> "02 // [CLASSIFIED] ████"
    }

    fun peekBodyPlaceholder(style: PrivacyMaskStyle): String = when (style) {
        PrivacyMaskStyle.TRACING_PAPER_BLUR -> "░░░░░░░░░░░░░░░░ · 已遮蔽"
        PrivacyMaskStyle.DOT_MATRIX_MOSAIC -> "●○●●○●○●●○●○●●○●"
        PrivacyMaskStyle.ASCII_REDACTION -> "████████████████████"
    }

    fun expandedMaskTitle(style: PrivacyMaskStyle): String = when (style) {
        PrivacyMaskStyle.TRACING_PAPER_BLUR -> "VELLUM // 硫酸纸隐私遮蔽"
        PrivacyMaskStyle.DOT_MATRIX_MOSAIC -> "DOT.MOSAIC // 点阵马赛克遮蔽"
        PrivacyMaskStyle.ASCII_REDACTION -> "[CLASSIFIED // ASCII 机密涂黑]"
    }

    fun lockedInputPlaceholder(): String = "隐私已锁定 · 解锁后可查看并回复"

    fun lockedAccessibilityLabel(style: PrivacyMaskStyle): String =
        "消息回执已开启${style.label}隐私保护，发送人、正文和草稿已隐藏，双击卡片或点击解锁按钮后查看"

    fun globalQuickReplyNoTargetBanner(): String = "暂无可回复会话，草稿已保留"

    fun globalQuickReplyAwaitingSelectionBanner(): String = "请先在消息卡中点选收件人后再发送，草稿已保留"

    fun globalQuickReplyBanner(validation: ReplyValidationResult): String = when (validation) {
        ReplyValidationResult.VALID -> "快捷回复已准备发送"
        ReplyValidationResult.NOTIFICATION_EXPIRED -> "原通知已失效，草稿已保留，请在消息卡重选会话"
        ReplyValidationResult.NO_REMOTE_INPUT -> "当前通知不支持快捷回复，草稿已保留"
        ReplyValidationResult.CONVERSATION_CHANGED -> "会话已变更，已拦截发送并保留草稿，请重新选择收件人"
        ReplyValidationResult.REPLY_ACTION_CHANGED -> "回复动作已更新，已拦截发送并保留草稿，请重新确认收件人"
    }

    fun globalQuickReplySendBanner(result: RemoteInputSendResult): String = when (result) {
        RemoteInputSendResult.SENT -> "快捷回复已发送"
        RemoteInputSendResult.NOTIFICATION_EXPIRED -> "原通知已失效，草稿已保留，请在消息卡重选会话"
        RemoteInputSendResult.NO_REMOTE_INPUT -> "当前通知不支持快捷回复，草稿已保留"
        RemoteInputSendResult.CONVERSATION_CHANGED -> "会话已变更，已拦截发送并保留草稿，请重新选择收件人"
        RemoteInputSendResult.REPLY_ACTION_CHANGED -> "回复动作已更新，已拦截发送并保留草稿，请重新确认收件人"
        RemoteInputSendResult.FAILED -> "快捷回复发送失败，草稿已保留"
    }
}
