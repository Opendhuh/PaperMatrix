package com.example.data.model

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable

/** 四套内置印刷配色主题标识 */
enum class PrintThemeId {
    MATTE_WHITE,
    LAMINATED_BLACK,
    DUSTY_ROSE_ZINE,
    PRIMARY_SPOT_EDITION
}

/** 隐私遮蔽渲染样式 */
enum class PrivacyMaskStyle(val label: String, val code: String) {
    TRACING_PAPER_BLUR("硫酸纸高斯模糊", "VELLUM.BLUR"),
    DOT_MATRIX_MOSAIC("点阵马赛克", "DOT.MOSAIC"),
    ASCII_REDACTION("ASCII 机密涂黑", "ASCII.████")
}

/** 隐私无操作自动锁定超时选项 */
enum class AutoLockTimeout(val label: String, val seconds: Long) {
    OFF("关闭", 0L),
    SEC_15("15 秒", 15L),
    SEC_30("30 秒", 30L),
    SEC_60("60 秒", 60L),
    MIN_5("5 分钟", 300L)
}

/** 牛皮纸档案袋内应用展示模式 */
enum class AppIconStyle(val label: String, val code: String) {
    MONOCHROME_DOT_MATRIX("单色点阵图标", "DOT.16x16"),
    PURE_ASCII_LABEL("纯 ASCII 等宽标签", "ASCII.TAG")
}

/** 音乐卡专辑封面渲染风格 */
enum class MusicCoverRenderMode(val label: String, val code: String) {
    ASCII_ART("ASCII 字符画", "ASCII"),
    HALFTONE_DOTS("半调点阵", "HALFTONE")
}

/** 音乐卡封面来源模式：自动同步当前播放专辑封面或使用用户自定义相册图片 */
enum class MusicCoverSourceMode(val label: String, val code: String) {
    AUTO("自动同步封面", "AUTO"),
    CUSTOM("自定义画面", "CUSTOM")
}

/** 首屏铜版纸三卡唯一标识 */
enum class HomeCardId(val defaultIndex: Int) {
    CLOCK_MAP_WEATHER(0),
    MESSAGES_RECEIPT(1),
    MUSIC_PLAYER(2)
}

/** 聊天消息来源通道 */
enum class MessageChannel(val displayName: String, val packageName: String, val tag: String) {
    WECHAT("微信", "com.tencent.mm", "WX"),
    QQ("QQ", "com.tencent.mobileqq", "QQ");

    companion object {
        fun fromPackage(pkg: String): MessageChannel? = entries.firstOrNull { it.packageName == pkg }
    }
}

/** 气象图标条件类型（映射 WMO 天气状态码） */
enum class WeatherCondition(val label: String, val code: String) {
    CLEAR("晴朗", "CLR"),
    PARTLY_CLOUDY("多云", "CLD"),
    OVERCAST("阴天", "OVC"),
    RAIN("降雨", "RAN"),
    SNOW("降雪", "SNW"),
    FOG("薄雾", "FOG")
}

/** 城市与实时气象模型 */
@Immutable
data class WeatherCity(
    val id: String,
    val nameCn: String,
    val nameEn: String,
    val timeZoneId: String,
    val latitude: Double,
    val longitude: Double,
    val temperatureC: Int,
    val lowC: Int,
    val highC: Int,
    val humidityPercent: Int,
    val windKmh: Int,
    val condition: WeatherCondition,
    val forecastSummary: String,
    val hourlyPreview: List<Pair<String, Int>>,
    val isLiveData: Boolean = false,
    val isAutoLocated: Boolean = false,
    val updatedAtMillis: Long = 0L
)

/** 本机可启动应用元数据 */
@Immutable
data class InstalledAppInfo(
    val packageName: String,
    val activityName: String,
    val label: String,
    /** 用于右侧 A-Z 索引条的大写首字母（# 代表非字母/数字） */
    val indexLetter: Char,
    /** 便于检索的 ASCII 缩写代号 */
    val asciiCode: String,
    val unreadCount: Int = 0
)

/** 回执卡片展示的单条真实聊天消息 */
@Immutable
data class MessageReceiptItem(
    val id: Long,
    val notificationKey: String,
    val channel: MessageChannel,
    val sender: String,
    val content: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean,
    val isUnread: Boolean,
    val hasLiveRemoteInput: Boolean,
    val conversationKey: String = "",
    val replyActionToken: String? = null
)

/** 牛皮纸档案袋 UI 聚合模型 */
@Immutable
data class KraftFolderUiModel(
    val id: Int,
    val serialCode: String,
    val title: String,
    val apps: List<InstalledAppInfo>
) {
    val totalUnread: Int get() = apps.sumOf { it.unreadCount }
}

/** 底部 4 入口 Dock 槽位动作类型 */
enum class DockActionType {
    DIAL,
    CAMERA,
    BROWSER,
    SETTINGS,
    CUSTOM_APP
}

/** 底部 Dock 单个槽位配置 */
@Immutable
data class DockSlotConfig(
    val slotIndex: Int,
    val actionType: DockActionType,
    val customPackageName: String? = null,
    val label: String
)

/** 音乐播放卡状态模型 */
@Immutable
data class MusicTrackState(
    val title: String,
    val artist: String,
    val album: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val isLiveSystemSession: Boolean,
    val sourceLabel: String,
    /** 用于实时 ASCII / 半调点阵渲染的封面采样位图 */
    val coverBitmap: Bitmap? = null,
    /** 封面内容唯一指纹键（避免进度条每秒跳动时重复触发高清矩阵重采样） */
    val artworkKey: String = "demo_0",
    val demoTrackIndex: Int = 0
) {
    val progressFraction: Float
        get() = if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

/** 纸面传感器倾角归一化状态（用于铜版纸扫光高光） */
@Immutable
data class PaperTiltState(
    val tiltX: Float = 0f,
    val tiltY: Float = 0f
)

/** 持久化桌面用户偏好设置 */
@Immutable
data class LauncherPreferences(
    val themeId: PrintThemeId = PrintThemeId.MATTE_WHITE,
    val privacyMaskStyle: PrivacyMaskStyle = PrivacyMaskStyle.TRACING_PAPER_BLUR,
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.SEC_30,
    val screenOffAutoLock: Boolean = true,
    val appIconStyle: AppIconStyle = AppIconStyle.MONOCHROME_DOT_MATRIX,
    val musicCoverRenderMode: MusicCoverRenderMode = MusicCoverRenderMode.HALFTONE_DOTS,
    val musicCoverSourceMode: MusicCoverSourceMode = MusicCoverSourceMode.AUTO,
    /** 默认手选城市（beijing），仅在用户主动选择"auto"后启用自动定位 */
    val selectedCityId: String = "beijing",
    /** 长度固定为 4：空串表示系统默认槽位，非空表示自定义应用包名 */
    val dockCustomPackages: List<String> = listOf("", "", "", "")
)
