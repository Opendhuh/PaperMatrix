package com.example.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.PaperTiltState
import com.example.ui.theme.PrintThemePalette

/**
 * 300g 高克重铜版纸材质修饰器。
 *
 * 物理层级包含：
 * 1. 方向性偏心实体投影（向右下方偏置，随叠放层级升高更立体，微倾状态下呈现真实厚卡纸叠压感）
 * 2. 上沿压影（前卡向后方露边卡片投射清晰折边阴影）
 * 3. 高克重铜版纸本体底色与 1dp 左上受光高光切边（模拟 300g 厚卡纸切面厚度）
 * 4. 极克制斜向哑光覆膜反光渐变（Sheen 透明度 5%–8%，响应陀螺仪倾角与手势）+ 高频涂层微粒
 */
fun Modifier.coatedPaperCard(
    paperColor: Color,
    palette: PrintThemePalette,
    tiltState: PaperTiltState,
    gestureSheenBias: Float = 0f,
    cornerRadius: Dp = 28.dp,
    shadowElevationDepth: Float = 1f,
    grainSeed: Int = 17
): Modifier = this
    .drawBehind {
        val radiusPx = cornerRadius.toPx()

        // 1. 方向性偏心实影（右下偏置，层级越靠上阴影越立体深邃）
        val layers = 5
        for (i in layers downTo 1) {
            val f = i / layers.toFloat()
            val offsetX = (5.5f * shadowElevationDepth * f).dp.toPx()
            val offsetY = (9.5f * shadowElevationDepth * f).dp.toPx()
            val spread = (1.6f * f).dp.toPx()
            val baseAlpha = if (palette.isDarkCanvas) 0.16f else 0.115f
            val alpha = (baseAlpha * shadowElevationDepth * (1.30f - f * 0.72f)).coerceIn(0.015f, 0.30f)
            drawRoundRect(
                color = palette.paperShadow.copy(alpha = alpha),
                topLeft = Offset(offsetX - spread * 0.25f, offsetY - spread * 0.2f),
                size = Size(size.width + spread * 0.5f, size.height + spread * 0.45f),
                cornerRadius = CornerRadius(radiusPx, radiusPx)
            )
        }
        // 近距接触阴影（Contact Shadow），紧贴纸缘下右方，强化 300g 卡纸实体接触厚度
        drawRoundRect(
            color = palette.paperShadow.copy(alpha = (0.16f * shadowElevationDepth).coerceIn(0.06f, 0.26f)),
            topLeft = Offset((1.8f * shadowElevationDepth).dp.toPx(), (2.8f * shadowElevationDepth).dp.toPx()),
            size = size,
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )
        // 上边缘向背后露边卡片投射的清晰叠压阴影
        drawRoundRect(
            color = palette.paperShadow.copy(alpha = (0.16f * shadowElevationDepth).coerceIn(0.05f, 0.24f)),
            topLeft = Offset(2.dp.toPx(), (-4.0f).dp.toPx()),
            size = Size(size.width - 4.dp.toPx(), 18.dp.toPx()),
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )

        // 2. 铜版纸本体底色
        drawRoundRect(
            color = paperColor,
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )
    }
    .drawWithContent {
        drawContent()
        val radiusPx = cornerRadius.toPx()

        // 3. 极克制斜向哑光覆膜反光渐变（Sheen 透明度严格控制在 5%–8% 区间，保留哑光印刷高级感）
        val sheenCenterX = size.width * (0.44f + tiltState.tiltX * 0.40f + gestureSheenBias * 0.32f)
        val sheenCenterY = size.height * (0.30f + tiltState.tiltY * 0.34f)
        val sheenAlpha = if (palette.isDarkCanvas) 0.058f else 0.075f
        val sheenBrush = Brush.linearGradient(
            colors = listOf(
                Color.Transparent,
                palette.paperSheen.copy(alpha = sheenAlpha),
                Color.Transparent
            ),
            start = Offset(sheenCenterX - size.width * 0.52f, sheenCenterY - size.height * 0.42f),
            end = Offset(sheenCenterX + size.width * 0.52f, sheenCenterY + size.height * 0.42f)
        )
        drawRoundRect(
            brush = sheenBrush,
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )

        // 4. 细微高频涂层微粒（确定性哈希分布，模拟真实哑粉涂层触感）
        val grainColor = palette.paperGrainTint.copy(alpha = if (palette.isDarkCanvas) 0.045f else 0.035f)
        val dotCount = 180
        var hash = grainSeed * 1103515245 + 12345
        for (i in 0 until dotCount) {
            hash = hash * 1664525 + 1013904223
            val rx = ((hash ushr 16) and 0xFFFF) / 65535f
            hash = hash * 1664525 + 1013904223
            val ry = ((hash ushr 16) and 0xFFFF) / 65535f
            val dotRadius = if ((hash and 3) == 0) 1.05f else 0.65f
            drawCircle(
                color = grainColor,
                radius = dotRadius,
                center = Offset(rx * size.width, ry * size.height)
            )
        }

        // 5. 1dp 左上高光受光切边（模拟 300g 厚卡纸顶边与左边的切边受光厚度）
        val litEdgeAlpha = if (palette.isDarkCanvas) 0.22f else 0.62f
        val litBevelBrush = Brush.linearGradient(
            colors = listOf(
                palette.paperSheen.copy(alpha = litEdgeAlpha),
                palette.paperSheen.copy(alpha = litEdgeAlpha * 0.45f),
                Color.Transparent,
                Color.Transparent
            ),
            start = Offset(0f, 0f),
            end = Offset(size.width * 0.88f, size.height * 0.88f)
        )
        drawRoundRect(
            brush = litBevelBrush,
            topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
            size = Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()),
            cornerRadius = CornerRadius(radiusPx, radiusPx),
            style = Stroke(width = 1.dp.toPx())
        )

        // 外缘印刷裁切细线
        drawRoundRect(
            color = palette.hairline,
            cornerRadius = CornerRadius(radiusPx, radiusPx),
            style = Stroke(width = 0.75.dp.toPx())
        )
    }

