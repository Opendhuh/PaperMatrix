package com.example.ui.components

import android.os.Build
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DockActionType
import com.example.data.model.PrivacyMaskStyle
import com.example.data.model.WeatherCity
import com.example.data.model.WeatherCondition
import com.example.system.AppInventoryManager
import com.example.system.PrivacyRedactionPolicy
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

// ==================== 1. 点阵大数字时钟 ====================

private val DOT_FONT_5X7: Map<Char, List<String>> = mapOf(
    '0' to listOf(".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###."),
    '1' to listOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."),
    '2' to listOf(".###.", "#...#", "....#", "..##.", ".#...", "#....", "#####"),
    '3' to listOf(".###.", "#...#", "....#", "..##.", "....#", "#...#", ".###."),
    '4' to listOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
    '5' to listOf("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
    '6' to listOf(".###.", "#....", "####.", "#...#", "#...#", "#...#", ".###."),
    '7' to listOf("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."),
    '8' to listOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
    '9' to listOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."),
    ':' to listOf(".....", "..#..", "..#..", ".....", "..#..", "..#..", ".....")
)

/**
 * 圆形点阵大数字时钟组件（支持展开态大号显示与露边态紧凑显示）。
 */
@Composable
fun DotMatrixClock(
    timeText: String,
    inkColor: Color,
    spotColor: Color,
    dotSize: Dp,
    dotGap: Dp,
    colonVisible: Boolean = true,
    modifier: Modifier = Modifier
) {
    val glyphs = remember(timeText) {
        timeText.map { ch -> ch to (DOT_FONT_5X7[ch] ?: DOT_FONT_5X7['0']!!) }
    }
    val totalCols = remember(glyphs) {
        glyphs.sumOf { (ch, _) -> if (ch == ':') 3 else 5 } + (glyphs.size - 1).coerceAtLeast(0)
    }
    val stepDp = dotSize + dotGap
    val widthDp = stepDp * totalCols
    val heightDp = stepDp * 7

    Canvas(modifier = modifier.size(width = widthDp, height = heightDp)) {
        val stepPx = stepDp.toPx()
        val radiusPx = (dotSize.toPx() * 0.46f)
        val ghostColor = inkColor.copy(alpha = 0.08f)
        var colCursor = 0

        glyphs.forEach { (ch, rows) ->
            val colRange = if (ch == ':') 1..3 else 0..4
            for (r in 0 until 7) {
                var localCol = 0
                for (c in colRange) {
                    val lit = rows[r][c] == '#'
                    val cx = (colCursor + localCol + 0.5f) * stepPx
                    val cy = (r + 0.5f) * stepPx
                    val color = when {
                        ch == ':' && lit -> if (colonVisible) spotColor else ghostColor
                        lit -> inkColor
                        else -> ghostColor
                    }
                    drawCircle(
                        color = color,
                        radius = if (lit) radiusPx else radiusPx * 0.55f,
                        center = Offset(cx, cy)
                    )
                    localCol++
                }
            }
            colCursor += (if (ch == ':') 3 else 5) + 1
        }
    }
}

// ==================== 2. 超高精度 120×54 矢量光栅半调点阵世界地图 ====================

/**
 * 直接印于铜版纸表面的超高精度印刷半调点阵世界地图：
 * - 基于 [WorldMapVectorMask] 简化世界矢量轮廓多边形在内存中 4× 超采样离屏光栅化，
 *   按 120 列 × 54 行（>116×52）高密度采样为精密圆形网点，无外框背景直接套印纸面。
 * - 半调昼夜表现：白昼区陆地点径 100%、深墨 alpha 0.92；黑夜区点径缩至 65%、alpha 0.58，
 *   确保美洲与夜半球在浅色铜版纸上依然清晰锐利、不发灰发飘。
 * - 四角配细 L 形印刷裁切标、极淡经纬虚线底网（突出赤道）、0.8dp 晨昏交界虚线弧，
 *   当前城市采用印刷专色实心点 + 单圈极细呼吸脉冲细环。
 */
@Composable
fun DotMatrixWorldMap(
    city: WeatherCity,
    currentTimeMillis: Long,
    inkColor: Color,
    spotColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "world_map_pulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200),
            repeatMode = RepeatMode.Restart
        ),
        label = "beacon_pulse"
    )

    // 惰性缓存 120×54 矢量离屏光栅化陆地覆盖率掩码
    val landMask = remember { WorldMapVectorMask.landCoverage }

    // 计算当前 UTC 太阳直射经度与真实日期太阳赤纬（用于精准晨昏线与昼夜半调区分）
    val solarGeometry = remember(currentTimeMillis / 60_000L) {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = currentTimeMillis
        }
        val utcHours = utc.get(Calendar.HOUR_OF_DAY) + utc.get(Calendar.MINUTE) / 60.0
        val subSolarLon = ((12.0 - utcHours) * 15.0).let { lon ->
            var v = lon
            while (v > 180.0) v -= 360.0
            while (v < -180.0) v += 360.0
            v
        }
        val dayOfYear = utc.get(Calendar.DAY_OF_YEAR)
        val declDeg = -23.44 * cos(2.0 * PI * (dayOfYear + 10.0) / 365.0)
        Pair(subSolarLon, declDeg)
    }

    Canvas(modifier = modifier) {
        val (subSolarLonDeg, declDeg) = solarGeometry
        val declRad = declDeg * PI / 180.0
        val sinDecl = sin(declRad)
        val cosDecl = cos(declRad)

        val latTop = WorldMapVectorMask.LAT_TOP
        val latSpan = WorldMapVectorMask.LAT_SPAN

        // 为四角裁切定位标留出极细内缩边距，让点阵直接印在纸面上
        val padX = 5.5.dp.toPx()
        val padY = 4.5.dp.toPx()
        val mapLeft = padX
        val mapTop = padY
        val mapW = (size.width - padX * 2f).coerceAtLeast(1f)
        val mapH = (size.height - padY * 2f).coerceAtLeast(1f)

        // 1. 印刷四角极细裁切定位标（L 形角标）
        val cropLen = 6.5.dp.toPx()
        val cropColor = inkColor.copy(alpha = 0.34f)
        val cropStroke = 0.8.dp.toPx()
        drawLine(cropColor, Offset(0f, 0f), Offset(cropLen, 0f), cropStroke)
        drawLine(cropColor, Offset(0f, 0f), Offset(0f, cropLen), cropStroke)
        drawLine(cropColor, Offset(size.width - cropLen, 0f), Offset(size.width, 0f), cropStroke)
        drawLine(cropColor, Offset(size.width, 0f), Offset(size.width, cropLen), cropStroke)
        drawLine(cropColor, Offset(0f, size.height), Offset(cropLen, size.height), cropStroke)
        drawLine(cropColor, Offset(0f, size.height - cropLen), Offset(0f, size.height), cropStroke)
        drawLine(cropColor, Offset(size.width - cropLen, size.height), Offset(size.width, size.height), cropStroke)
        drawLine(cropColor, Offset(size.width, size.height - cropLen), Offset(size.width, size.height), cropStroke)

        // 2. 极淡经纬虚线底网（普通经纬 8%，赤道线 10%）
        val graticuleDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()), 0f)
        val equatorDash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()), 0f)
        val gridStroke = 0.6.dp.toPx()

        listOf(23.5, 0.0, -23.5).forEach { lat ->
            val y = mapTop + (((latTop - lat) / latSpan).toFloat() * mapH)
            val isEquator = lat == 0.0
            drawLine(
                color = inkColor.copy(alpha = if (isEquator) 0.105f else 0.08f),
                start = Offset(mapLeft, y),
                end = Offset(mapLeft + mapW, y),
                strokeWidth = if (isEquator) 0.8.dp.toPx() else gridStroke,
                pathEffect = if (isEquator) equatorDash else graticuleDash
            )
        }
        listOf(-120.0, -60.0, 0.0, 60.0, 120.0).forEach { lon ->
            val x = mapLeft + (((lon + 180.0) / 360.0).toFloat() * mapW)
            drawLine(
                color = inkColor.copy(alpha = if (lon == 0.0) 0.095f else 0.08f),
                start = Offset(x, mapTop),
                end = Offset(x, mapTop + mapH),
                strokeWidth = gridStroke,
                pathEffect = graticuleDash
            )
        }

        // 3. 120×54 超高精度半调点阵绘制
        val cols = WorldMapVectorMask.COLS
        val rows = WorldMapVectorMask.ROWS
        val cellW = mapW / cols
        val cellH = mapH / rows
        val dayLandRadius = minOf(cellW, cellH) * 0.43f
        val nightLandRadius = dayLandRadius * 0.65f
        val oceanMicroRadius = dayLandRadius * 0.34f

        val dayLandColor = inkColor.copy(alpha = 0.92f)
        val nightLandColor = inkColor.copy(alpha = 0.58f)
        val oceanMicroColor = inkColor.copy(alpha = 0.075f)

        for (r in 0 until rows) {
            val rowOffset = r * cols
            val latDeg = latTop - ((r + 0.5) / rows) * latSpan
            val latRad = latDeg * PI / 180.0
            val sinLat = sin(latRad)
            val cosLat = cos(latRad)
            val cy = mapTop + (r + 0.5f) * cellH

            for (c in 0 until cols) {
                val coverage = landMask[rowOffset + c]
                val cx = mapLeft + (c + 0.5f) * cellW

                if (coverage >= 0.25f) {
                    val lonDeg = -180.0 + ((c + 0.5) / cols) * 360.0
                    val hourAngleRad = (lonDeg - subSolarLonDeg) * PI / 180.0
                    val solarAltitudeSin = sinLat * sinDecl + cosLat * cosDecl * cos(hourAngleRad)
                    val isDay = solarAltitudeSin >= 0.0
                    // 海岸边界轻微半调收细（0.86..1.0），主体陆地严格保持 100% / 65% 点径差
                    val edgeScale = if (coverage >= 0.55f) 1f else (0.86f + (coverage - 0.25f) * 0.46f).coerceIn(0.86f, 1f)
                    drawCircle(
                        color = if (isDay) dayLandColor else nightLandColor,
                        radius = (if (isDay) dayLandRadius else nightLandRadius) * edgeScale,
                        center = Offset(cx, cy)
                    )
                } else {
                    drawCircle(
                        color = oceanMicroColor,
                        radius = oceanMicroRadius,
                        center = Offset(cx, cy)
                    )
                }
            }
        }

        // 4. 晨昏交界线（0.8dp 极细虚线弧线，与半调昼夜点阵严格重合）
        val safeTanDecl = tan(declRad).let { t ->
            if (abs(t) < 0.085) (if (t >= 0.0) 0.085 else -0.085) else t
        }
        val terminatorPath = Path()
        var started = false
        val samples = 144
        for (i in 0..samples) {
            val lonDeg = -180.0 + (i.toDouble() / samples) * 360.0
            val hourAngleRad = (lonDeg - subSolarLonDeg) * PI / 180.0
            val latDeg = atan(-cos(hourAngleRad) / safeTanDecl) * 180.0 / PI
            val px = mapLeft + (((lonDeg + 180.0) / 360.0).toFloat() * mapW)
            val py = mapTop + (((latTop - latDeg) / latSpan).toFloat().coerceIn(0f, 1f) * mapH)
            if (!started) {
                terminatorPath.moveTo(px, py)
                started = true
            } else {
                terminatorPath.lineTo(px, py)
            }
        }
        drawPath(
            path = terminatorPath,
            color = inkColor.copy(alpha = 0.36f),
            style = Stroke(
                width = 0.8.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.5.dp.toPx()), 0f)
            )
        )

        // 5. 当前城市标定：印刷专色圆点 + 单圈极细呼吸脉冲细环（锐利克制，不发糊）
        val targetX = mapLeft + (((city.longitude + 180.0) / 360.0).toFloat().coerceIn(0.02f, 0.98f) * mapW)
        val targetY = mapTop + (((latTop - city.latitude) / latSpan).toFloat().coerceIn(0.04f, 0.96f) * mapH)

        val ringRadius = (3.6f + pulse * 6.4f).dp.toPx()
        val ringAlpha = ((1f - pulse) * 0.78f).coerceIn(0f, 0.78f)
        drawCircle(
            color = spotColor.copy(alpha = ringAlpha),
            radius = ringRadius,
            center = Offset(targetX, targetY),
            style = Stroke(width = 0.9.dp.toPx())
        )
        drawCircle(
            color = spotColor,
            radius = 2.6.dp.toPx(),
            center = Offset(targetX, targetY)
        )
    }
}

