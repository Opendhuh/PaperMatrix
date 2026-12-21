package com.example.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 音乐封面安全加载与容错引擎：
 * - 严格校验 URI 协议白名单（网络仅允许 http/https，本地仅允许 content/file/android.resource）；
 * - 限制下载体积上限（默认 2 MB，同时检查 Content-Length 与流式硬计数拦截）；
 * - 限制连接/读取超时（4 秒）与最大重定向次数（3 次）；
 * - 解码前校验原图尺寸上限（防像素炸弹），按 `inSampleSize` + 必要二次等比缩放将最终位图限制在 `maxDimension` 内；
 * - 全面捕获地址失效、权限不足（SecurityException）、网络中断/超时、文件损坏与 OOM，失败时返回 null 并记录冷却期，
 *   确保上层平滑回退默认封面且桌面操作不卡顿不崩溃。
 */
object CoverImageLoader {

    const val MAX_DOWNLOAD_BYTES: Int = 2 * 1024 * 1024 // 2 MB
    const val MAX_LOCAL_FILE_BYTES: Long = 10L * 1024L * 1024L // 10 MB
    const val MAX_SOURCE_DIMENSION: Int = 8192
    const val DEFAULT_LIVE_COVER_MAX_DIM: Int = 384
    const val DEFAULT_CUSTOM_COVER_MAX_DIM: Int = 640
    const val CONNECT_TIMEOUT_MS: Int = 4_000
    const val READ_TIMEOUT_MS: Int = 4_000
    const val MAX_REDIRECTS: Int = 3
    const val FAILURE_COOLDOWN_MS: Long = 60_000L

    private val allowedNetworkSchemes = setOf("http", "https")
    private val allowedLocalSchemes = setOf("content", "file", "android.resource")

    fun isSupportedNetworkUrl(uriString: String): Boolean {
        val scheme = extractScheme(uriString) ?: return false
        return scheme in allowedNetworkSchemes
    }

    fun isSupportedLocalUri(uriString: String): Boolean {
        val scheme = extractScheme(uriString) ?: return false
        return scheme in allowedLocalSchemes
    }

    fun extractScheme(uriString: String): String? {
        val trimmed = uriString.trim()
        val idx = trimmed.indexOf(':')
        if (idx <= 0) return null
        return trimmed.substring(0, idx).lowercase(Locale.US)
    }

