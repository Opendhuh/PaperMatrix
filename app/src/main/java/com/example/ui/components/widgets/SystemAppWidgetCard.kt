package com.example.ui.components.widgets

import android.appwidget.AppWidgetHostView
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.BoardWidgetItem
import com.example.data.model.WidgetGridSize
import com.example.system.SystemAppWidgetManager
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette

/**
 * 原生 Android 第三方桌面小组件（AppWidgetHostView）容器：
 * - 通过 Compose [AndroidView] 渲染真实的系统 [AppWidgetHostView]；
 * - 支持可选的「印刷装裱外壳（Print Frame）」：开启后自动套上与当前主题联动的铜版纸圆角边框、
 *   左上角等宽编号（如 EXT.01）并可选轻度降饱和度，让杂乱的第三方小组件自然融入整体印刷美学。
 */
@Composable
fun SystemAppWidgetCard(
    widget: BoardWidgetItem,
    extIndex: Int,
    appWidgetManager: SystemAppWidgetManager,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalPrintPalette.current
    val paperBg = palette.coatedCardColors[0]
    val ink = palette.coatedCardInks[0]
    val subInk = palette.coatedCardSecondaryInks[0]
    val spot = palette.spotAccent
    val extSerial = remember(extIndex) { "EXT.${extIndex.toString().padStart(2, '0')}" }
    val widgetHeight = when (widget.size) {
        WidgetGridSize.SIZE_2X2 -> 164.dp
        WidgetGridSize.SIZE_4X2 -> 174.dp
        WidgetGridSize.SIZE_4X4 -> 328.dp
    }

    val providerInfo = remember(widget.appWidgetId) {
        appWidgetManager.getAppWidgetInfo(widget.appWidgetId)
    }

    val containerModifier = if (widget.printFrameEnabled) {
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(paperBg)
            .border(0.9.dp, palette.hairline, RoundedCornerShape(20.dp))
            .testTag("widget_system_framed_${widget.id}")
            .padding(horizontal = 10.dp, vertical = 9.dp)
    } else {
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .testTag("widget_system_raw_${widget.id}")
    }

    Column(
        modifier = containerModifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 印刷装裱外壳顶栏：左上角等宽序号 EXT.01 + 组件名
        if (widget.printFrameEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(spot.copy(alpha = 0.14f))
                            .border(0.6.dp, spot.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = extSerial,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            color = spot
                        )
                    }
                    Text(
                        text = widget.providerLabel.ifBlank { "SYSTEM WIDGET" },
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (widget.printFrameDesaturate) {
                    Text(
                        text = "TONED",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 8.sp,
                        color = subInk
                    )
                }
            }
        }

        // 真实的 Android AppWidgetHostView
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(widgetHeight)
                .clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (providerInfo == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ink.copy(alpha = 0.05f))
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "$extSerial // 第三方小组件未就绪",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = ink
                    )
                    Text(
                        text = "原应用可能已卸载或需重新授权绑定，点击「整理」可删除后重加",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        color = subInk
                    )
                }
            } else {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            val hostView = appWidgetManager.createHostView(ctx, widget.appWidgetId)
                            if (hostView != null) {
                                hostView.layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                addView(hostView)
                                appWidgetManager.updateHostViewSize(hostView, widget.size)
                            }
                        }
                    },
                    update = { container ->
                        val hostView = container.getChildAt(0) as? AppWidgetHostView
                        if (hostView != null) {
                            appWidgetManager.updateHostViewSize(hostView, widget.size)
                        }
                        if (widget.printFrameEnabled && widget.printFrameDesaturate) {
                            val matrix = ColorMatrix().apply { setSaturation(0.38f) }
                            val layerPaint = Paint().apply {
                                colorFilter = ColorMatrixColorFilter(matrix)
                            }
                            container.setLayerType(View.LAYER_TYPE_HARDWARE, layerPaint)
                        } else {
                            container.setLayerType(View.LAYER_TYPE_NONE, null)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