/**
 * 哑光牛皮纸档案袋材质修饰器。
 *
 * 包含：
 * - 带错位凸耳（Manila Tab）的完整档案袋廓形路径
 * - 方向性偏心厚卡纸影（右下偏置）
 * - 温润纸浆纤维斑点与短纤维丝纹
 * - 袋口封口压痕虚线（Crease Line）与左上 1dp 微受光纸缘
 */
fun Modifier.kraftArchiveFolder(
    folderColor: Color,
    palette: PrintThemePalette,
    tabSlotIndex: Int,
    shadowElevationDepth: Float = 1f,
    fiberSeed: Int = 41
): Modifier = this
    .drawBehind {
        val tabHeight = 26.dp.toPx()
        val cornerR = 22.dp.toPx()
        val tabCornerR = 12.dp.toPx()
        val tabWidth = (size.width * 0.36f).coerceIn(112.dp.toPx(), 168.dp.toPx())
        val tabStartX = when (tabSlotIndex.coerceIn(0, 2)) {
            0 -> 18.dp.toPx()
            1 -> (size.width - tabWidth) * 0.48f
            else -> size.width - tabWidth - 18.dp.toPx()
        }

        val folderPath = buildKraftFolderPath(
            width = size.width,
            height = size.height,
            tabHeight = tabHeight,
            tabStartX = tabStartX,
            tabWidth = tabWidth,
            cornerR = cornerR,
            tabCornerR = tabCornerR
        )

        // 方向性右下偏心厚卡纸影
        for (i in 5 downTo 1) {
            val f = i / 5f
            val dx = (5.0f * shadowElevationDepth * f).dp.toPx()
            val dy = (8.5f * shadowElevationDepth * f).dp.toPx()
            val shadowPath = Path().apply {
                addPath(folderPath, Offset(dx, dy))
            }
            drawPath(
                path = shadowPath,
                color = palette.paperShadow.copy(alpha = (0.125f * shadowElevationDepth * (1.28f - f * 0.68f)).coerceIn(0.02f, 0.28f))
            )
        }

        // 牛皮纸本体填充（轻微上下哑光色差模拟纸张自然受光）
        val kraftBrush = Brush.verticalGradient(
            colors = listOf(
                folderColor,
                folderColor.copy(
                    red = (folderColor.red * 0.96f).coerceIn(0f, 1f),
                    green = (folderColor.green * 0.95f).coerceIn(0f, 1f),
                    blue = (folderColor.blue * 0.93f).coerceIn(0f, 1f)
                )
            )
        )
        drawPath(path = folderPath, brush = kraftBrush)

        // 纸浆颗粒与随机纤维短丝
        var seed = fiberSeed * 1664525 + 1013904223
        val darkFiber = palette.kraftInk.copy(alpha = if (palette.isDarkCanvas) 0.14f else 0.085f)
        val lightPulp = palette.paperSheen.copy(alpha = if (palette.isDarkCanvas) 0.05f else 0.14f)

        for (i in 0 until 135) {
            seed = seed * 1664525 + 1013904223
            val x = ((seed ushr 16) and 0xFFFF) / 65535f * size.width
            seed = seed * 1664525 + 1013904223
            val y = tabHeight + ((seed ushr 16) and 0xFFFF) / 65535f * (size.height - tabHeight)
            val isFiberLine = (seed and 7) < 3
            if (isFiberLine) {
                val len = (3.5f + ((seed ushr 4) and 7))
                val dy = (((seed ushr 8) and 7) - 3.5f) * 0.7f
                drawLine(
                    color = if ((seed and 1) == 0) darkFiber else lightPulp,
                    start = Offset(x, y),
                    end = Offset(x + len, y + dy),
                    strokeWidth = 0.85f,
                    cap = StrokeCap.Round
                )
            } else {
                drawCircle(
                    color = if ((seed and 2) == 0) darkFiber else lightPulp,
                    radius = if ((seed and 4) == 0) 1.3f else 0.75f,
                    center = Offset(x, y)
                )
            }
        }

        // 袋口封口压痕线（Crease Line）
        val creaseY = tabHeight + 12.dp.toPx()
        drawLine(
            color = palette.kraftInk.copy(alpha = 0.22f),
            start = Offset(14.dp.toPx(), creaseY),
            end = Offset(size.width - 14.dp.toPx(), creaseY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        )
        drawLine(
            color = palette.paperSheen.copy(alpha = if (palette.isDarkCanvas) 0.07f else 0.26f),
            start = Offset(14.dp.toPx(), creaseY + 1.2.dp.toPx()),
            end = Offset(size.width - 14.dp.toPx(), creaseY + 1.2.dp.toPx()),
            strokeWidth = 0.8.dp.toPx()
        )

        // 1dp 左上受光切边 + 档案袋裁切边描边
        val kraftLitBrush = Brush.linearGradient(
            colors = listOf(
                palette.paperSheen.copy(alpha = if (palette.isDarkCanvas) 0.14f else 0.34f),
                Color.Transparent
            ),
            start = Offset(0f, 0f),
            end = Offset(size.width * 0.75f, size.height * 0.75f)
        )
        drawPath(
            path = folderPath,
            brush = kraftLitBrush,
            style = Stroke(width = 1.dp.toPx())
        )
        drawPath(
            path = folderPath,
            color = palette.kraftInk.copy(alpha = 0.26f),
            style = Stroke(width = 0.9.dp.toPx())
        )
    }

/** 构建带凸耳标签的牛皮纸档案袋轮廓路径 */
private fun buildKraftFolderPath(
    width: Float,
    height: Float,
    tabHeight: Float,
    tabStartX: Float,
    tabWidth: Float,
    cornerR: Float,
    tabCornerR: Float
): Path {
    val tabEndX = (tabStartX + tabWidth).coerceAtMost(width - cornerR)
    val safeTabStartX = tabStartX.coerceAtLeast(cornerR * 0.6f)
    val slope = tabHeight * 0.55f

    return Path().apply {
        moveTo(0f, tabHeight + cornerR)
        quadraticTo(0f, tabHeight, cornerR, tabHeight)
        lineTo((safeTabStartX - slope).coerceAtLeast(cornerR), tabHeight)
        lineTo(safeTabStartX, tabCornerR)
        quadraticTo(safeTabStartX + tabCornerR * 0.3f, 0f, safeTabStartX + tabCornerR, 0f)
        lineTo(tabEndX - tabCornerR, 0f)
        quadraticTo(tabEndX - tabCornerR * 0.3f, 0f, tabEndX, tabCornerR)
        lineTo((tabEndX + slope).coerceAtMost(width - cornerR), tabHeight)
        lineTo(width - cornerR, tabHeight)
        quadraticTo(width, tabHeight, width, tabHeight + cornerR)
        lineTo(width, height - cornerR)
        quadraticTo(width, height, width - cornerR, height)
        lineTo(cornerR, height)
        quadraticTo(0f, height, 0f, height - cornerR)
        close()
    }
}
