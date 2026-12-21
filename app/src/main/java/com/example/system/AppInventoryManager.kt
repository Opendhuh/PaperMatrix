package com.example.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import com.example.data.model.DockActionType
import com.example.data.model.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 本机已安装应用读取、拼音/首字母索引计算、安全启动以及
 * 「第三方图标实时单色点阵化」采样缓存管理器。
 */
class AppInventoryManager(private val context: Context) {

    companion object {
        const val DOT_GRID_SIZE = 14
    }

    /** 缓存每个应用图标的 14x14 单色墨点密度矩阵（范围 0f..1f） */
    private val dotMatrixCache = ConcurrentHashMap<String, FloatArray>()

    /**
     * 读取系统所有可启动的桌面应用，并按 A–Z 分组排序。
     */
    suspend fun loadInstalledApps(unreadCounts: Map<String, Int>): List<InstalledAppInfo> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    mainIntent,
                    PackageManager.ResolveInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }

            val seenPackages = HashSet<String>()
            val results = mutableListOf<InstalledAppInfo>()
            for (info in resolveInfos) {
                val pkg = info.activityInfo?.packageName ?: continue
                // 避免在应用目录中重复展示本桌面自身
                if (pkg == context.packageName) continue
                if (!seenPackages.add(pkg)) continue

                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                val indexLetter = computeIndexLetter(label)
                val asciiCode = buildAsciiTag(label, pkg)
                results += InstalledAppInfo(
                    packageName = pkg,
                    activityName = info.activityInfo.name,
                    label = label,
                    indexLetter = indexLetter,
                    asciiCode = asciiCode,
                    unreadCount = unreadCounts[pkg] ?: 0
                )
            }

            val collator = Collator.getInstance(Locale.CHINA)
            results.sortedWith(
                compareBy<InstalledAppInfo> { if (it.indexLetter == '#') 1 else 0 }
                    .thenBy { it.indexLetter }
                    .thenComparator { a, b -> collator.compare(a.label, b.label) }
            )
        }

    /**
     * 后台将指定包名的第三方应用图标采样为 [DOT_GRID_SIZE]×[DOT_GRID_SIZE] 单色点阵密度矩阵。
     * 通过高对比自适应阈值拉伸，确保在亮色铜版纸与深色炭褐牛皮纸上均具备清晰的印刷轮廓。
     */
    suspend fun getOrComputeDotMatrix(packageName: String): FloatArray = withContext(Dispatchers.Default) {
        dotMatrixCache[packageName]?.let { return@withContext it }

        val grid = FloatArray(DOT_GRID_SIZE * DOT_GRID_SIZE)
        val drawable = runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
        if (drawable == null) {
            // 兜底生成基于包名哈希的几何点阵徽章
            val seed = packageName.hashCode()
            for (y in 0 until DOT_GRID_SIZE) {
                for (x in 0 until DOT_GRID_SIZE) {
                    val mirrorX = minOf(x, DOT_GRID_SIZE - 1 - x)
                    val bit = ((seed ushr ((y * 5 + mirrorX) and 31)) and 1) == 1
                    val border = x == 0 || y == 0 || x == DOT_GRID_SIZE - 1 || y == DOT_GRID_SIZE - 1
                    grid[y * DOT_GRID_SIZE + x] = when {
                        border -> 0.55f
                        bit -> 0.92f
                        else -> 0.08f
                    }
                }
            }
            dotMatrixCache[packageName] = grid
            return@withContext grid
        }

        val samplePx = DOT_GRID_SIZE * 2
        val bitmap = Bitmap.createBitmap(samplePx, samplePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, samplePx, samplePx)
        drawable.draw(canvas)

        var minLum = 1f
        var maxLum = 0f
        val raw = FloatArray(DOT_GRID_SIZE * DOT_GRID_SIZE)

        for (gy in 0 until DOT_GRID_SIZE) {
            for (gx in 0 until DOT_GRID_SIZE) {
                var sumWeight = 0f
                var count = 0
                for (dy in 0 until 2) {
                    for (dx in 0 until 2) {
                        val pixel = bitmap.getPixel(gx * 2 + dx, gy * 2 + dy)
                        val alpha = AndroidColor.alpha(pixel) / 255f
                        if (alpha > 0.15f) {
                            val r = AndroidColor.red(pixel) / 255f
                            val g = AndroidColor.green(pixel) / 255f
                            val b = AndroidColor.blue(pixel) / 255f
                            val lum = 0.299f * r + 0.587f * g + 0.114f * b
                            // 深色或高饱和轮廓在纸面上表现为更高的油墨密度
                            val sat = maxOf(r, g, b) - minOf(r, g, b)
                            val inkDensity = ((1f - lum) * 0.72f + sat * 0.45f) * alpha
                            sumWeight += inkDensity.coerceIn(0f, 1f)
                        }
                        count++
                    }
                }
                val v = if (count > 0) sumWeight / count else 0f
                raw[gy * DOT_GRID_SIZE + gx] = v
                if (v > 0.04f) {
                    if (v < minLum) minLum = v
                    if (v > maxLum) maxLum = v
                }
            }
        }
        bitmap.recycle()

        val span = (maxLum - minLum).coerceAtLeast(0.15f)
        for (i in raw.indices) {
            val normalized = if (raw[i] <= 0.04f) 0f else ((raw[i] - minLum) / span).coerceIn(0.15f, 1f)
            grid[i] = normalized
        }

        dotMatrixCache[packageName] = grid
        grid
    }

    /** 安全启动指定应用 */
    fun launchApp(packageName: String, activityName: String? = null) {
        val launched = runCatching {
            val intent = if (!activityName.isNullOrBlank()) {
                Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    component = ComponentName(packageName, activityName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                }
            } else {
                context.packageManager.getLaunchIntentForPackage(packageName)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            if (intent != null) {
                context.startActivity(intent)
                true
            } else {
                false
            }
        }.getOrDefault(false)

        if (!launched) {
            Toast.makeText(context, "无法启动应用：$packageName", Toast.LENGTH_SHORT).show()
        }
    }

    /** 启动系统内置默认 Dock 功能（电话 / 相机 / 浏览器 / 手机系统设置） */
    fun launchDockDefault(actionType: DockActionType) {
        val intent = when (actionType) {
            DockActionType.DIAL -> Intent(Intent.ACTION_DIAL)
            DockActionType.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            DockActionType.BROWSER -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
            DockActionType.SETTINGS -> Intent(Settings.ACTION_SETTINGS)
            else -> return
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!ok) {
            val fallbackLabel = when (actionType) {
                DockActionType.DIAL -> "拨号器"
                DockActionType.CAMERA -> "相机"
                DockActionType.BROWSER -> "浏览器"
                DockActionType.SETTINGS -> "系统设置"
                else -> "目标应用"
            }
            Toast.makeText(context, "当前设备未找到默认$fallbackLabel，长按 Dock 可自定义替换", Toast.LENGTH_SHORT).show()
        }
    }

    /** 打开系统「应用详情」页 */
    fun openAppInfo(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    /**
     * 基于首字符与 GB2312 汉字拼音分区计算 A–Z 索引字母。
     */
    private fun computeIndexLetter(label: String): Char {
        val first = label.trim().firstOrNull() ?: return '#'
        if (first in 'A'..'Z') return first
        if (first in 'a'..'z') return first.uppercaseChar()

        // 利用中文 Collator 二分定位首字母区间（涵盖绝大多数简体中文应用名）
        val collator = Collator.getInstance(Locale.CHINA)
        val firstStr = first.toString()
        if (collator.compare(firstStr, "啊") >= 0) {
            for (i in PINYIN_BOUNDARIES.lastIndex downTo 0) {
                if (collator.compare(firstStr, PINYIN_BOUNDARIES[i].second) >= 0) {
                    return PINYIN_BOUNDARIES[i].first
                }
            }
        }
        return '#'
    }

    /** 为纯 ASCII 等宽标签模式生成精炼代号 */
    private fun buildAsciiTag(label: String, packageName: String): String {
        val latin = label.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' }
        if (latin.length >= 2) {
            return latin.take(4).uppercase(Locale.US)
        }
        val lastSeg = packageName.substringAfterLast('.').filter { it.isLetterOrDigit() }
        return lastSeg.take(4).uppercase(Locale.US).ifBlank { "APP" }
    }
}

private val PINYIN_BOUNDARIES = listOf(
    'A' to "啊", 'B' to "芭", 'C' to "擦", 'D' to "搭", 'E' to "蛾",
    'F' to "发", 'G' to "噶", 'H' to "哈", 'J' to "击", 'K' to "喀",
    'L' to "垃", 'M' to "妈", 'N' to "拿", 'O' to "哦", 'P' to "啪",
    'Q' to "期", 'R' to "然", 'S' to "撒", 'T' to "塌", 'W' to "挖",
    'X' to "昔", 'Y' to "压", 'Z' to "匝"
)
