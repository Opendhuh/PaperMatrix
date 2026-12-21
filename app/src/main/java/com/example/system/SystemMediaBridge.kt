package com.example.system

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.example.data.model.MusicTrackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import java.util.LinkedHashMap
import kotlin.math.cos
import kotlin.math.sin

/**
 * 系统媒体会话实时桥接器 + 自定义封面持久化存储 + 内置高反差演示音轨。
 *
 * 能力覆盖：
 * 1. 基于已声明的 [PaperNotificationListenerService]，通过 [MediaSessionManager.getActiveSessions]
 *    与 [MediaSessionManager.OnActiveSessionsChangedListener] + [MediaController.Callback]
 *    实时监听第三方音乐 App 与系统本地播放器的元数据、封面及播控状态。
 * 2. 按顺序解析专辑封面 Bitmap：`METADATA_KEY_ALBUM_ART` -> `METADATA_KEY_ART` ->
 *    `METADATA_KEY_DISPLAY_ICON`；若为空则依次尝试对应 URI 键并在 IO 协程异步解码缓存。
 * 3. 将 PREV / PLAY-PAUSE / NEXT / SEEK 绑定至 `MediaController.transportControls`；
 *    无活跃系统媒体会话时自动回退至内置演示曲目。
 * 4. 封装用户通过系统 Photo Picker 选图的持久化存储（`filesDir/custom_music_cover.jpg`）。
 */
class SystemMediaBridge(private val context: Context) {

    data class DemoTrack(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val artStyle: Int
    )

