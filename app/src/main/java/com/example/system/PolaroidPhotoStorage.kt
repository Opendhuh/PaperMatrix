package com.example.system

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 拍立得相框组件专属本地照片原子持久化存储：
 * 复用 [CoverImageLoader] 尺寸校验防像素炸弹解码与 [CoverFileStorage.persistAtomically] 原子写盘，
 * 确保每张拍立得相框独立保存自己的相册图片，写盘失败绝不损坏原图。
 */
object PolaroidPhotoStorage {

    private const val DIR_NAME = "polaroid_frames"
    private const val MAX_POLAROID_DIM = 720

    fun resolvePhotoFile(context: Context, fileName: String): File? {
        val safeName = fileName.trim()
        if (safeName.isEmpty() || safeName.contains('/') || safeName.contains("..")) return null
        return File(File(context.filesDir, DIR_NAME), safeName)
    }

    suspend fun saveFromUri(context: Context, widgetId: String, uri: Uri): Pair<String, Bitmap>? =
        withContext(Dispatchers.IO) {
            val decoded = CoverImageLoader.decodeFromContentUri(
                context = context,
                uri = uri,
                maxDimension = MAX_POLAROID_DIM
            ) ?: return@withContext null

            val safeId = widgetId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifBlank { "frame" }
            val fileName = "polaroid_${safeId}.jpg"
            val targetDir = File(context.filesDir, DIR_NAME)
            val targetFile = File(targetDir, fileName)

            val saved = CoverFileStorage.persistAtomically(targetFile) { tmp ->
                FileOutputStream(tmp).use { fos ->
                    val ok = decoded.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                    ok
                }
            }
            if (saved) {
                fileName to decoded
            } else {
                null
            }
        }

    suspend fun loadBitmap(context: Context, fileName: String): Bitmap? = withContext(Dispatchers.IO) {
        val file = resolvePhotoFile(context, fileName) ?: return@withContext null
        CoverImageLoader.decodeFromFile(file, maxDimension = MAX_POLAROID_DIM)
    }

    fun deletePhoto(context: Context, fileName: String) {
        val file = resolvePhotoFile(context, fileName) ?: return
        runCatching { if (file.exists()) file.delete() }
    }
}
