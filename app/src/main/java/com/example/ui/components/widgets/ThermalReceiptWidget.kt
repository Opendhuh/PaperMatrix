package com.example.ui.components.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BoardWidgetItem
import com.example.data.model.WidgetGridSize
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ① 热敏小票便签（Thermal Receipt）：
 * - 上下锯齿撕边（Sawtooth Tear Edge）+ 顶部日期时间戳与小票序号
 * - 快速新增等宽待办项（[ ] / [x]）、点击勾选划掉与「撕掉归档」已完成项
 */
@Composable
fun ThermalReceiptWidget(
    widget: BoardWidgetItem,
    currentTimeMillis: Long,
    onAddTodo: (String) -> Unit,
    onToggleTodo: (String) -> Unit,
    onTearCompleted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalPrintPalette.current
    val paperBg = if (palette.isDarkCanvas) palette.coatedCardColors[1] else palette.coatedCardColors[0]
    val ink = if (palette.isDarkCanvas) palette.coatedCardInks[1] else palette.coatedCardInks[0]
    val subInk = if (palette.isDarkCanvas) palette.coatedCardSecondaryInks[1] else palette.coatedCardSecondaryInks[0]
    val spot = palette.spotAccent
    val isCompact = widget.size == WidgetGridSize.SIZE_2X2

    var draft by remember(widget.id) { mutableStateOf("") }
    val dateStamp = remember(currentTimeMillis / 60_000L) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(currentTimeMillis))
    }
    val completedCount = widget.receiptItems.count { it.checked }
    val visibleItems = remember(widget.receiptItems, widget.size) {
        val maxShow = when (widget.size) {
            WidgetGridSize.SIZE_2X2 -> 4
            WidgetGridSize.SIZE_4X2 -> 5
            WidgetGridSize.SIZE_4X4 -> 10
        }
        widget.receiptItems.take(maxShow)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("widget_thermal_receipt_${widget.id}")
    ) {
        // 顶部锯齿撕边
        SerratedEdge(color = paperBg, edgeStroke = palette.hairline, isTop = true)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(paperBg)
                .border(0.6.dp, palette.hairline)
                .padding(horizontal = if (isCompact) 10.dp else 14.dp, vertical = 10.dp)
        ) {
            // 小票页眉：编号 + 日期时间戳
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isCompact) "RCPT // #${(widget.receiptArchivedCount + 1).toString().padStart(2, '0')}"
                    else "${widget.receiptTitle} // #${(widget.receiptArchivedCount + 1).toString().padStart(3, '0')}",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (isCompact) 9.sp else 10.sp,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!isCompact) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = dateStamp,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        color = subInk
                    )
                }
            }

            if (isCompact) {
                Text(
                    text = dateStamp,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 8.5.sp,
                    color = subInk
                )
            }

            Text(
                text = if (isCompact) "- - - - - - - - -" else "- - - - - - - - - - - - - - - - - -",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.sp,
                color = subInk.copy(alpha = 0.45f),
                maxLines = 1
            )

            Spacer(modifier = Modifier.height(4.dp))

            // 待办清单
            if (visibleItems.isEmpty()) {
                Text(
                    text = "[ ] 暂无小票事项 · 下方输入回车新增",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = if (isCompact) 9.5.sp else 10.5.sp,
                    color = subInk.copy(alpha = 0.72f),
                    maxLines = 2,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    visibleItems.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onToggleTodo(item.id) }
                                .testTag("receipt_item_${item.id}")
                                .padding(vertical = 3.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (item.checked) "[x]" else "[ ]",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (isCompact) 10.sp else 11.sp,
                                color = if (item.checked) spot else ink
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = item.text,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = if (isCompact) 10.5.sp else 11.5.sp,
                                color = if (item.checked) subInk.copy(alpha = 0.6f) else ink,
                                textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (widget.receiptItems.size > visibleItems.size) {
                        Text(
                            text = "... +${widget.receiptItems.size - visibleItems.size} MORE",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            color = subInk
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 快速新增等宽输入框
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ink.copy(alpha = 0.055f))
                    .border(0.6.dp, ink.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (draft.isEmpty()) {
                        Text(
                            text = if (isCompact) "+ 待办..." else "+ 新增等宽待办项...",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = subInk.copy(alpha = 0.65f),
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it.take(48) },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.5.sp,
                            color = ink
                        ),
                        cursorBrush = SolidColor(spot),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                val trimmed = draft.trim()
                                if (trimmed.isNotEmpty()) {
                                    onAddTodo(trimmed)
                                    draft = ""
                                }
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("receipt_input_${widget.id}")
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (draft.isNotBlank()) spot else ink.copy(alpha = 0.10f))
                        .clickable {
                            val trimmed = draft.trim()
                            if (trimmed.isNotEmpty()) {
                                onAddTodo(trimmed)
                                draft = ""
                            }
                        }
                        .testTag("receipt_add_btn_${widget.id}")
                        .padding(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "新增待办",
                        tint = if (draft.isNotBlank()) palette.onSpotAccent else ink,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            // 底部汇总与「撕掉归档」操作栏
            if (completedCount > 0 || widget.receiptArchivedCount > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ARCHIVED:${widget.receiptArchivedCount}",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 8.5.sp,
                        color = subInk
                    )
                    if (completedCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(spot.copy(alpha = 0.14f))
                                .border(0.7.dp, spot.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                .clickable(onClick = onTearCompleted)
                                .testTag("receipt_tear_btn_${widget.id}")
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCut,
                                contentDescription = "撕掉归档已完成项",
                                tint = spot,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "撕掉归档($completedCount)",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                color = spot
                            )
                        }
                    }
                }
            }
        }

        // 底部锯齿撕边
        SerratedEdge(color = paperBg, edgeStroke = palette.hairline, isTop = false)
    }
}

@Composable
private fun SerratedEdge(
    color: Color,
    edgeStroke: Color,
    isTop: Boolean
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(7.dp)
    ) {
        val toothW = 9.dp.toPx()
        val count = (size.width / toothW).toInt().coerceAtLeast(8)
        val step = size.width / count
        val path = Path()
        if (isTop) {
            path.moveTo(0f, size.height)
            for (i in 0 until count) {
                val x0 = i * step
                val midX = x0 + step * 0.5f
                val x1 = (i + 1) * step
                path.lineTo(midX, 0f)
                path.lineTo(x1, size.height)
            }
            path.lineTo(size.width, size.height)
            path.lineTo(0f, size.height)
            path.close()
        } else {
            path.moveTo(0f, 0f)
            for (i in 0 until count) {
                val x0 = i * step
                val midX = x0 + step * 0.5f
                val x1 = (i + 1) * step
                path.lineTo(midX, size.height)
                path.lineTo(x1, 0f)
            }
            path.lineTo(size.width, 0f)
            path.close()
        }
        drawPath(path = path, color = color)
        drawPath(
            path = path,
            color = edgeStroke.copy(alpha = 0.55f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.6.dp.toPx())
        )
    }
}