    private val demoTracks = listOf(
        DemoTrack(
            title = "Midnight Linotype",
            artist = "Studio Halftone",
            album = "PRESS EDITION VOL.01",
            durationMs = 234_000L,
            artStyle = 0
        ),
        DemoTrack(
            title = "Kraft Paper Rain",
            artist = "Mono Archive",
            album = "FIELD RECORDINGS // 04",
            durationMs = 198_000L,
            artStyle = 1
        ),
        DemoTrack(
            title = "Vermilion Dot Drift",
            artist = "Risograph Trio",
            album = "COATED 300GSM",
            durationMs = 262_000L,
            artStyle = 2
        )
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val demoArtworkCache = mutableMapOf<Int, Bitmap>()
    private val uriBitmapCache: MutableMap<String, Bitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
                return size > 8
            }
        }
    )
    private val pendingUriLoads = Collections.synchronizedSet(mutableSetOf<String>())
    private val failedUriTracker = FailedCoverUriTracker()

    private var activeController: MediaController? = null
    private var controllerCallback: MediaController.Callback? = null
    private var sessionsChangedListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var listenerRegistered = false

    private var observerScope: CoroutineScope? = null
    private var onLiveSessionChanged: (() -> Unit)? = null

    private val customCoverFile: File
        get() = File(context.filesDir, "custom_music_cover.jpg")

    /** 注册系统活跃媒体会话变化监听（需已授予通知使用权；可安全重复调用） */
    fun startObserving(scope: CoroutineScope, onChanged: () -> Unit) {
        observerScope = scope
        onLiveSessionChanged = onChanged

        if (!NotificationBridge.isNotificationAccessEnabled(context)) {
            detachActiveController()
            return
        }
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return
        val component = ComponentName(context, PaperNotificationListenerService::class.java)

        if (!listenerRegistered) {
            val listener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
                attachPreferredController(controllers.orEmpty())
                onLiveSessionChanged?.invoke()
            }
            val registered = runCatching {
                manager.addOnActiveSessionsChangedListener(listener, component, mainHandler)
                true
            }.getOrDefault(false)
            if (registered) {
                sessionsChangedListener = listener
                listenerRegistered = true
            }
        }

        val currentSessions = runCatching { manager.getActiveSessions(component) }.getOrNull().orEmpty()
        attachPreferredController(currentSessions)
    }

    /** 释放媒体会话监听器（ViewModel onCleared 时调用） */
    fun release() {
        detachActiveController()
        if (listenerRegistered) {
            val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            sessionsChangedListener?.let { listener ->
                runCatching { manager?.removeOnActiveSessionsChangedListener(listener) }
            }
            sessionsChangedListener = null
            listenerRegistered = false
        }
        onLiveSessionChanged = null
        observerScope = null
    }

    /** 创建内置演示音轨状态 */
    fun createDemoTrackState(index: Int, isPlaying: Boolean = true, positionMs: Long = 68_000L): MusicTrackState {
        val safeIdx = ((index % demoTracks.size) + demoTracks.size) % demoTracks.size
        val track = demoTracks[safeIdx]
        return MusicTrackState(
            title = track.title,
            artist = track.artist,
            album = track.album,
            isPlaying = isPlaying,
            positionMs = positionMs.coerceIn(0L, track.durationMs),
            durationMs = track.durationMs,
            isLiveSystemSession = false,
            sourceLabel = "DEMO // TAPE",
            coverBitmap = getOrBuildDemoArtwork(track.artStyle),
            artworkKey = "demo_${track.artStyle}",
            demoTrackIndex = safeIdx
        )
    }

    /**
     * 轮询/读取当前活跃系统 MediaSession；若无权限或当前无活跃媒体播放则返回 null（外部自动回退演示曲目）。
     */
    fun pollSystemMediaState(): MusicTrackState? {
        if (!NotificationBridge.isNotificationAccessEnabled(context)) {
            detachActiveController()
            return null
        }

        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return null
        val component = ComponentName(context, PaperNotificationListenerService::class.java)
        val sessions = runCatching { manager.getActiveSessions(component) }.getOrNull().orEmpty()
        attachPreferredController(sessions)

        val chosen = activeController ?: return null
        val metadata = chosen.metadata ?: return null
        val state = chosen.playbackState

        // 若播放器处于无状态或完全停止，回退演示曲目；正在播放/暂停/缓冲时保持真实会话接管
        val pbState = state?.state ?: PlaybackState.STATE_NONE
        if (pbState == PlaybackState.STATE_NONE || pbState == PlaybackState.STATE_STOPPED) {
            return null
        }

        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?.takeIf { it.isNotBlank() }
            ?: return null

        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?.takeIf { it.isNotBlank() }
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?.takeIf { it.isNotBlank() }
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                ?.takeIf { it.isNotBlank() }
            ?: "Unknown Artist"

        val pkgShort = chosen.packageName.substringAfterLast('.').uppercase().take(12)
        val album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM)
            ?.takeIf { it.isNotBlank() }
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION)
                ?.takeIf { it.isNotBlank() }
            ?: pkgShort

        val rawDuration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val duration = if (rawDuration > 0L) rawDuration else 180_000L

        val isPlaying = pbState == PlaybackState.STATE_PLAYING
        val basePos = (state?.position ?: 0L).coerceAtLeast(0L)
        val interpolatedPos = if (isPlaying && state != null && state.lastPositionUpdateTime > 0L) {
            val elapsed = (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0L)
            val speed = if (state.playbackSpeed > 0f) state.playbackSpeed else 1f
            (basePos + (elapsed * speed).toLong()).coerceIn(0L, duration)
        } else {
            basePos.coerceIn(0L, duration)
        }

        // 依次尝试直接 Bitmap：ALBUM_ART -> ART -> DISPLAY_ICON
        val directBitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        val artUriString = if (directBitmap == null) {
            metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)?.takeIf { it.isNotBlank() }
                ?: metadata.getString(MediaMetadata.METADATA_KEY_ART_URI)?.takeIf { it.isNotBlank() }
                ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)?.takeIf { it.isNotBlank() }
        } else null

        val resolvedArt: Bitmap
        val artKey: String
        when {
            directBitmap != null && !directBitmap.isRecycled -> {
                resolvedArt = directBitmap
                artKey = "live_bmp:${chosen.packageName}:$title:${directBitmap.width}x${directBitmap.height}:${directBitmap.generationId}"
            }
            artUriString != null -> {
                val cached = uriBitmapCache[artUriString]
                if (cached != null && !cached.isRecycled) {
                    resolvedArt = cached
                    artKey = "live_uri:$artUriString"
                } else {
                    if (!failedUriTracker.isInCooldown(artUriString)) {
                        scheduleAsyncUriBitmapLoad(artUriString)
                    }
                    val fallbackStyle = (title.hashCode() and 0x7fffffff) % demoTracks.size
                    resolvedArt = getOrBuildDemoArtwork(fallbackStyle)
                    artKey = "live_fallback:$fallbackStyle:$artUriString"
                }
            }
            else -> {
                val fallbackStyle = (title.hashCode() and 0x7fffffff) % demoTracks.size
                resolvedArt = getOrBuildDemoArtwork(fallbackStyle)
                artKey = "live_fallback:$fallbackStyle:$title"
            }
        }

        return MusicTrackState(
            title = title,
            artist = artist,
            album = album,
            isPlaying = isPlaying,
            positionMs = interpolatedPos,
            durationMs = duration,
            isLiveSystemSession = true,
            sourceLabel = "LIVE // $pkgShort",
            coverBitmap = resolvedArt,
            artworkKey = artKey,
            demoTrackIndex = 0
        )
    }

    /** 对活跃系统会话发送播放/暂停，返回 true 表示已由真实系统会话消费 */
    fun toggleSystemPlayPause(): Boolean {
        val controller = activeController ?: return false
        val state = controller.playbackState?.state ?: PlaybackState.STATE_NONE
        if (state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED) return false
        val isPlaying = state == PlaybackState.STATE_PLAYING
        return runCatching {
            if (isPlaying) controller.transportControls.pause()
            else controller.transportControls.play()
            true
        }.getOrDefault(false)
    }

    /** 切换系统下一曲 */
    fun skipSystemNext(): Boolean {
        val controller = activeController ?: return false
        val state = controller.playbackState?.state ?: PlaybackState.STATE_NONE
        if (state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED) return false
        return runCatching {
            controller.transportControls.skipToNext()
            true
        }.getOrDefault(false)
    }

    /** 切换系统上一曲 */
    fun skipSystemPrevious(): Boolean {
        val controller = activeController ?: return false
        val state = controller.playbackState?.state ?: PlaybackState.STATE_NONE
        if (state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED) return false
        return runCatching {
            controller.transportControls.skipToPrevious()
            true
        }.getOrDefault(false)
    }

    /** 跳转活跃系统播放器的播放进度 */
    fun seekSystemTo(positionMs: Long): Boolean {
        val controller = activeController ?: return false
        val state = controller.playbackState?.state ?: PlaybackState.STATE_NONE
        if (state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED) return false
        return runCatching {
            controller.transportControls.seekTo(positionMs.coerceAtLeast(0L))
            true
        }.getOrDefault(false)
    }

    // ==================== 用户自定义封面图持久化（filesDir） ====================

    /** 自定义封面保存结果（区分解码失败与落盘失败，确保仅在写盘确认成功后才更新界面） */
    sealed class CustomCoverSaveResult {
        data class Saved(val bitmap: Bitmap) : CustomCoverSaveResult()
        data object DecodeFailed : CustomCoverSaveResult()
        data object PersistFailed : CustomCoverSaveResult()
    }

    /** 从应用私有目录读取已持久化的用户自定义封面图（若文件损坏则安全回退 null） */
    suspend fun loadSavedCustomCover(): Bitmap? = withContext(Dispatchers.IO) {
        val file = customCoverFile
        if (!file.exists() || file.length() <= 0L) return@withContext null
        CoverImageLoader.decodeFromFile(file, maxDimension = CoverImageLoader.DEFAULT_CUSTOM_COVER_MAX_DIM)
    }

    /** 将系统 Photo Picker 返回的图片 URI 安全缩放解码并原子落盘至 `filesDir/custom_music_cover.jpg` */
    suspend fun saveCustomCoverFromUri(uri: Uri): CustomCoverSaveResult = withContext(Dispatchers.IO) {
        val decoded = CoverImageLoader.decodeFromContentUri(
            context = context,
            uri = uri,
            maxDimension = CoverImageLoader.DEFAULT_CUSTOM_COVER_MAX_DIM
        ) ?: return@withContext CustomCoverSaveResult.DecodeFailed

        val persisted = CoverFileStorage.persistAtomically(customCoverFile) { tmpFile ->
            FileOutputStream(tmpFile).use { fos ->
                val ok = decoded.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                fos.flush()
                runCatching { fos.fd.sync() }
                ok
            }
        }
        if (!persisted) {
            if (!decoded.isRecycled) decoded.recycle()
            return@withContext CustomCoverSaveResult.PersistFailed
        }
        CustomCoverSaveResult.Saved(decoded)
    }

    /** 清除应用私有目录中的自定义封面文件 */
    suspend fun clearSavedCustomCover() = withContext(Dispatchers.IO) {
        runCatching {
            if (customCoverFile.exists()) customCoverFile.delete()
        }
    }

    // ==================== 内部 MediaController 与异步 URI 封面加载 ====================

    private fun attachPreferredController(sessions: List<MediaController>) {
        val preferred = sessions.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING && it.metadata != null
        } ?: sessions.firstOrNull {
            val st = it.playbackState?.state
            (st == PlaybackState.STATE_PAUSED || st == PlaybackState.STATE_BUFFERING) && it.metadata != null
        } ?: sessions.firstOrNull { it.metadata != null }

        if (preferred?.sessionToken == activeController?.sessionToken) return

        detachActiveController()
        activeController = preferred
        if (preferred != null) {
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    onLiveSessionChanged?.invoke()
                }

                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    onLiveSessionChanged?.invoke()
                }

                override fun onSessionDestroyed() {
                    detachActiveController()
                    onLiveSessionChanged?.invoke()
                }
            }
            controllerCallback = cb
            runCatching { preferred.registerCallback(cb, mainHandler) }
        }
    }

    private fun detachActiveController() {
        val prev = activeController
        val cb = controllerCallback
        if (prev != null && cb != null) {
            runCatching { prev.unregisterCallback(cb) }
        }
        activeController = null
        controllerCallback = null
    }

    private fun scheduleAsyncUriBitmapLoad(uriString: String) {
        if (failedUriTracker.isInCooldown(uriString)) return
        if (!pendingUriLoads.add(uriString)) return
        val scope = observerScope ?: run {
            pendingUriLoads.remove(uriString)
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                val bmp = CoverImageLoader.loadBoundedBitmapFromString(
                    context = context,
                    uriString = uriString,
                    maxDimension = CoverImageLoader.DEFAULT_LIVE_COVER_MAX_DIM
                )
                if (bmp != null && !bmp.isRecycled) {
                    failedUriTracker.clearFailure(uriString)
                    uriBitmapCache[uriString] = bmp
                    onLiveSessionChanged?.invoke()
                } else {
                    failedUriTracker.recordFailure(uriString)
                }
            } catch (_: Throwable) {
                failedUriTracker.recordFailure(uriString)
            } finally {
                pendingUriLoads.remove(uriString)
            }
        }
    }

    // ==================== 240×240 高反差印刷感内置演示专辑封面 ====================

    /**
     * 生成 240×240 高反差具象构图演示封面（含高饱和视觉焦点），
     * 在 76×44 半调点阵与 58×24 ASCII 下均具极高辨识度与印刷层次。
     */
    private fun getOrBuildDemoArtwork(style: Int): Bitmap {
        demoArtworkCache[style]?.let { return it }
        val w = 240
        val h = 160
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        when (style) {
            0 -> {
                // 封面 1：黑胶唱片机俯拍构图（亮纸底 + 精密纹路唱片 + 朱红中心标贴 + 唱臂）
                paint.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    android.graphics.Color.rgb(242, 238, 232),
                    android.graphics.Color.rgb(208, 202, 194),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
                paint.shader = null

                val cx = w * 0.44f
                val cy = h * 0.52f
                // 唱片外圈深黑主体
                paint.color = android.graphics.Color.rgb(24, 24, 26)
                canvas.drawCircle(cx, cy, 68f, paint)
                // 唱片反光高光扇面（细密音槽层次）
                paint.style = Paint.Style.STROKE
                for (r in 26..64 step 4) {
                    val v = if ((r / 4) % 2 == 0) 68 else 36
                    paint.color = android.graphics.Color.rgb(v, v, v + 4)
                    paint.strokeWidth = 1.6f
                    canvas.drawCircle(cx, cy, r.toFloat(), paint)
                }
                // 中心高饱和朱红印刷标贴（将在半调模式下自动触发主题专色点缀）
                paint.style = Paint.Style.FILL
                paint.color = android.graphics.Color.rgb(228, 56, 36)
                canvas.drawCircle(cx, cy, 22f, paint)
                paint.color = android.graphics.Color.rgb(245, 242, 235)
                canvas.drawCircle(cx, cy, 5f, paint)

                // 右侧金属唱臂与底座
                paint.color = android.graphics.Color.rgb(34, 34, 38)
                canvas.drawCircle(w * 0.84f, h * 0.24f, 13f, paint)
                paint.strokeWidth = 5.5f
                paint.style = Paint.Style.STROKE
                canvas.drawLine(w * 0.84f, h * 0.24f, w * 0.72f, h * 0.68f, paint)
                canvas.drawLine(w * 0.72f, h * 0.68f, w * 0.60f, h * 0.77f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawRect(w * 0.56f, h * 0.73f, w * 0.64f, h * 0.82f, paint)
            }
            1 -> {
                // 封面 2：暮色群山与落日（强明暗剪影 + 琥珀红落日 + 水面倒影）
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h * 0.72f,
                    android.graphics.Color.rgb(246, 244, 238),
                    android.graphics.Color.rgb(186, 180, 172),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
                paint.shader = null

                // 高饱和落日圆轮
                paint.color = android.graphics.Color.rgb(236, 92, 32)
                canvas.drawCircle(w * 0.70f, h * 0.34f, 24f, paint)

                // 远山剪影
                val farMountain = Path().apply {
                    moveTo(0f, h * 0.62f)
                    for (x in 0..w step 4) {
                        val y = h * 0.58f - 22f * sin(x * 0.032 + 0.5).toFloat() - 9f * cos(x * 0.075).toFloat()
                        lineTo(x.toFloat(), y)
                    }
                    lineTo(w.toFloat(), h.toFloat())
                    lineTo(0f, h.toFloat())
                    close()
                }
                paint.color = android.graphics.Color.rgb(92, 90, 94)
                canvas.drawPath(farMountain, paint)

                // 近山深墨剪影
                val nearMountain = Path().apply {
                    moveTo(0f, h * 0.74f)
                    for (x in 0..w step 4) {
                        val y = h * 0.73f - 18f * cos(x * 0.042 + 1.1).toFloat()
                        lineTo(x.toFloat(), y)
                    }
                    lineTo(w.toFloat(), h.toFloat())
                    lineTo(0f, h.toFloat())
                    close()
                }
                paint.color = android.graphics.Color.rgb(22, 22, 26)
                canvas.drawPath(nearMountain, paint)

                // 斜向细雨反光条纹
                paint.color = android.graphics.Color.rgb(248, 248, 248)
                paint.strokeWidth = 2f
                for (i in 0..7) {
                    val sx = 18f + i * 30f
                    canvas.drawLine(sx, 14f, sx - 16f, 52f, paint)
                }
            }
            else -> {
                // 封面 3：包豪斯声波拱门海报（强几何明暗对比 + 渐变声波球体）
                canvas.drawRGB(242, 240, 234)
                // 左半拱门深墨建筑
                paint.color = android.graphics.Color.rgb(24, 24, 28)
                canvas.drawRect(18f, 52f, 108f, h.toFloat(), paint)
                canvas.drawCircle(63f, 52f, 45f, paint)
                // 拱门内部亮窗口
                paint.color = android.graphics.Color.rgb(236, 234, 228)
                canvas.drawRect(44f, 62f, 82f, h.toFloat(), paint)
                canvas.drawCircle(63f, 62f, 19f, paint)

                // 右侧高饱和径向渐变球体
                paint.shader = RadialGradient(
                    w * 0.70f, h * 0.44f, 42f,
                    android.graphics.Color.rgb(248, 122, 28),
                    android.graphics.Color.rgb(172, 34, 24),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(w * 0.72f, h * 0.48f, 38f, paint)
                paint.shader = null

                // 底部斜向印刷黑条纹
                paint.color = android.graphics.Color.rgb(32, 32, 36)
                for (i in 0..5) {
                    val y = 104f + i * 9f
                    canvas.drawRect(122f, y, w - 16f, y + 4.5f, paint)
                }
            }
        }

        demoArtworkCache[style] = bmp
        return bmp
    }
}