// ==================== 3. 点阵天气图标 ====================

private val WEATHER_DOT_PATTERNS: Map<WeatherCondition, List<String>> = mapOf(
    WeatherCondition.CLEAR to listOf(
        "....#....",
        ".#..#..#.",
        "..#####..",
        ".#######.",
        "###...###",
        ".#######.",
        "..#####..",
        ".#..#..#.",
        "....#...."
    ),
    WeatherCondition.PARTLY_CLOUDY to listOf(
        "..#.#....",
        "...###...",
        "..####...",
        "....###..",
        "..######.",
        ".########",
        "#########",
        ".#######.",
        "........."
    ),
    WeatherCondition.OVERCAST to listOf(
        ".........",
        "...###...",
        ".#######.",
        ".########",
        "#########",
        "#########",
        ".########",
        "..#####..",
        "........."
    ),
    WeatherCondition.RAIN to listOf(
        "...###...",
        ".#######.",
        "#########",
        ".#######.",
        ".........",
        ".#..#..#.",
        "#..#..#..",
        ".#..#..#.",
        "........."
    ),
    WeatherCondition.SNOW to listOf(
        "...###...",
        ".#######.",
        "#########",
        ".........",
        ".#..#..#.",
        "..#...#..",
        ".#..#..#.",
        "...#.#...",
        "........."
    ),
    WeatherCondition.FOG to listOf(
        ".........",
        ".#######.",
        ".........",
        "#########",
        ".........",
        ".#######.",
        ".........",
        "##.###.##",
        "........."
    )
)

