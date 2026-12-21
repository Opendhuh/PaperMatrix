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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppIconStyle
import com.example.data.model.InstalledAppInfo
import com.example.data.model.KraftFolderUiModel
import com.example.system.AppInventoryManager
import com.example.ui.components.MonochromeDotMatrixAppIcon
import com.example.ui.components.SteppedThreeCardDeck
import com.example.ui.components.UnreadSpotBadge
import com.example.ui.components.kraftArchiveFolder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import com.example.ui.theme.SpaceGroteskFamily

/**
 * 右滑页：牛皮纸档案袋整理套件。
 *
 * 延续三层纵向阶梯堆叠与斜向纸影，材质切换为带纤维颗粒、凸耳标签与封口压线的哑光牛皮纸：
 * - 默认 NO.01 // 社交通讯、NO.02 // 影音游戏、NO.03 // 效率工具，支持重命名与增删本机 App。
 * - 顶层展开态：支持在「第三方图标实时单色点阵化」与「纯 ASCII 等宽标签」之间实时切换。
 * - 堆叠露边态：袋口显示分类印章 + 前 3 个常用 App 快捷入口，不抽出即可直接点开启动。
 */
@Composable
fun KraftArchivePage(
    folders: List<KraftFolderUiModel>,
    deckOrder: List<Int>,
    iconStyle: AppIconStyle,
    installedApps: List<InstalledAppInfo>,
    inventoryManager: AppInventoryManager,
    onBringFolderToFront: (Int) -> Unit,
    onCycleDeck: (Boolean) -> Unit,
    onToggleIconStyle: () -> Unit,
    onLaunchApp: (InstalledAppInfo) -> Unit,
    onRenameFolder: (Int, String) -> Unit,
    onAddAppToFolder: (Int, String, String?) -> Unit,
    onRemoveAppFromFolder: (Int, String) -> Unit,
    onLongPressBlank: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalPrintPalette.current
    val folderById = remember(folders) { folders.associateBy { it.id } }
    val validOrder = remember(deckOrder, folderById) {
        deckOrder.filter { it in folderById }.ifEmpty { folders.map { it.id } }
    }

    var renamingFolder by remember { mutableStateOf<KraftFolderUiModel?>(null) }
    var managingFolder by remember { mutableStateOf<KraftFolderUiModel?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { onLongPressBlank() })
            }
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        // 顶部档案工具条：风格一键切换
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "ARCHIVE SUITE // 3 KRAFT FOLDERS",
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp,
                color = palette.globalSecondaryInk
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.dockSurface.copy(alpha = 0.85f))
                    .border(0.8.dp, palette.hairline, RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleIconStyle)
                    .testTag("kraft_icon_style_toggle")
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "样式: ${iconStyle.label} ⇄",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    color = palette.globalInk
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (validOrder.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "正在初始化牛皮纸档案袋…",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 12.sp,
                    color = palette.globalSecondaryInk
                )
            }
        } else {
            SteppedThreeCardDeck(
                orderedIds = validOrder,
                onBringToFront = onBringFolderToFront,
                onCycleDeck = onCycleDeck,
                backTiltDeg = -1.1f,
                midTiltDeg = 0.95f,
                backShiftX = (-3.5).dp,
                midShiftX = 3.dp,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) { folderId, stackRank, isFront, peekHeight, onPullToFront ->
                val folder = folderById[folderId] ?: return@SteppedThreeCardDeck
                val slotIdx = (folder.id - 1).coerceIn(0, 2)
                val kraftColor = palette.kraftSurfaceAt(slotIdx)
                val depthShadow = when (stackRank) {
                    0 -> 0.65f
                    1 -> 0.95f
                    else -> 1.35f
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .kraftArchiveFolder(
                            folderColor = kraftColor,
                            palette = palette,
                            tabSlotIndex = slotIdx,
                            shadowElevationDepth = depthShadow,
                            fiberSeed = 53 + slotIdx * 29
                        )
                ) {
                    KraftFolderCardContent(
                        folder = folder,
                        slotIdx = slotIdx,
                        isFront = isFront,
                        peekHeight = peekHeight,
                        iconStyle = iconStyle,
                        inventoryManager = inventoryManager,
                        onPullToFront = onPullToFront,
                        onLaunchApp = onLaunchApp,
                        onOpenRename = { renamingFolder = folder },
                        onOpenManage = { managingFolder = folder },
                        onRemoveApp = { pkg -> onRemoveAppFromFolder(folder.id, pkg) }
                    )
                }
            }
        }
    }

    // 重命名档案袋弹窗
    renamingFolder?.let { folder ->
        RenameFolderDialog(
            folder = folder,
            onConfirm = { newTitle ->
                onRenameFolder(folder.id, newTitle)
                renamingFolder = null
            },
            onDismiss = { renamingFolder = null }
        )
    }

    // 增删袋内本机 App 弹窗
    managingFolder?.let { folder ->
        val latestFolder = folderById[folder.id] ?: folder
        ManageFolderAppsDialog(
            folder = latestFolder,
            installedApps = installedApps,
            onToggleApp = { app, isCurrentlyIn ->
                if (isCurrentlyIn) {
                    onRemoveAppFromFolder(latestFolder.id, app.packageName)
                } else {
                    onAddAppToFolder(latestFolder.id, app.packageName, null)
                }
            },
            onDismiss = { managingFolder = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KraftFolderCardContent(
    folder: KraftFolderUiModel,
    slotIdx: Int,
    isFront: Boolean,
    peekHeight: Dp,
    iconStyle: AppIconStyle,
    inventoryManager: AppInventoryManager,
    onPullToFront: () -> Unit,
    onLaunchApp: (InstalledAppInfo) -> Unit,
    onOpenRename: () -> Unit,
    onOpenManage: () -> Unit,
    onRemoveApp: (String) -> Unit
) {
    val palette = LocalPrintPalette.current
    val ink = palette.kraftInk
    val subInk = palette.kraftSecondaryInk
    val spot = palette.spotAccent
    val onSpot = palette.onSpotAccent

    Column(modifier = Modifier.fillMaxSize()) {
        // 顶部凸耳标签行（显示印章编号，按 slotIdx 左/中/右错位对齐）
        val tabAlignment = when (slotIdx) {
            0 -> Alignment.CenterStart
            1 -> Alignment.Center
            else -> Alignment.CenterEnd
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .clickable(onClick = onPullToFront)
                .padding(horizontal = 24.dp),
            contentAlignment = tabAlignment
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = "${folder.serialCode} // ${folder.title}",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (folder.totalUnread > 0) {
                    UnreadSpotBadge(
                        unreadCount = folder.totalUnread,
                        spotColor = spot,
                        inkOnSpot = onSpot,
                        compactDotOnly = folder.totalUnread == 1
                    )
                }
            }
        }

        if (!isFront) {
            // 堆叠露边态：袋口显示分类印章 + 该袋前 3 个常用 App 快捷入口（不抽出即可直接点开）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((peekHeight - 26.dp).coerceAtLeast(50.dp))
                    .clickable(onClick = onPullToFront)
                    .testTag("kraft_folder_peek_${folder.id}")
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.width(88.dp)) {
                    Text(
                        text = folder.title,
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${folder.apps.size} APPS",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.5.sp,
                        color = subInk
                    )
                }

                // 前 3 个常用 App 直接点击启动
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    folder.apps.take(3).forEach { app ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(ink.copy(alpha = 0.10f))
                                .border(0.75.dp, ink.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                .clickable { onLaunchApp(app) }
                                .testTag("kraft_peek_app_${folder.id}_${app.packageName}")
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = app.label.take(4),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    color = ink,
                                    maxLines = 1
                                )
                                if (app.unreadCount > 0) {
                                    UnreadSpotBadge(
                                        unreadCount = app.unreadCount,
                                        spotColor = spot,
                                        inkOnSpot = onSpot,
                                        compactDotOnly = true
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // 顶层展开态：封口印章头部 + 重命名/增删管理 + 全部袋内 App（支持点阵图标 / 纯 ASCII 标签切换）
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "${folder.serialCode} // ARCHIVE DOSSIER",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = subInk
                    )
                    Text(
                        text = folder.title,
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        color = ink
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KraftActionButton(
                        icon = Icons.Outlined.Edit,
                        label = "改名",
                        ink = ink,
                        onClick = onOpenRename,
                        testTag = "kraft_rename_btn_${folder.id}"
                    )
                    KraftActionButton(
                        icon = Icons.Outlined.Add,
                        label = "管理",
                        ink = ink,
                        onClick = onOpenManage,
                        testTag = "kraft_manage_btn_${folder.id}"
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 18.dp),
                color = ink.copy(alpha = 0.18f),
                thickness = 0.75.dp
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (folder.apps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "档案袋为空 · 点击右上角 [+ 管理] 归档本机应用",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.5.sp,
                        color = subInk,
                        textAlign = TextAlign.Center
                    )
                }
            } else if (iconStyle == AppIconStyle.MONOCHROME_DOT_MATRIX) {
                // 模式 A：第三方图标实时单色点阵化网格
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("kraft_folder_grid_${folder.id}"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(folder.apps, key = { it.packageName }) { app ->
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .combinedClickable(
                                    onClick = { onLaunchApp(app) },
                                    onLongClick = { onRemoveApp(app.packageName) }
                                )
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            MonochromeDotMatrixAppIcon(
                                packageName = app.packageName,
                                inventoryManager = inventoryManager,
                                inkColor = ink,
                                spotColor = spot,
                                unreadCount = app.unreadCount,
                                size = 46.dp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = app.label,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                // 模式 B：纯 ASCII 等宽标签矩阵
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("kraft_folder_ascii_${folder.id}"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(folder.apps, key = { it.packageName }) { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ink.copy(alpha = 0.08f))
                                .border(0.8.dp, ink.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                .combinedClickable(
                                    onClick = { onLaunchApp(app) },
                                    onLongClick = { onRemoveApp(app.packageName) }
                                )
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "[${app.asciiCode}]",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.5.sp,
                                    color = subInk
                                )
                                Text(
                                    text = app.label,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 12.sp,
                                    color = ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (app.unreadCount > 0) {
                                UnreadSpotBadge(
                                    unreadCount = app.unreadCount,
                                    spotColor = spot,
                                    inkOnSpot = onSpot,
                                    compactDotOnly = false
                                )
                            }
                        }
                    }
                }
            }

            // 袋底提示脚标
            Text(
                text = "长按应用移出本袋 · 共归档 ${folder.apps.size} 项",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.5.sp,
                color = subInk.copy(alpha = 0.8f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun KraftActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    ink: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ink.copy(alpha = 0.10f))
            .border(0.75.dp, ink.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = ink, modifier = Modifier.size(14.dp))
        Text(
            text = label,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp,
            color = ink
        )
    }
}

@Composable
private fun RenameFolderDialog(
    folder: KraftFolderUiModel,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var text by remember(folder.title) { mutableStateOf(folder.title) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        titleContentColor = scheme.onSurface,
        textContentColor = scheme.onSurface,
        title = {
            Text(
                text = "重命名 ${folder.serialCode}",
                fontFamily = SpaceGroteskFamily,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 16) text = it },
                singleLine = true,
                label = { Text("档案袋印章标题", fontFamily = JetBrainsMonoFamily) }
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontFamily = JetBrainsMonoFamily, color = scheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) {
                Text("确认", fontFamily = JetBrainsMonoFamily, color = scheme.primary)
            }
        }
    )
}

@Composable
private fun ManageFolderAppsDialog(
    folder: KraftFolderUiModel,
    installedApps: List<InstalledAppInfo>,
    onToggleApp: (InstalledAppInfo, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val existingPackages = remember(folder.apps) { folder.apps.map { it.packageName }.toSet() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        titleContentColor = scheme.onSurface,
        textContentColor = scheme.onSurface,
        title = {
            Text(
                text = "管理 ${folder.serialCode} // ${folder.title}",
                fontFamily = SpaceGroteskFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier.height(340.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(installedApps, key = { it.packageName }) { app ->
                    val checked = app.packageName in existingPackages
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onToggleApp(app, checked) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { onToggleApp(app, checked) }
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.label,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.5.sp,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = app.packageName,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.5.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (checked) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = "已归档",
                                tint = scheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成", fontFamily = JetBrainsMonoFamily, color = scheme.primary)
            }
        }
    )
}
