package com.example.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BoardWidgetKind
import com.example.data.model.WidgetGridSize
import com.example.system.InstalledWidgetProviderEntry
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import com.example.ui.theme.SpaceGroteskFamily

/**
 * 添加桌面组件半屏铜版纸抽屉：
 * - Tab 0：4 款内置印刷/点阵/ASCII 原创组件（可选 2×2 / 4×2 / 4×4 初始尺寸）
 * - Tab 1：系统第三方小组件（基于原生 AppWidgetManager / AppWidgetHost，支持开启「印刷装裱外壳」与轻度降饱和）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddWidgetBottomSheet(
    targetPageTitle: String,
    systemProviders: List<InstalledWidgetProviderEntry>,
    isLoadingProviders: Boolean,
    onAddBuiltInWidget: (BoardWidgetKind, WidgetGridSize) -> Unit,
    onSelectSystemProvider: (InstalledWidgetProviderEntry, printFrame: Boolean, desaturate: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalPrintPalette.current
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val sheetBg = palette.coatedCardColors[0]
    val ink = palette.coatedCardInks[0]
    val subInk = palette.coatedCardSecondaryInks[0]
    val spot = palette.spotAccent
    val onSpot = palette.onSpotAccent

    var activeTab by remember { mutableIntStateOf(0) }
    var selectedBuiltInSize by remember { mutableStateOf(WidgetGridSize.SIZE_4X2) }
    var searchQuery by remember { mutableStateOf("") }
    var printFrameEnabled by remember { mutableStateOf(true) }
    var printFrameDesaturate by remember { mutableStateOf(true) }

    val builtInKinds = remember {
        listOf(
            BoardWidgetKind.THERMAL_RECEIPT,
            BoardWidgetKind.PUNCH_YEAR_DOTS,
            BoardWidgetKind.ASCII_TELEMETRY,
            BoardWidgetKind.HALFTONE_POLAROID
        )
    }

    val filteredProviders = remember(systemProviders, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) systemProviders
        else systemProviders.filter {
            it.appLabel.contains(q, ignoreCase = true) ||
                it.widgetLabel.contains(q, ignoreCase = true) ||
                it.packageName.contains(q, ignoreCase = true)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBg,
        contentColor = ink,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("add_widget_sheet_root")
        ) {
            // 标题栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ADD WIDGET // 目标：$targetPageTitle",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        letterSpacing = 0.8.sp,
                        color = spot,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "添加桌面组件",
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        color = ink
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(44.dp).testTag("add_widget_close_btn")
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭组件面板", tint = ink)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 双标签切换：内置印刷组件 / 系统第三方小组件
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ink.copy(alpha = 0.06f))
                    .border(0.75.dp, ink.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("内置印刷组件 (4)", "系统第三方小组件 (${systemProviders.size})").forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) spot else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { activeTab = idx }
                            .testTag("widget_picker_tab_$idx")
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            color = if (selected) onSpot else ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (activeTab == 0) {
                // 内置组件初始尺寸选择栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "初始网格尺寸：",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.5.sp,
                        color = subInk
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WidgetGridSize.entries.forEach { sz ->
                            val selected = selectedBuiltInSize == sz
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selected) ink else ink.copy(alpha = 0.08f))
                                    .clickable { selectedBuiltInSize = sz }
                                    .testTag("builtin_size_${sz.name}")
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = sz.label,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    color = if (selected) palette.desktopBackdrop else ink
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(builtInKinds, key = { it.name }) { kind ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ink.copy(alpha = 0.05f))
                                .border(0.8.dp, ink.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                                .clickable { onAddBuiltInWidget(kind, selectedBuiltInSize) }
                                .testTag("add_builtin_${kind.name}")
                                .padding(horizontal = 13.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = kind.code,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.5.sp,
                                        color = spot
                                    )
                                    Text(
                                        text = kind.displayName,
                                        fontFamily = SpaceGroteskFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        color = ink
                                    )
                                }
                                Text(
                                    text = kind.subtitle,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.sp,
                                    color = subInk
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(spot)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null, tint = onSpot, modifier = Modifier.size(13.dp))
                                    Text(
                                        text = "添加",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        color = onSpot
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // 系统第三方小组件：装裱开关 + 搜索栏 + 列表
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ink.copy(alpha = 0.045f))
                        .border(0.7.dp, ink.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "印刷装裱外壳（Print Frame）",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = ink
                            )
                            Text(
                                text = "自动套上铜版纸圆角边框与 EXT.01 等宽编号",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.5.sp,
                                color = subInk
                            )
                        }
                        Switch(
                            checked = printFrameEnabled,
                            onCheckedChange = { printFrameEnabled = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = spot),
                            modifier = Modifier.testTag("picker_print_frame_switch")
                        )
                    }
                    if (printFrameEnabled) {
                        HorizontalDivider(color = ink.copy(alpha = 0.10f), thickness = 0.6.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "轻度降饱和度（柔和融入纸面画风）",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = subInk,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = printFrameDesaturate,
                                onCheckedChange = { printFrameDesaturate = it },
                                colors = SwitchDefaults.colors(checkedTrackColor = spot),
                                modifier = Modifier.testTag("picker_print_desat_switch")
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 搜索框
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ink.copy(alpha = 0.06f))
                        .border(0.7.dp, ink.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Search, contentDescription = null, tint = subInk, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "搜索第三方应用或小组件名称...",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = subInk.copy(alpha = 0.68f)
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 11.5.sp, color = ink),
                            cursorBrush = SolidColor(spot),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (isLoadingProviders) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "SCANNING SYSTEM WIDGETS...",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = subInk
                        )
                    }
                } else if (filteredProviders.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.Widgets, contentDescription = null, tint = subInk, modifier = Modifier.size(26.dp))
                        Text(
                            text = "未找到可用的第三方小组件",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = subInk
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(
                            items = filteredProviders,
                            key = { "${it.packageName}/${it.className}" }
                        ) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ink.copy(alpha = 0.045f))
                                    .border(0.7.dp, ink.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                    .clickable {
                                        onSelectSystemProvider(entry, printFrameEnabled, printFrameDesaturate)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${entry.appLabel} · ${entry.widgetLabel}",
                                        fontFamily = SpaceGroteskFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp,
                                        color = ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${entry.minWidthDp}×${entry.minHeightDp}dp · 推荐 ${entry.recommendedSize.label}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.5.sp,
                                        color = subInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "[+ 绑定]",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    color = spot
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