@Composable
fun DotMatrixWeatherIcon(
    condition: WeatherCondition,
    inkColor: Color,
    spotColor: Color,
    modifier: Modifier = Modifier
) {
    val grid = WEATHER_DOT_PATTERNS[condition] ?: WEATHER_DOT_PATTERNS[WeatherCondition.CLEAR]!!
    Canvas(modifier = modifier) {
        val rows = grid.size
        val cols = grid.first().length
        val step = minOf(size.width / cols, size.height / rows)
        val radius = step * 0.36f
        val offsetX = (size.width - step * cols) * 0.5f
        val offsetY = (size.height - step * rows) * 0.5f

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val lit = grid[r][c] == '#'
                val dotColor = when {
                    !lit -> inkColor.copy(alpha = 0.06f)
                    condition == WeatherCondition.CLEAR && r in 2..6 && c in 2..6 -> spotColor
                    condition == WeatherCondition.RAIN && r >= 5 -> spotColor
                    else -> inkColor
                }
                drawCircle(
                    color = dotColor,
                    radius = if (lit) radius else radius * 0.45f,
                    center = Offset(offsetX + (c + 0.5f) * step, offsetY + (r + 0.5f) * step)
                )
            }
        }
    }
}

// ==================== 3.5 底部 Dock 单色点阵印刷图标 ====================

