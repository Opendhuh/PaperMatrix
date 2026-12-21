package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BoardWidgetItem
import com.example.data.model.BoardWidgetKind
import com.example.data.model.LauncherPageConfig
import com.example.data.model.SystemTelemetrySnapshot
import com.example.data.model.WidgetGridSize
import com.example.system.SystemAppWidgetManager
import com.example.ui.components.widgets.AsciiTelemetryWidget
import com.example.ui.components.widgets.HalftonePolaroidWidget
import com.example.ui.components.widgets.PunchCardYearDotsWidget
import com.example.ui.components.widgets.SystemAppWidgetCard
import com.example.ui.components.widgets.ThermalReceiptWidget
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import com.example.ui.theme.SpaceGroteskFamily

/** 贴板行打包模型：相邻的两个 2×2 组件自动并排成两列，4×2 / 4×4 占满整行 */
sealed class GridBoardRow {
    data class FullRow(val widget: BoardWidgetItem) : GridBoardRow()
    data class PairRow(val left: BoardWidgetItem, val right: BoardWidgetItem?) : GridBoardRow()
}

fun packGridBoardRows(widgets: List<BoardWidgetItem>): List<GridBoardRow> {
    val rows = mutableListOf<GridBoardRow>()
    var i = 0
    while (i < widgets.size) {
        val current = widgets[i]
        if (current.size == WidgetGridSize.SIZE_2X2) {
            val next = widgets.getOrNull(i + 1)
            if (next != null && next.size == WidgetGridSize.SIZE_2X2) {
                rows += GridBoardRow.PairRow(current, next)
                i += 2
            } else {
                rows += GridBoardRow.PairRow(current, null)
                i += 1
            }
        } else {
            rows += GridBoardRow.FullRow(current)
            i += 1
        }
    }
    return rows
}

