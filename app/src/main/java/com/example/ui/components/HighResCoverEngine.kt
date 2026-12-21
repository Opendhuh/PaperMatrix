package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MusicCoverRenderMode
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.LinkedHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 超高精度音乐封面离线采样矩阵：
 * - 半调点阵模式：116 列 × 66 行（超过 112×64），含中间调过渡、S 曲线对比度拉伸、轻微边缘锐化及主题专色焦点。
 * - 高密 ASCII 模式：112 列 × 48 行（超过 108×46），采用 67 级经典亮度阶梯字符预生成每行文本，
 *   配合 Compose Canvas `nativeCanvas.drawText` 实现零卡顿全幅等宽字符画渲染。
 */
data class HighResCoverMatrices(
    val halftoneCols: Int,
    val halftoneRows: Int,
    /** 经对比度增强与轻度边缘锐化后的亮度网格（0f = 极暗, 1f = 极亮） */
    val halftoneLuma: FloatArray,
    /** 高饱和/高亮代表性区域标记（映射为当前主题印刷专色点缀） */
    val halftoneSpotMask: BooleanArray,
    val asciiCols: Int,
    val asciiRows: Int,
    /** 浅色铜版纸极性预计算 ASCII 行数组（暗部墨密、亮部留白） */
    val asciiLinesLightPaper: Array<String>,
    /** 深色覆膜黑卡极性预计算 ASCII 行数组（亮部墨密、暗部留空） */
    val asciiLinesDarkPaper: Array<String>
)

object HighResCoverSampler {
    const val HALFTONE_COLS = 116
    const val HALFTONE_ROWS = 66
    const val ASCII_COLS = 112
    const val ASCII_ROWS = 48

    /** 67 级高精亮度阶梯字符（由空白/极淡逐步过渡至最浓密黑墨） */
    private const val ASCII_RAMP =
        " .'`^\",:;Il!i><~+_-?][}{1)(|/tfjrxnuvczXYUJCLQ0OZmwqpdbkhao*#MW&8%B@$"