private val DOCK_DOT_PATTERNS: Map<DockActionType, List<String>> = mapOf(
    // 经典工业电话听筒
    DockActionType.DIAL to listOf(
        ".##......",
        "####.....",
        "###......",
        ".##......",
        "..##.....",
        "...##....",
        "....###..",
        "....####.",
        ".....##.."
    ),
    // 旁轴相机机身 + 镜头环
    DockActionType.CAMERA to listOf(
        "...###...",
        "..#####..",
        "#########",
        "#......##",
        "#..###..#",
        "#.#...#.#",
        "#..###..#",
        "#.......#",
        "#########"
    ),
    // 经纬地球仪（浏览器）
    DockActionType.BROWSER to listOf(
        "..#####..",
        ".#..#..#.",
        "#..#.#..#",
        "#.#...#.#",
        "#########",
        "#.#...#.#",
        "#..#.#..#",
        ".#..#..#.",
        "..#####.."
    ),
    // 8 齿机械精密齿轮（设置）
    DockActionType.SETTINGS to listOf(
        "....#....",
        ".#.###.#.",
        "..#####..",
        ".##...##.",
        "###...###",
        ".##...##.",
        "..#####..",
        ".#.###.#.",
        "....#...."
    ),
    // 2×2 点阵矩阵（自定义替换应用）
    DockActionType.CUSTOM_APP to listOf(
        ".........",
        ".###.###.",
        ".###.###.",
        ".###.###.",
        ".........",
        ".###.###.",
        ".###.###.",
        ".###.###.",
        "........."
    )
)

/**
 * 底部 4 入口 Dock 统一高对比度单色点阵图标（9×9 精密圆点），
 * 与上方点阵大数字时钟及天气图标保持一致的印刷视觉语言。
 */