/**
 * 活页自定义「方格贴板页（Grid Board）」：
 * - 与当前 4 套印刷主题联动的建筑方格纸 / 裁切垫板细网格底纹（含主副格线与十字对位标）；
 * - 支持自由添加、切换尺寸（2×2 / 4×2 / 4×4）、上下排序、删除组件与第三方小组件装裱外壳切换；
 * - 长按空白网格区即可呼出半屏铜版纸抽屉。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GridBoardPage(
    page: LauncherPageConfig,
    widgets: List<BoardWidgetItem>,
    isEditMode: Boolean,
    currentTimeMillis: Long,
    telemetry: SystemTelemetrySnapshot,
    polaroidPhotoVersion: Long,
    appWidgetManager: SystemAppWidgetManager,
    onToggleEditMode: () -> Unit,
    onOpenAddWidget: () -> Unit,
    onLongPressBlank: () -> Unit,
    onCycleWidgetSize: (String) -> Unit,
    onMoveWidget: (widgetId: String, moveUp: Boolean) -> Unit,
    onRemoveWidget: (String) -> Unit,
    onTogglePrintFrame: (String) -> Unit,
    onTogglePrintDesaturate: (String) -> Unit,
    onAddReceiptTodo: (widgetId: String, text: String) -> Unit,
    onToggleReceiptTodo: (widgetId: String, todoId: String) -> Unit,
    onTearReceiptCompleted: (widgetId: String) -> Unit,
    onTogglePunchMode: (widgetId: String) -> Unit,
    onToggleTodayPunch: (widgetId: String, todayKey: String) -> Unit,
    onUpdatePunchConfig: (widgetId: String, habit: String, cdTitle: String, cdDate: String) -> Unit,
    onRefreshTelemetry: () -> Unit,
    onPickPolaroidPhoto: (widgetId: String) -> Unit,
    onCyclePolaroidMode: (widgetId: String) -> Unit,
    onUpdatePolaroidCaption: (widgetId: String, caption: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalPrintPalette.current
    val scheme = MaterialTheme.colorScheme
    val ink = palette.globalInk
    val subInk = palette.globalSecondaryInk
    val spot = palette.spotAccent
    val packedRows = remember(widgets) { packGridBoardRows(widgets) }

    // 预计算当前页第三方小组件的顺序编号（EXT.01 / EXT.02 ...）
    val extSerialMap = remember(widgets) {
        var seq = 1
        widgets.filter { it.kind == BoardWidgetKind.SYSTEM_APP_WIDGET }
            .associate { it.id to seq++ }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .architecturalCuttingMatGrid(
                minorLineColor = ink.copy(alpha = if (palette.isDarkCanvas) 0.055f else 0.055f),
                majorLineColor = ink.copy(alpha = if (palette.isDarkCanvas) 0.115f else 0.105f),
                crossColor = spot.copy(alpha = if (palette.isDarkCanvas) 0.24f else 0.20f)
            )
            .pointerInput(page.id) {
                detectTapGestures(onLongPress = { onLongPressBlank() })
            }
            .testTag("grid_board_page_${page.id}")
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 贴板页顶栏：建筑图签标题 + [+ 添加组件] + [整理/完成]
            item(key = "board_header_${page.id}") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(scheme.surface.copy(alpha = 0.86f))
                        .border(0.8.dp, palette.hairline, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GRID BOARD // ${page.shortTabLabel}",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.5.sp,
                            letterSpacing = 0.8.sp,
                            color = spot
                        )
                        Text(
                            text = page.title,
                            fontFamily = SpaceGroteskFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(spot)
                                .clickable(onClick = onOpenAddWidget)
                                .testTag("board_add_widget_btn_${page.id}")
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "添加组件",
                                tint = palette.onSpotAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "组件",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp,
                                color = palette.onSpotAccent
                            )
                        }

                        if (widgets.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (isEditMode) ink else ink.copy(alpha = 0.08f))
                                    .border(0.75.dp, ink.copy(alpha = 0.22f), RoundedCornerShape(9.dp))
                                    .clickable(onClick = onToggleEditMode)
                                    .testTag("board_edit_toggle_${page.id}")
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = if (isEditMode) Icons.Outlined.Check else Icons.Outlined.Tune,
                                    contentDescription = if (isEditMode) "完成整理" else "整理组件",
                                    tint = if (isEditMode) palette.desktopBackdrop else ink,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (isEditMode) "完成" else "整理",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp,
                                    color = if (isEditMode) palette.desktopBackdrop else ink
                                )
                            }
                        }
                    }
                }
            }

            if (widgets.isEmpty()) {
                item(key = "board_empty_${page.id}") {
                    EmptyGridBoardCard(
                        ink = ink,
                        subInk = subInk,
                        spot = spot,
                        onSpot = palette.onSpotAccent,
                        onAddWidget = onOpenAddWidget
                    )
                }
            } else {
                items(
                    items = packedRows,
                    key = { row ->
                        when (row) {
                            is GridBoardRow.FullRow -> "full_${row.widget.id}"
                            is GridBoardRow.PairRow -> "pair_${row.left.id}_${row.right?.id ?: "empty"}"
                        }
                    }
                ) { row ->
                    when (row) {
                        is GridBoardRow.FullRow -> {
                            val idx = widgets.indexOfFirst { it.id == row.widget.id }
                            GridWidgetWrapper(
                                widget = row.widget,
                                index = idx,
                                totalCount = widgets.size,
                                isEditMode = isEditMode,
                                extIndex = extSerialMap[row.widget.id] ?: 1,
                                currentTimeMillis = currentTimeMillis,
                                telemetry = telemetry,
                                polaroidPhotoVersion = polaroidPhotoVersion,
                                appWidgetManager = appWidgetManager,
                                onEnterEditMode = { if (!isEditMode) onToggleEditMode() },
                                onCycleSize = { onCycleWidgetSize(row.widget.id) },
                                onMoveUp = { onMoveWidget(row.widget.id, true) },
                                onMoveDown = { onMoveWidget(row.widget.id, false) },
                                onRemove = { onRemoveWidget(row.widget.id) },
                                onTogglePrintFrame = { onTogglePrintFrame(row.widget.id) },
                                onTogglePrintDesaturate = { onTogglePrintDesaturate(row.widget.id) },
                                onAddReceiptTodo = { onAddReceiptTodo(row.widget.id, it) },
                                onToggleReceiptTodo = { onToggleReceiptTodo(row.widget.id, it) },
                                onTearReceiptCompleted = { onTearReceiptCompleted(row.widget.id) },
                                onTogglePunchMode = { onTogglePunchMode(row.widget.id) },
                                onToggleTodayPunch = { onToggleTodayPunch(row.widget.id, it) },
                                onUpdatePunchConfig = { h, ct, cd -> onUpdatePunchConfig(row.widget.id, h, ct, cd) },
                                onRefreshTelemetry = onRefreshTelemetry,
                                onPickPolaroidPhoto = { onPickPolaroidPhoto(row.widget.id) },
                                onCyclePolaroidMode = { onCyclePolaroidMode(row.widget.id) },
                                onUpdatePolaroidCaption = { onUpdatePolaroidCaption(row.widget.id, it) }
                            )
                        }

                        is GridBoardRow.PairRow -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                val leftIdx = widgets.indexOfFirst { it.id == row.left.id }
                                Box(modifier = Modifier.weight(1f)) {
                                    GridWidgetWrapper(
                                        widget = row.left,
                                        index = leftIdx,
                                        totalCount = widgets.size,
                                        isEditMode = isEditMode,
                                        extIndex = extSerialMap[row.left.id] ?: 1,
                                        currentTimeMillis = currentTimeMillis,
                                        telemetry = telemetry,
                                        polaroidPhotoVersion = polaroidPhotoVersion,
                                        appWidgetManager = appWidgetManager,
                                        onEnterEditMode = { if (!isEditMode) onToggleEditMode() },
                                        onCycleSize = { onCycleWidgetSize(row.left.id) },
                                        onMoveUp = { onMoveWidget(row.left.id, true) },
                                        onMoveDown = { onMoveWidget(row.left.id, false) },
                                        onRemove = { onRemoveWidget(row.left.id) },
                                        onTogglePrintFrame = { onTogglePrintFrame(row.left.id) },
                                        onTogglePrintDesaturate = { onTogglePrintDesaturate(row.left.id) },
                                        onAddReceiptTodo = { onAddReceiptTodo(row.left.id, it) },
                                        onToggleReceiptTodo = { onToggleReceiptTodo(row.left.id, it) },
                                        onTearReceiptCompleted = { onTearReceiptCompleted(row.left.id) },
                                        onTogglePunchMode = { onTogglePunchMode(row.left.id) },
                                        onToggleTodayPunch = { onToggleTodayPunch(row.left.id, it) },
                                        onUpdatePunchConfig = { h, ct, cd -> onUpdatePunchConfig(row.left.id, h, ct, cd) },
                                        onRefreshTelemetry = onRefreshTelemetry,
                                        onPickPolaroidPhoto = { onPickPolaroidPhoto(row.left.id) },
                                        onCyclePolaroidMode = { onCyclePolaroidMode(row.left.id) },
                                        onUpdatePolaroidCaption = { onUpdatePolaroidCaption(row.left.id, it) }
                                    )
                                }

                                Box(modifier = Modifier.weight(1f)) {
                                    if (row.right != null) {
                                        val rightIdx = widgets.indexOfFirst { it.id == row.right.id }
                                        GridWidgetWrapper(
                                            widget = row.right,
                                            index = rightIdx,
                                            totalCount = widgets.size,
                                            isEditMode = isEditMode,
                                            extIndex = extSerialMap[row.right.id] ?: 1,
                                            currentTimeMillis = currentTimeMillis,
                                            telemetry = telemetry,
                                            polaroidPhotoVersion = polaroidPhotoVersion,
                                            appWidgetManager = appWidgetManager,
                                            onEnterEditMode = { if (!isEditMode) onToggleEditMode() },
                                            onCycleSize = { onCycleWidgetSize(row.right.id) },
                                            onMoveUp = { onMoveWidget(row.right.id, true) },
                                            onMoveDown = { onMoveWidget(row.right.id, false) },
                                            onRemove = { onRemoveWidget(row.right.id) },
                                            onTogglePrintFrame = { onTogglePrintFrame(row.right.id) },
                                            onTogglePrintDesaturate = { onTogglePrintDesaturate(row.right.id) },
                                            onAddReceiptTodo = { onAddReceiptTodo(row.right.id, it) },
                                            onToggleReceiptTodo = { onToggleReceiptTodo(row.right.id, it) },
                                            onTearReceiptCompleted = { onTearReceiptCompleted(row.right.id) },
                                            onTogglePunchMode = { onTogglePunchMode(row.right.id) },
                                            onToggleTodayPunch = { onToggleTodayPunch(row.right.id, it) },
                                            onUpdatePunchConfig = { h, ct, cd -> onUpdatePunchConfig(row.right.id, h, ct, cd) },
                                            onRefreshTelemetry = onRefreshTelemetry,
                                            onPickPolaroidPhoto = { onPickPolaroidPhoto(row.right.id) },
                                            onCyclePolaroidMode = { onCyclePolaroidMode(row.right.id) },
                                            onUpdatePolaroidCaption = { onUpdatePolaroidCaption(row.right.id, it) }
                                        )
                                    } else {
                                        // 单个 2×2 右侧显示虚线方格槽位，轻点可直接补位添加组件
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(158.dp)
                                                .clip(RoundedCornerShape(18.dp))
                                                .drawBehind {
                                                    drawRoundRect(
                                                        color = ink.copy(alpha = 0.24f),
                                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()),
                                                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                                                            width = 1.dp.toPx(),
                                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                                                        )
                                                    )
                                                }
                                                .clickable(onClick = onOpenAddWidget)
                                                .padding(12.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Add,
                                                    contentDescription = "补位添加组件",
                                                    tint = subInk,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                Text(
                                                    text = "2×2 SLOT",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    fontSize = 9.sp,
                                                    color = subInk
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridWidgetWrapper(
    widget: BoardWidgetItem,
    index: Int,
    totalCount: Int,
    isEditMode: Boolean,
    extIndex: Int,
    currentTimeMillis: Long,
    telemetry: SystemTelemetrySnapshot,
    polaroidPhotoVersion: Long,
    appWidgetManager: SystemAppWidgetManager,
    onEnterEditMode: () -> Unit,
    onCycleSize: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onTogglePrintFrame: () -> Unit,
    onTogglePrintDesaturate: () -> Unit,
    onAddReceiptTodo: (String) -> Unit,
    onToggleReceiptTodo: (String) -> Unit,
    onTearReceiptCompleted: () -> Unit,
    onTogglePunchMode: () -> Unit,
    onToggleTodayPunch: (String) -> Unit,
    onUpdatePunchConfig: (String, String, String) -> Unit,
    onRefreshTelemetry: () -> Unit,
    onPickPolaroidPhoto: () -> Unit,
    onCyclePolaroidMode: () -> Unit,
    onUpdatePolaroidCaption: (String) -> Unit
) {
    val palette = LocalPrintPalette.current
    val ink = palette.globalInk
    val spot = palette.spotAccent
    val scheme = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = onEnterEditMode
            ),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // 整理模式控制条：尺寸切换（2×2/4×2/4×4）、上下排序、装裱开关与删除
        if (isEditMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surface.copy(alpha = 0.94f))
                    .border(0.8.dp, spot.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(spot.copy(alpha = 0.14f))
                            .clickable(onClick = onCycleSize)
                            .testTag("widget_resize_${widget.id}")
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "${widget.size.label} ⇄",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            color = spot
                        )
                    }

                    if (widget.kind == BoardWidgetKind.SYSTEM_APP_WIDGET) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (widget.printFrameEnabled) ink else ink.copy(alpha = 0.08f))
                                .clickable(onClick = onTogglePrintFrame)
                                .testTag("widget_frame_toggle_${widget.id}")
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = if (widget.printFrameEnabled) "装裱:开" else "装裱:关",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 8.5.sp,
                                color = if (widget.printFrameEnabled) palette.desktopBackdrop else ink
                            )
                        }
                        if (widget.printFrameEnabled && widget.size != WidgetGridSize.SIZE_2X2) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (widget.printFrameDesaturate) spot.copy(alpha = 0.16f) else ink.copy(alpha = 0.08f))
                                    .clickable(onClick = onTogglePrintDesaturate)
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (widget.printFrameDesaturate) "降饱和:开" else "原色",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 8.5.sp,
                                    color = ink
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (index > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onMoveUp)
                                .testTag("widget_up_${widget.id}")
                                .padding(4.dp)
                        ) {
                            Icon(Icons.Outlined.ArrowUpward, contentDescription = "上移组件", tint = ink, modifier = Modifier.size(15.dp))
                        }
                    }
                    if (index in 0 until totalCount - 1) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onMoveDown)
                                .testTag("widget_down_${widget.id}")
                                .padding(4.dp)
                        ) {
                            Icon(Icons.Outlined.ArrowDownward, contentDescription = "下移组件", tint = ink, modifier = Modifier.size(15.dp))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onRemove)
                            .testTag("widget_delete_${widget.id}")
                            .padding(4.dp)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除组件", tint = spot, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }

        // 具体组件渲染
        when (widget.kind) {
            BoardWidgetKind.THERMAL_RECEIPT -> ThermalReceiptWidget(
                widget = widget,
                currentTimeMillis = currentTimeMillis,
                onAddTodo = onAddReceiptTodo,
                onToggleTodo = onToggleReceiptTodo,
                onTearCompleted = onTearReceiptCompleted
            )

            BoardWidgetKind.PUNCH_YEAR_DOTS -> PunchCardYearDotsWidget(
                widget = widget,
                currentTimeMillis = currentTimeMillis,
                onToggleMode = onTogglePunchMode,
                onToggleTodayPunch = onToggleTodayPunch,
                onUpdateConfig = onUpdatePunchConfig
            )

            BoardWidgetKind.ASCII_TELEMETRY -> AsciiTelemetryWidget(
                widget = widget,
                telemetry = telemetry,
                onRefresh = onRefreshTelemetry
            )

            BoardWidgetKind.HALFTONE_POLAROID -> HalftonePolaroidWidget(
                widget = widget,
                photoVersion = polaroidPhotoVersion,
                onPickPhoto = onPickPolaroidPhoto,
                onCycleRenderMode = onCyclePolaroidMode,
                onUpdateCaption = onUpdatePolaroidCaption
            )

            BoardWidgetKind.SYSTEM_APP_WIDGET -> SystemAppWidgetCard(
                widget = widget,
                extIndex = extIndex,
                appWidgetManager = appWidgetManager
            )
        }
    }
}

@Composable
private fun EmptyGridBoardCard(
    ink: Color,
    subInk: Color,
    spot: Color,
    onSpot: Color,
    onAddWidget: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 36.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(scheme.surface.copy(alpha = 0.88f))
            .border(0.9.dp, ink.copy(alpha = 0.2f), RoundedCornerShape(22.dp))
            .padding(horizontal = 22.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.GridView,
            contentDescription = null,
            tint = spot,
            modifier = Modifier.size(30.dp)
        )
        Text(
            text = "BLANK CUTTING MAT // 空白方格贴板",
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 0.8.sp,
            color = ink
        )
        Text(
            text = "可自由添加 4 款内置印刷组件（热敏小票、打孔打卡/年度点阵、ASCII 硬件仪、半调拍立得）或本机第三方系统小组件。",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 10.5.sp,
            lineHeight = 16.sp,
            color = subInk,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(spot)
                .clickable(onClick = onAddWidget)
                .testTag("empty_board_add_widget_btn")
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, tint = onSpot, modifier = Modifier.size(16.dp))
            Text(
                text = "添加第一个组件",
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.5.sp,
                color = onSpot
            )
        }
    }
}

/** 建筑方格纸 / 裁切垫板细网格底纹（与 4 套主题色彩联动） */
private fun Modifier.architecturalCuttingMatGrid(
    minorLineColor: Color,
    majorLineColor: Color,
    crossColor: Color
): Modifier = this.drawBehind {
    val minorStep = 18.dp.toPx()
    val majorEvery = 4
    val majorStep = minorStep * majorEvery
    val strokeMinor = 0.6.dp.toPx()
    val strokeMajor = 0.9.dp.toPx()
    val crossArm = 3.dp.toPx()

    var x = 0f
    var col = 0
    while (x <= size.width) {
        val isMajor = col % majorEvery == 0
        drawLine(
            color = if (isMajor) majorLineColor else minorLineColor,
            start = Offset(x, 0f),
            end = Offset(x, size.height),
            strokeWidth = if (isMajor) strokeMajor else strokeMinor
        )
        x += minorStep
        col++
    }

    var y = 0f
    var row = 0
    while (y <= size.height) {
        val isMajor = row % majorEvery == 0
        drawLine(
            color = if (isMajor) majorLineColor else minorLineColor,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = if (isMajor) strokeMajor else strokeMinor
        )
        y += minorStep
        row++
    }

    // 主网格交点印刷十字对位标
    var cy = majorStep
    while (cy < size.height) {
        var cx = majorStep
        while (cx < size.width) {
            drawLine(crossColor, Offset(cx - crossArm, cy), Offset(cx + crossArm, cy), strokeMajor)
            drawLine(crossColor, Offset(cx, cy - crossArm), Offset(cx, cy + crossArm), strokeMajor)
            cx += majorStep
        }
        cy += majorStep
    }
}