    /**
     * 有界字节流读取：一旦累计读取字节超过 [maxBytes] 立即终止并返回 null，杜绝内存溢出。
     */
    fun readBoundedBytes(input: InputStream, maxBytes: Int = MAX_DOWNLOAD_BYTES): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                return null
            }
            out.write(buffer, 0, read)
        }
        return if (total == 0) null else out.toByteArray()
    }

    /** 计算 2 的幂次采样率，确保解码后尽可能逼近且不远超 [maxDim] */
    fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        if (width <= 0 || height <= 0 || maxDim <= 0) return 1
        var sample = 1
        var longest = max(width, height)
        while (longest / 2 >= maxDim) {
            sample *= 2
            longest /= 2
        }
        return sample.coerceAtLeast(1)
    }

    /** 校验原图尺寸是否在安全范围内（拒绝非法零尺寸或超大像素炸弹） */
    fun areImageBoundsValid(width: Int, height: Int): Boolean {
        return width in 1..MAX_SOURCE_DIMENSION && height in 1..MAX_SOURCE_DIMENSION
    }

    /** 从任意封面 URI 安全加载并缩放解码位图，任何异常均安全吞吐返回 null */
    fun loadBoundedBitmapFromString(
        context: Context,
        uriString: String,
        maxDimension: Int = DEFAULT_LIVE_COVER_MAX_DIM
    ): Bitmap? {
        val trimmed = uriString.trim()
        if (trimmed.isEmpty()) return null
        return try {
            when {
                isSupportedNetworkUrl(trimmed) -> decodeFromHttp(trimmed, maxDimension)
                isSupportedLocalUri(trimmed) -> decodeFromContentUri(context, Uri.parse(trimmed), maxDimension)
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** 安全从 content/file URI 读取并解码（处理 SecurityException、权限不足、文件损坏与超大尺寸） */
    fun decodeFromContentUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = DEFAULT_CUSTOM_COVER_MAX_DIM
    ): Bitmap? {
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme !in allowedLocalSchemes) return null

        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val openedBounds = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
                true
            } ?: false
            if (!openedBounds || !areImageBoundsValid(boundsOpts.outWidth, boundsOpts.outHeight)) {
                return null
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDimension)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            clampBitmapDimension(decoded, maxDimension)
        } catch (_: Throwable) {
            null
        }
    }

    /** 安全从本地私有文件读取并解码（校验体积上限、防损坏文件崩溃） */
    fun decodeFromFile(
        file: File,
        maxDimension: Int = DEFAULT_CUSTOM_COVER_MAX_DIM
    ): Bitmap? {
        return try {
            if (!file.exists() || !file.isFile) return null
            val len = file.length()
            if (len <= 0L || len > MAX_LOCAL_FILE_BYTES) return null

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
            if (!areImageBoundsValid(boundsOpts.outWidth, boundsOpts.outHeight)) return null

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDimension)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
            clampBitmapDimension(decoded, maxDimension)
        } catch (_: Throwable) {
            null
        }
    }

    /** 安全解码字节数组（校验尺寸与损坏数据） */
    fun decodeBoundedBytes(
        bytes: ByteArray,
        maxDimension: Int = DEFAULT_LIVE_COVER_MAX_DIM
    ): Bitmap? {
        if (bytes.isEmpty() || bytes.size > MAX_DOWNLOAD_BYTES) return null
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
            if (!areImageBoundsValid(boundsOpts.outWidth, boundsOpts.outHeight)) return null

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDimension)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
            clampBitmapDimension(decoded, maxDimension)
        } catch (_: Throwable) {
            null
        }
    }

    /** 带超时、重定向次数限制与 2MB 体积上限的安全 HTTP(S) 下载 */
    fun downloadBoundedHttpBytes(
        urlString: String,
        maxBytes: Int = MAX_DOWNLOAD_BYTES,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): ByteArray? {
        var currentUrl = urlString
        var redirects = 0

        while (redirects <= MAX_REDIRECTS) {
            if (!isSupportedNetworkUrl(currentUrl)) return null
            val conn = try {
                (URL(currentUrl).openConnection() as? HttpURLConnection) ?: return null
            } catch (_: Throwable) {
                return null
            }

            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Accept", "image/*")
                conn.setRequestProperty("User-Agent", "PaperMatrixLauncher/1.0")

                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")?.trim() ?: return null
                    val nextUrl = try {
                        URL(URL(currentUrl), location).toString()
                    } catch (_: Throwable) {
                        return null
                    }
                    currentUrl = nextUrl
                    redirects++
                    continue
                }

                if (code !in 200..299) return null

                val declaredLength = conn.contentLengthLong
                if (declaredLength > maxBytes.toLong()) return null

                return conn.inputStream.use { stream ->
                    readBoundedBytes(stream, maxBytes)
                }
            } catch (_: Throwable) {
                return null
            } finally {
                runCatching { conn.disconnect() }
            }
        }
        return null
    }

    private fun decodeFromHttp(urlString: String, maxDimension: Int): Bitmap? {
        val bytes = downloadBoundedHttpBytes(urlString) ?: return null
        return decodeBoundedBytes(bytes, maxDimension)
    }

    private fun clampBitmapDimension(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDimension || longest <= 0) return bitmap
        val scale = maxDimension.toFloat() / longest.toFloat()
        val targetW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return try {
            val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            if (scaled !== bitmap) bitmap.recycle()
            scaled
        } catch (_: Throwable) {
            bitmap
        }
    }
}

/**
 * 失败封面 URI 冷却跟踪器（线程安全，防止失效封面或断网时每秒轮询重复发起无效请求）。
 */
class FailedCoverUriTracker(
    private val cooldownMs: Long = CoverImageLoader.FAILURE_COOLDOWN_MS,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val failedAt = ConcurrentHashMap<String, Long>()

    fun recordFailure(uri: String) {
        failedAt[uri] = clock()
    }

    fun clearFailure(uri: String) {
        failedAt.remove(uri)
    }

    fun isInCooldown(uri: String): Boolean {
        val ts = failedAt[uri] ?: return false
        val elapsed = clock() - ts
        if (elapsed >= cooldownMs) {
            failedAt.remove(uri)
            return false
        }
        return true
    }
}

/**
 * 自定义封面安全原子落盘工具（纯 JVM 可测）：
 * - 先写入临时文件并强制刷盘校验非空；
 * - 替换目标文件前保留旧文件备份，任何写盘或重命名失败均自动回滚恢复原封面并清理临时文件；
 * - 仅当确认目标文件存在且非空后才返回 true。
 */
object CoverFileStorage {

    fun persistAtomically(
        targetFile: File,
        writeToFile: (File) -> Boolean
    ): Boolean {
        val parent = targetFile.parentFile ?: return false
        if (!parent.exists() && !parent.mkdirs()) return false

        val tmpFile = File(parent, "${targetFile.name}.tmp")
        val backupFile = File(parent, "${targetFile.name}.bak")

        return try {
            if (tmpFile.exists()) tmpFile.delete()
            val wrote = runCatching { writeToFile(tmpFile) }.getOrDefault(false)
            if (!wrote || !tmpFile.exists() || tmpFile.length() <= 0L) {
                runCatching { tmpFile.delete() }
                return false
            }

            val hadOriginal = targetFile.exists()
            if (hadOriginal) {
                if (backupFile.exists()) backupFile.delete()
                if (!targetFile.renameTo(backupFile)) {
                    runCatching { tmpFile.delete() }
                    return false
                }
            }

            val replaced = tmpFile.renameTo(targetFile) && targetFile.exists() && targetFile.length() > 0L
            if (!replaced) {
                runCatching { tmpFile.delete() }
                if (hadOriginal && backupFile.exists()) {
                    runCatching { backupFile.renameTo(targetFile) }
                }
                return false
            }

            if (backupFile.exists()) {
                runCatching { backupFile.delete() }
            }
            true
        } catch (_: Throwable) {
            runCatching { tmpFile.delete() }
            if (!targetFile.exists() && backupFile.exists()) {
                runCatching { backupFile.renameTo(targetFile) }
            }
            false
        }
    }
}