@Composable
fun DotMatrixDockIcon(
    actionType: DockActionType,
    contentDescription: String,
    inkColor: Color,
    modifier: Modifier = Modifier
) {
    val grid = DOCK_DOT_PATTERNS[actionType] ?: DOCK_DOT_PATTERNS[DockActionType.CUSTOM_APP]!!
    Canvas(
        modifier = modifier.semantics {
            this.contentDescription = contentDescription
        }
    ) {
        val rows = grid.size
        val cols = grid.first().length
        val step = minOf(size.width / cols, size.height / rows)
        val litRadius = step * 0.40f
        val ghostRadius = step * 0.16f
        val offsetX = (size.width - step * cols) * 0.5f
        val offsetY = (size.height - step * rows) * 0.5f
        val activeColor = inkColor.copy(alpha = 0.92f)
        val ghostColor = inkColor.copy(alpha = 0.065f)

        for (r in 0 until rows) {
            val rowStr = grid[r]
            for (c in 0 until cols) {
                val lit = rowStr[c] == '#'
                drawCircle(
                    color = if (lit) activeColor else ghostColor,
                    radius = if (lit) litRadius else ghostRadius,
                    center = Offset(offsetX + (c + 0.5f) * step, offsetY + (r + 0.5f) * step)
                )
            }
        }
    }
}

// ==================== 4. ASCII 字符进度条 ====================

/**
 * ASCII 字符进度条（▓▓▓▓▓▓░░░░░░），支持直接点按定位进度。
 */
@Composable
fun AsciiProgressBar(
    progress: Float,
    elapsedLabel: String,
    totalLabel: String,
    inkColor: Color,
    spotColor: Color,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val segments = 18
    val filled = (progress.coerceIn(0f, 1f) * segments).toInt().coerceIn(0, segments)
    val barText = remember(filled) {
        "▓".repeat(filled) + "░".repeat(segments - filled)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeek(ratio)
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = elapsedLabel,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 10.sp,
            color = inkColor.copy(alpha = 0.72f)
        )
        Text(
            text = "[$barText]",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            letterSpacing = 0.5.sp,
            color = spotColor
        )
        Text(
            text = totalLabel,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 10.sp,
            color = inkColor.copy(alpha = 0.72f)
        )
    }
}

// ==================== 5. 第三方应用图标单色点阵渲染与克制角标 ====================

