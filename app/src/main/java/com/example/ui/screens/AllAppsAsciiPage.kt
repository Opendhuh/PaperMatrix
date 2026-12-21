package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.InstalledAppInfo
import com.example.data.model.KraftFolderUiModel
import com.example.ui.components.UnreadSpotBadge
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import com.example.ui.theme.SpaceGroteskFamily
import kotlinx.coroutines.launch

private val ALPHABET_INDEX = (('A'..'Z').toList() + '#')

/**
 * 左滑页：全部应用 ASCII 总目录。
 *
 * 读取系统全部可启动应用，以干净的等宽 ASCII 目录清单呈现：
 * - 顶部即时搜索栏（支持应用名、ASCII 缩写与包名过滤）
 * - 右侧可点击与滑动定位的 A–Z 字母索引条与浮标印章
 * - 长按任意应用可快速归档至任意牛皮纸档案袋、固定至首屏 Dock 或查看应用详情
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AllAppsAsciiPage(
    apps: List<InstalledAppInfo>,
    searchQuery: String,
    kraftFolders: List<KraftFolderUiModel>,
    onSearchQueryChange: (String) -> Unit,
    onLaunchApp: (InstalledAppInfo) -> Unit,
    onArchiveAppToFolder: (folderId: Int, app: InstalledAppInfo) -> Unit,
    onPinAppToDock: (slotIndex: Int, app: InstalledAppInfo) -> Unit,
    onOpenAppInfo: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalPrintPalette.current
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var activeIndexChar by remember { mutableStateOf<Char?>(null) }
    var actionTargetApp by remember { mutableStateOf<InstalledAppInfo?>(null) }

    // 预计算每个首字母在当前过滤列表中的首次出现下标
    val firstIndexByChar = remember(apps) {
        buildMap {
            apps.forEachIndexed { idx, app ->
                if (!containsKey(app.indexLetter)) {
                    put(app.indexLetter, idx)
                }
            }
        }
    }

    fun jumpToLetter(letter: Char) {
        activeIndexChar = letter
        val targetIndex = firstIndexByChar[letter] ?: return
        coroutineScope.launch {
            listState.scrollToItem(targetIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        // 顶部等宽 ASCII 即时搜索栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(scheme.surface.copy(alpha = 0.96f))
                .border(0.85.dp, scheme.outline, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = "搜索应用",
                tint = scheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (searchQuery.isEmpty()) {
                    Text(
                        text = "DIR > 检索应用名称 / 包名 (${apps.size})",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 13.sp,
                        color = scheme.onSurface
                    ),
                    cursorBrush = SolidColor(scheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .testTag("all_apps_search_input")
                )
            }
            if (searchQuery.isNotEmpty()) {
                IconButton(
                    onClick = { onSearchQueryChange("") },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "清空搜索",
                        tint = scheme.onSurface,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 主目录铜版纸清单 + 右侧 A-Z 索引条
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(scheme.surface.copy(alpha = 0.96f))
                .border(0.85.dp, scheme.outline, RoundedCornerShape(24.dp))
        ) {
            val ink = scheme.onSurface
            val subInk = scheme.onSurfaceVariant
            val spot = scheme.primary
            val onSpot = scheme.onPrimary

            Row(modifier = Modifier.fillMaxSize()) {
                // 左侧 ASCII 应用列表
                if (apps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "NO MATCHING ENTRIES // 未找到匹配应用",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.5.sp,
                            color = subInk
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("all_apps_ascii_list"),
                        contentPadding = PaddingValues(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 18.dp)
                    ) {
                        itemsIndexed(apps, key = { _, item -> item.packageName }) { index, app ->
                            val showSectionHeader = index == 0 || apps[index - 1].indexLetter != app.indexLetter
                            if (showSectionHeader) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = if (index == 0) 2.dp else 12.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "[${app.indexLetter}]",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        color = spot
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    HorizontalDivider(
                                        modifier = Modifier.weight(1f),
                                        color = ink.copy(alpha = 0.14f),
                                        thickness = 0.75.dp
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .combinedClickable(
                                        onClick = { onLaunchApp(app) },
                                        onLongClick = { actionTargetApp = app }
                                    )
                                    .testTag("ascii_app_row_${app.packageName}")
                                    .padding(horizontal = 6.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = String.format("%02d", index + 1),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                        color = subInk.copy(alpha = 0.65f)
                                    )
                                    Text(
                                        text = app.label,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.5.sp,
                                        color = ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (app.unreadCount > 0) {
                                        UnreadSpotBadge(
                                            unreadCount = app.unreadCount,
                                            spotColor = spot,
                                            inkOnSpot = onSpot
                                        )
                                    }
                                    Text(
                                        text = "${app.asciiCode} ->",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.5.sp,
                                        color = subInk.copy(alpha = 0.72f)
                                    )
                                }
                            }
                        }
                    }
                }

                // 右侧 A–Z 交互式字母索引条
                var railHeightPx by remember { mutableStateOf(1) }
                Column(
                    modifier = Modifier
                        .width(26.dp)
                        .fillMaxHeight()
                        .padding(vertical = 8.dp, horizontal = 2.dp)
                        .onSizeChanged { railHeightPx = it.height.coerceAtLeast(1) }
                        .pointerInput(apps) {
                            detectVerticalDragGestures(
                                onDragEnd = { activeIndexChar = null },
                                onDragCancel = { activeIndexChar = null },
                                onVerticalDrag = { change, _ ->
                                    val ratio = (change.position.y / railHeightPx.toFloat()).coerceIn(0f, 0.999f)
                                    val idx = (ratio * ALPHABET_INDEX.size).toInt().coerceIn(0, ALPHABET_INDEX.lastIndex)
                                    jumpToLetter(ALPHABET_INDEX[idx])
                                }
                            )
                        }
                        .testTag("az_index_rail"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    ALPHABET_INDEX.forEach { letter ->
                        val hasEntries = letter in firstIndexByChar
                        val isActive = activeIndexChar == letter
                        Text(
                            text = letter.toString(),
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = if (isActive || hasEntries) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 9.sp,
                            color = when {
                                isActive -> spot
                                hasEntries -> ink
                                else -> subInk.copy(alpha = 0.30f)
                            },
                            modifier = Modifier
                                .clickable(enabled = hasEntries) {
                                    jumpToLetter(letter)
                                    activeIndexChar = null
                                }
                                .padding(horizontal = 3.dp)
                        )
                    }
                }
            }

            // 拖动索引条时的中央印刷印章浮标
            activeIndexChar?.let { ch ->
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(64.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(spot)
                        .border(1.dp, onSpot.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ch.toString(),
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 30.sp,
                        color = onSpot
                    )
                }
            }
        }
    }

    // 长按应用：快速归档至牛皮纸档案袋 / 固定到 Dock / 应用详情
    actionTargetApp?.let { app ->
        AppArchiveActionDialog(
            app = app,
            folders = kraftFolders,
            onArchiveToFolder = { folderId ->
                onArchiveAppToFolder(folderId, app)
                actionTargetApp = null
            },
            onPinToDock = { slot ->
                onPinAppToDock(slot, app)
                actionTargetApp = null
            },
            onOpenAppInfo = {
                onOpenAppInfo(app.packageName)
                actionTargetApp = null
            },
            onDismiss = { actionTargetApp = null }
        )
    }
}

@Composable
private fun AppArchiveActionDialog(
    app: InstalledAppInfo,
    folders: List<KraftFolderUiModel>,
    onArchiveToFolder: (Int) -> Unit,
    onPinToDock: (Int) -> Unit,
    onOpenAppInfo: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalPrintPalette.current
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.onSurface
    val subInk = scheme.onSurfaceVariant

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        titleContentColor = ink,
        textContentColor = ink,
        title = {
            Column {
                Text(
                    text = app.label,
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Text(
                    text = app.packageName,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = subInk
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "快速归档至牛皮纸档案袋：",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = subInk
                )
                folders.forEach { folder ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.kraftSurfaceAt((folder.id - 1).coerceIn(0, 2)).copy(alpha = 0.45f))
                            .border(0.75.dp, ink.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                            .clickable { onArchiveToFolder(folder.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${folder.serialCode} // ${folder.title}",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = ink
                        )
                        Text(
                            text = "+ 归档",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = palette.spotAccent
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "固定至首屏底部 Dock 槽位：",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = subInk
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (0..3).forEach { slot ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ink.copy(alpha = 0.08f))
                                .clickable { onPinToDock(slot) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "D${slot + 1}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = ink
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onOpenAppInfo) {
                Text("应用详情", fontFamily = JetBrainsMonoFamily, color = subInk)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", fontFamily = JetBrainsMonoFamily, color = palette.spotAccent)
            }
        }
    )
}