    /** 内存 LRU 矩阵缓存：滑动切卡或重绘时直接命中零重算 */
    private val matrixCache: MutableMap<String, HighResCoverMatrices> = Collections.synchronizedMap(
        object : LinkedHashMap<String, HighResCoverMatrices>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, HighResCoverMatrices>?): Boolean {
                return size > 8
            }
        }
    )

    /**
     * 在 [Dispatchers.Default] 后台协程采样并缓存高清半调矩阵与 ASCII 行矩阵。
     */
    suspend fun getOrBuildMatrices(artworkKey: String, bitmap: Bitmap?): HighResCoverMatrices {
        matrixCache[artworkKey]?.let { return it }
        val built = withContext(Dispatchers.Default) {
            buildMatricesInternal(bitmap)
        }
        if (bitmap != null && !bitmap.isRecycled) {
            matrixCache[artworkKey] = built
        }
        return built
    }

    private fun buildMatricesInternal(bitmap: Bitmap?): HighResCoverMatrices {
        if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0 || bitmap.isRecycled) {
            return createFallbackMatrices()
        }

        val bw = bitmap.width
        val bh = bitmap.height
        val pixels = IntArray(bw * bh)
        runCatching {
            bitmap.getPixels(pixels, 0, bw, 0, 0, bw, bh)
        }.onFailure {
            return createFallbackMatrices()
        }

        // 1. 采样 116×66 半调点阵（CenterCrop + 2×2 子像素区域抗锯齿均值）
        val htCount = HALFTONE_COLS * HALFTONE_ROWS
        val rawHtLuma = FloatArray(htCount)
        val rawHtSat = FloatArray(htCount)
        sampleCenterCropGrid(
            pixels = pixels,
            bw = bw,
            bh = bh,
            cols = HALFTONE_COLS,
            rows = HALFTONE_ROWS,
            outLuma = rawHtLuma,
            outSat = rawHtSat,
            cellAspectOverride = 1.0f
        )
        val enhancedHtLuma = enhanceContrastAndSharpen(
            raw = rawHtLuma,
            cols = HALFTONE_COLS,
            rows = HALFTONE_ROWS,
            sharpenAmount = 0.22f
        )

        // 提取最具代表性的 ~7% 高饱和/高亮视觉焦点区域点缀主题专色
        val scores = FloatArray(htCount)
        var maxSat = 0f
        for (i in 0 until htCount) {
            val s = rawHtSat[i]
            if (s > maxSat) maxSat = s
            val l = enhancedHtLuma[i]
            val midBrightWeight = (1f - abs(l - 0.60f) * 1.15f).coerceIn(0.15f, 1f)
            scores[i] = if (s > 0.16f) {
                s * 0.80f + midBrightWeight * 0.20f
            } else {
                l * 0.26f
            }
        }
        val sortedScores = scores.copyOf().apply { sort() }
        val percentileIdx = ((htCount - 1) * 0.93f).toInt().coerceIn(0, htCount - 1)
        val minScoreGate = if (maxSat > 0.22f) 0.42f else 0.24f
        val threshold = max(sortedScores[percentileIdx], minScoreGate)
        val spotMask = BooleanArray(htCount) { i ->
            scores[i] >= threshold && enhancedHtLuma[i] in 0.14f..0.95f
        }

        // 2. 采样 112×48 超高密 ASCII 字符矩阵（按实际等宽格宽高比做 CenterCrop 防止人像/物体拉伸）
        val asciiCount = ASCII_COLS * ASCII_ROWS
        val rawAsciiLuma = FloatArray(asciiCount)
        sampleCenterCropGrid(
            pixels = pixels,
            bw = bw,
            bh = bh,
            cols = ASCII_COLS,
            rows = ASCII_ROWS,
            outLuma = rawAsciiLuma,
            outSat = null,
            cellAspectOverride = 0.72f
        )
        val enhancedAsciiLuma = enhanceContrastAndSharpen(
            raw = rawAsciiLuma,
            cols = ASCII_COLS,
            rows = ASCII_ROWS,
            sharpenAmount = 0.28f
        )

        val lightLines = buildAsciiLines(enhancedAsciiLuma, ASCII_COLS, ASCII_ROWS, invertForLightPaper = true)
        val darkLines = buildAsciiLines(enhancedAsciiLuma, ASCII_COLS, ASCII_ROWS, invertForLightPaper = false)

        return HighResCoverMatrices(
            halftoneCols = HALFTONE_COLS,
            halftoneRows = HALFTONE_ROWS,
            halftoneLuma = enhancedHtLuma,
            halftoneSpotMask = spotMask,
            asciiCols = ASCII_COLS,
            asciiRows = ASCII_ROWS,
            asciiLinesLightPaper = lightLines,
            asciiLinesDarkPaper = darkLines
        )
    }

    private fun sampleCenterCropGrid(
        pixels: IntArray,
        bw: Int,
        bh: Int,
        cols: Int,
        rows: Int,
        outLuma: FloatArray,
        outSat: FloatArray?,
        cellAspectOverride: Float
    ) {
        val targetAspect = (cols * cellAspectOverride) / rows.toFloat()
        val srcAspect = bw.toFloat() / bh.toFloat()

        val cropW: Float
        val cropH: Float
        if (srcAspect > targetAspect) {
            cropH = bh.toFloat()
            cropW = cropH * targetAspect
        } else {
            cropW = bw.toFloat()
            cropH = cropW / targetAspect
        }
        val cropLeft = (bw - cropW) * 0.5f
        val cropTop = (bh - cropH) * 0.5f
        val stepX = cropW / cols
        val stepY = cropH / rows

        for (r in 0 until rows) {
            val baseY = cropTop + r * stepY
            val y0 = (baseY + stepY * 0.26f).toInt().coerceIn(0, bh - 1)
            val y1 = (baseY + stepY * 0.74f).toInt().coerceIn(0, bh - 1)
            val rowIdx = r * cols
            for (c in 0 until cols) {
                val baseX = cropLeft + c * stepX
                val x0 = (baseX + stepX * 0.26f).toInt().coerceIn(0, bw - 1)
                val x1 = (baseX + stepX * 0.74f).toInt().coerceIn(0, bw - 1)

                val p00 = pixels[y0 * bw + x0]
                val p10 = pixels[y0 * bw + x1]
                val p01 = pixels[y1 * bw + x0]
                val p11 = pixels[y1 * bw + x1]

                val rAvg = (
                    ((p00 ushr 16) and 0xFF) + ((p10 ushr 16) and 0xFF) +
                        ((p01 ushr 16) and 0xFF) + ((p11 ushr 16) and 0xFF)
                    ) / (4f * 255f)
                val gAvg = (
                    ((p00 ushr 8) and 0xFF) + ((p10 ushr 8) and 0xFF) +
                        ((p01 ushr 8) and 0xFF) + ((p11 ushr 8) and 0xFF)
                    ) / (4f * 255f)
                val bAvg = (
                    (p00 and 0xFF) + (p10 and 0xFF) +
                        (p01 and 0xFF) + (p11 and 0xFF)
                    ) / (4f * 255f)

                val lum = (0.299f * rAvg + 0.587f * gAvg + 0.114f * bAvg).coerceIn(0f, 1f)
                outLuma[rowIdx + c] = lum

                if (outSat != null) {
                    val maxC = max(rAvg, max(gAvg, bAvg))
                    val minC = min(rAvg, min(gAvg, bAvg))
                    outSat[rowIdx + c] = if (maxC > 0.02f) ((maxC - minC) / maxC).coerceIn(0f, 1f) else 0f
                }
            }
        }
    }

    /**
     * 柔和色阶对比度拉伸 + S 曲线中间调过渡 + 3×3 轻度边缘锐化（Unsharp Mask），
     * 使人像五官、建筑线条与专辑字体在点阵及 ASCII 模式下清晰可辨。
     */
    private fun enhanceContrastAndSharpen(
        raw: FloatArray,
        cols: Int,
        rows: Int,
        sharpenAmount: Float
    ): FloatArray {
        val sorted = raw.copyOf().apply { sort() }
        val pLow = sorted[(sorted.size * 0.025f).toInt().coerceIn(0, sorted.lastIndex)]
        val pHigh = sorted[(sorted.size * 0.975f).toInt().coerceIn(0, sorted.lastIndex)]
        val span = (pHigh - pLow).coerceAtLeast(0.12f)

        val contrasted = FloatArray(raw.size) { i ->
            val orig = raw[i]
            val stretched = ((orig - pLow) / span).coerceIn(0f, 1f)
            val balanced = (orig * 0.36f + stretched * 0.64f).coerceIn(0f, 1f)
            val sCurve = balanced * balanced * (3f - 2f * balanced)
            (balanced * 0.48f + sCurve * 0.52f).coerceIn(0f, 1f)
        }

        if (sharpenAmount <= 0f) return contrasted

        val sharpened = contrasted.copyOf()
        for (r in 1 until rows - 1) {
            val rowOff = r * cols
            for (c in 1 until cols - 1) {
                val center = contrasted[rowOff + c]
                val avgNeighbors = (
                    contrasted[rowOff - cols + c] +
                        contrasted[rowOff + cols + c] +
                        contrasted[rowOff + c - 1] +
                        contrasted[rowOff + c + 1]
                    ) * 0.25f
                val detail = center - avgNeighbors
                sharpened[rowOff + c] = (center + detail * sharpenAmount).coerceIn(0f, 1f)
            }
        }
        return sharpened
    }

    private fun buildAsciiLines(
        luma: FloatArray,
        cols: Int,
        rows: Int,
        invertForLightPaper: Boolean
    ): Array<String> {
        val lastIdx = ASCII_RAMP.lastIndex
        return Array(rows) { r ->
            val rowOff = r * cols
            val chars = CharArray(cols)
            for (c in 0 until cols) {
                val l = luma[rowOff + c]
                // 浅色铜版纸：暗部字符密（@/$），亮部留白（ ）；深色黑卡：亮部密、暗部留空
                val rawDensity = if (invertForLightPaper) (1f - l) else l
                // 轻微中间调伽马曲线，让过渡层级更丰富
                val shaped = rawDensity.coerceIn(0f, 1f).pow(0.92f)
                val idx = (shaped * lastIdx + 0.5f).toInt().coerceIn(0, lastIdx)
                chars[c] = ASCII_RAMP[idx]
            }
            String(chars)
        }
    }

    private fun createFallbackMatrices(): HighResCoverMatrices {
        val htCount = HALFTONE_COLS * HALFTONE_ROWS
        val luma = FloatArray(htCount) { 0.5f }
        val spot = BooleanArray(htCount) { false }
        val blankLine = ".".repeat(ASCII_COLS)
        val lines = Array(ASCII_ROWS) { blankLine }
        return HighResCoverMatrices(
            halftoneCols = HALFTONE_COLS,
            halftoneRows = HALFTONE_ROWS,
            halftoneLuma = luma,
            halftoneSpotMask = spot,
            asciiCols = ASCII_COLS,
            asciiRows = ASCII_ROWS,
            asciiLinesLightPaper = lines,
            asciiLinesDarkPaper = lines
        )
    }
}