@Composable
fun MonochromeDotMatrixAppIcon(
    packageName: String,
    inventoryManager: AppInventoryManager,
    inkColor: Color,
    spotColor: Color,
    unreadCount: Int,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    var matrix by remember(packageName) { mutableStateOf<FloatArray?>(null) }

    LaunchedEffect(packageName) {
        matrix = inventoryManager.getOrComputeDotMatrix(packageName)
    }

    Box(modifier = modifier.size(size)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(10.dp))
                .background(inkColor.copy(alpha = 0.06f))
                .border(0.8.dp, inkColor.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                .padding(5.dp)
        ) {
            val grid = matrix ?: return@Canvas
            val n = AppInventoryManager.DOT_GRID_SIZE
            val step = minOf(this.size.width / n, this.size.height / n)
            val maxR = step * 0.44f
            for (y in 0 until n) {
                for (x in 0 until n) {
                    val density = grid[y * n + x]
                    if (density > 0.08f) {
                        drawCircle(
                            color = inkColor.copy(alpha = (0.35f + density * 0.65f).coerceIn(0f, 1f)),
                            radius = maxR * (0.4f + density * 0.6f),
                            center = Offset((x + 0.5f) * step, (y + 0.5f) * step)
                        )
                    }
                }
            }
        }

        // 克制印刷专色未读点阵提示
        if (unreadCount > 0) {
            UnreadSpotBadge(
                unreadCount = unreadCount,
                spotColor = spotColor,
                inkOnSpot = Color.White,
                compactDotOnly = unreadCount == 1,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
    }
}

/** 克制化未读角标：单条显示专色点阵小点，多条显示 [99+] 字符角标 */
@Composable
fun UnreadSpotBadge(
    unreadCount: Int,
    spotColor: Color,
    inkOnSpot: Color,
    compactDotOnly: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (unreadCount <= 0) return
    if (compactDotOnly) {
        Canvas(modifier = modifier.size(10.dp)) {
            drawCircle(color = spotColor, radius = 3.5.dp.toPx())
            drawCircle(color = spotColor.copy(alpha = 0.28f), radius = 5.dp.toPx())
        }
    } else {
        val tag = if (unreadCount > 99) "[99+]" else "[$unreadCount]"
        Text(
            text = tag,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 8.5.sp,
            color = inkOnSpot,
            modifier = modifier
                .clip(RoundedCornerShape(4.dp))
                .background(spotColor)
                .padding(horizontal = 3.dp, vertical = 1.dp)
        )
    }
}

// ==================== 6. 三态隐私遮蔽渲染器（零真实内容暴露 + 读屏不可读） ====================

/**
 * 根据 [maskStyle] 将敏感消息内容切换为纯占位隐私遮蔽：
 * 1. 硫酸纸高斯模糊（Tracing Paper Vellum Blur）
 * 2. 点阵马赛克（Dot-Matrix Mosaic）
 * 3. ASCII 机密涂黑（████████）
 *
 * 锁定态下绝不向组合树或无障碍语义树渲染任何真实发送人、正文或回复草稿，
 * 在 Android 11（API 30）与 Android 16（API 36）的视觉画面和 TalkBack 读屏服务中均不可读取。
 */
@Composable
fun PrivacyMaskedBlock(
    isLocked: Boolean,
    maskStyle: PrivacyMaskStyle,
    inkColor: Color,
    paperColor: Color,
    spotColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val lockedModifier = if (isLocked) {
        modifier.clearAndSetSemantics {
            contentDescription = PrivacyRedactionPolicy.lockedAccessibilityLabel(maskStyle)
        }
    } else {
        modifier
    }

    Box(modifier = lockedModifier) {
        when {
            !isLocked -> content()
            maskStyle == PrivacyMaskStyle.TRACING_PAPER_BLUR -> {
                // 纯占位硫酸纸磨砂层：使用合成抽象色块而非真实消息，Android 12+ 叠加硬件 blur，Android 11 呈现多层雾面色带
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(paperColor.copy(alpha = 0.96f))
                        .border(0.8.dp, inkColor.copy(alpha = 0.22f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(10.dp) else Modifier)
                            .padding(16.dp)
                    ) {
                        val barHeights = listOf(0.11f, 0.08f, 0.11f, 0.08f, 0.10f)
                        val barWidths = listOf(0.42f, 0.86f, 0.50f, 0.78f, 0.64f)
                        val rowSpacing = size.height / (barHeights.size + 1)
                        val corner = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        for (i in barHeights.indices) {
                            val y = rowSpacing * (i + 0.55f)
                            val h = (size.height * barHeights[i]).coerceAtLeast(8.dp.toPx())
                            val w = size.width * barWidths[i]
                            // 柔化双层雾面占位条（Android 11 无 RenderEffect 时亦保持柔和磨砂感）
                            drawRoundRect(
                                color = inkColor.copy(alpha = if (i % 2 == 0) 0.13f else 0.09f),
                                topLeft = Offset(0f, y),
                                size = Size(w, h),
                                cornerRadius = corner
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(paperColor.copy(alpha = 0.58f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = PrivacyRedactionPolicy.expandedMaskTitle(maskStyle),
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = spotColor
                            )
                            Text(
                                text = "发送人、正文与草稿已隐藏 · 双击或点右上角锁键查看",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.5.sp,
                                color = inkColor.copy(alpha = 0.74f)
                            )
                        }
                    }
                }
            }
            maskStyle == PrivacyMaskStyle.DOT_MATRIX_MOSAIC -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .border(0.8.dp, inkColor.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val step = 10.dp.toPx()
                        val cols = (size.width / step).toInt().coerceAtLeast(1)
                        val rows = (size.height / step).toInt().coerceAtLeast(1)
                        var h = 73856093
                        for (r in 0 until rows) {
                            for (c in 0 until cols) {
                                h = h * 1664525 + 1013904223
                                val weight = ((h ushr 24) and 0xFF) / 255f
                                val isSpot = (r == rows / 2) && (c % 5 == 0)
                                drawCircle(
                                    color = if (isSpot) spotColor.copy(alpha = 0.7f) else inkColor.copy(alpha = 0.16f + weight * 0.55f),
                                    radius = step * (0.18f + weight * 0.24f),
                                    center = Offset((c + 0.5f) * step, (r + 0.5f) * step)
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(6.dp))
                            .background(paperColor.copy(alpha = 0.92f))
                            .border(0.8.dp, inkColor.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = PrivacyRedactionPolicy.expandedMaskTitle(maskStyle),
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            color = inkColor
                        )
                    }
                }
            }
            maskStyle == PrivacyMaskStyle.ASCII_REDACTION -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(inkColor.copy(alpha = 0.05f))
                        .border(0.8.dp, inkColor.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                ) {
                    Text(
                        text = PrivacyRedactionPolicy.expandedMaskTitle(maskStyle),
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                        color = spotColor
                    )
                    Text(
                        text = "SENDER : ████████  [REDACTED]",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp,
                        color = inkColor,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                    Text(
                        text = "BODY   : ██████████████████████",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp,
                        color = inkColor,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                    Text(
                        text = "DRAFT  : ██████████████  [LOCKED]",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp,
                        color = inkColor.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }
            }
        }
    }
}