/**
 * 卡片 3 专属超高精度专辑封面实时渲染器：
 * - [MusicCoverRenderMode.HALFTONE_DOTS]：116×66 精密半调网点（自动适配浅色铜版纸 / 深色覆膜黑卡极性，
 *   缩小单点半径并强化中间调过渡，对高饱和/高亮代表区域点缀主题印刷专色）。
 * - [MusicCoverRenderMode.ASCII_ART]：112×48 超精细字符画，基于 Compose `Canvas` + `nativeCanvas.drawText`
 *   精确按画布宽高计算字符步距与缩放比，67 级亮度字符完整铺满整个封面区域。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HighResAlbumCoverRenderer(
    bitmap: Bitmap?,
    artworkKey: String,
    mode: MusicCoverRenderMode,
    isPlaying: Boolean,
    paperColor: Color,
    inkColor: Color,
    spotColor: Color,
    onToggleRenderMode: () -> Unit,
    onPickCustomImage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDarkPaper = remember(paperColor) { paperColor.luminance() < 0.42f }

    var matrices by remember { mutableStateOf<HighResCoverMatrices?>(null) }

    // 后台协程预计算并命中 LRU 缓存，切卡或进度条刷新零主线程开销
    LaunchedEffect(artworkKey, bitmap) {
        matrices = HighResCoverSampler.getOrBuildMatrices(artworkKey, bitmap)
    }

    val infinite = rememberInfiniteTransition(label = "hires_cover_pulse")
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3800),
            repeatMode = RepeatMode.Restart
        ),
        label = "halftone_wave"
    )

    val asciiPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            isSubpixelText = true
            isLinearText = true
            style = Paint.Style.FILL
        }
    }

    val frameShape = RoundedCornerShape(14.dp)
    val frameBg = if (isDarkPaper) {
        Color.Black.copy(alpha = 0.24f)
    } else {
        inkColor.copy(alpha = 0.03f)
    }
    val frameBorder = inkColor.copy(alpha = if (isDarkPaper) 0.24f else 0.18f)

    Box(
        modifier = modifier
            .clip(frameShape)
            .background(frameBg)
            .border(0.8.dp, frameBorder, frameShape)
            .combinedClickable(
                onClick = onToggleRenderMode,
                onLongClick = onPickCustomImage
            )
            .testTag("music_cover_canvas")
            .padding(horizontal = 6.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        val current = matrices
        if (current == null) {
            Text(
                text = "SAMPLING 116x66 MATRIX...",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                letterSpacing = 1.sp,
                color = inkColor.copy(alpha = 0.5f)
            )
        } else if (mode == MusicCoverRenderMode.HALFTONE_DOTS) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cols = current.halftoneCols
                val rows = current.halftoneRows
                val lumaArr = current.halftoneLuma
                val spotArr = current.halftoneSpotMask

                val cellW = size.width / cols
                val cellH = size.height / rows
                // 精致小网点半径，保留丝滑中间调与清晰人物/物体边缘
                val maxDotRadius = min(cellW, cellH) * 0.455f
                val inkPrimary = inkColor.copy(alpha = if (isDarkPaper) 0.94f else 0.92f)
                val spotPrimary = spotColor.copy(alpha = 0.95f)
                val subtleGridDot = inkColor.copy(alpha = if (isDarkPaper) 0.05f else 0.04f)

                for (r in 0 until rows) {
                    val rowOff = r * cols
                    val cy = (r + 0.5f) * cellH
                    for (c in 0 until cols) {
                        val idx = rowOff + c
                        val lum = lumaArr[idx]
                        // 深色主题：亮部点大、暗部留空；浅色铜版纸：暗部油墨点大、亮部留白
                        val rawWeight = if (isDarkPaper) lum else (1f - lum)
                        val cx = (c + 0.5f) * cellW

                        if (rawWeight < 0.048f) {
                            if ((r + c) % 3 == 0) {
                                drawCircle(
                                    color = subtleGridDot,
                                    radius = maxDotRadius * 0.14f,
                                    center = Offset(cx, cy)
                                )
                            }
                            continue
                        }

                        // 中间调柔和伽马曲线，增强暗部与灰阶层次过渡
                        val tonalWeight = rawWeight.pow(0.88f)
                        val breath = if (isPlaying) {
                            sin(wavePhase + c * 0.11f + r * 0.14f) * 0.024f
                        } else 0f
                        val finalWeight = (tonalWeight + breath).coerceIn(0.08f, 1.0f)
                        val isSpot = spotArr[idx] && rawWeight > 0.24f

                        drawCircle(
                            color = if (isSpot) spotPrimary else inkPrimary,
                            radius = maxDotRadius * finalWeight,
                            center = Offset(cx, cy)
                        )
                    }
                }
            }
        } else {
            // 112×48 超精细 ASCII 字符画：Canvas + nativeCanvas.drawText 精确铺满整个画布
            val lines = if (isDarkPaper) current.asciiLinesDarkPaper else current.asciiLinesLightPaper
            val inkArgb = inkColor.copy(alpha = 0.94f).toArgb()

            Canvas(modifier = Modifier.fillMaxSize()) {
                val cols = current.asciiCols
                val rows = current.asciiRows
                if (cols <= 0 || rows <= 0 || size.width <= 1f || size.height <= 1f) return@Canvas

                val cellW = size.width / cols
                val cellH = size.height / rows

                asciiPaint.color = inkArgb
                asciiPaint.textScaleX = 1f
                asciiPaint.textSize = (cellH * 1.16f).coerceAtLeast(3.5f)
                val singleCharW = asciiPaint.measureText("M").coerceAtLeast(0.5f)
                // 精确校正水平字宽比，确保 112 列等宽字符严丝合缝撑满整个封面区宽度
                asciiPaint.textScaleX = (cellW / singleCharW).coerceIn(0.55f, 1.55f)
                val fm = asciiPaint.fontMetrics
                val baselineShift = (cellH - (fm.descent + fm.ascent)) * 0.5f

                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    for (r in 0 until rows) {
                        val baselineY = r * cellH + baselineShift
                        native.drawText(lines[r], 0f, baselineY, asciiPaint)
                    }
                }
            }
        }
    }
}
