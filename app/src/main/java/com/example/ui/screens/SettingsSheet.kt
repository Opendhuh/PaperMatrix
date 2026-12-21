package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppIconStyle
import com.example.data.model.AutoLockTimeout
import com.example.data.model.BoardWorkspaceState
import com.example.data.model.DockSlotConfig
import com.example.data.model.LauncherPageConfig
import com.example.data.model.LauncherPreferences
import com.example.data.model.PrintThemeId
import com.example.data.model.PrivacyMaskStyle
import com.example.system.HomeLauncher
import com.example.system.HomeStatus
import com.example.system.LiveWeatherService
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import com.example.ui.theme.PrintThemeCatalog
import com.example.ui.theme.PrintThemePalette
import com.example.ui.theme.SpaceGroteskFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 桌面内嵌「半屏铜版纸抽屉（ModalBottomSheet）」：
 * 不跳转独立全屏页面，统一收拢：
 * [01] 4 套印刷纸色主题切换
 * [02] 活页页面管理（增删改、排序、指定按 Home 键回到的主屏页）
 * [03] 添加桌面组件（内置 4 款印刷组件 + Android 原生第三方小组件）
 * [04] 隐私遮蔽策略、牛皮纸图标风格与 Dock 4 槽位自定义
 * [05] 通知使用权与设为默认桌面状态引导
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsModalSheet(
    preferences: LauncherPreferences,
    workspace: BoardWorkspaceState,
    dockSlots: List<DockSlotConfig>,
    isNotificationAccessEnabled: Boolean,
    homeStatus: HomeStatus,
    onSelectTheme: (PrintThemeId) -> Unit,
    onAddGridBoardPage: (String) -> Unit,
    onRenamePage: (pageId: String, newTitle: String) -> Unit,
    onMovePage: (pageId: String, moveUp: Boolean) -> Unit,
    onDeletePage: (pageId: String) -> Unit,
    onSetDefaultHomePage: (pageId: String) -> Unit,
    onJumpToPage: (pageId: String) -> Unit,
    onOpenAddWidgetPanel: () -> Unit,
    onSelectPrivacyStyle: (PrivacyMaskStyle) -> Unit,
    onSelectAutoLockTimeout: (AutoLockTimeout) -> Unit,
    onToggleScreenOffLock: (Boolean) -> Unit,
    onSelectIconStyle: (AppIconStyle) -> Unit,
    onRequestEditDockSlot: (DockSlotConfig) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenDefaultHomeSettings: () -> Unit,
    onExportLog: () -> Unit,
    onClearMessages: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalPrintPalette.current
    val appContext = LocalContext.current.applicationContext
    val recentExit by produceState("读取中", appContext) {
        value = withContext(Dispatchers.IO) { HomeLauncher.recentAbnormalExit(appContext) }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val sheetBg = palette.coatedCardColors[0]
    val ink = palette.coatedCardInks[0]
    val subInk = palette.coatedCardSecondaryInks[0]
    val spot = palette.spotAccent
    val onSpot = palette.onSpotAccent

    var renamingPage by remember { mutableStateOf<LauncherPageConfig?>(null) }
    var showCreatePageDialog by remember { mutableStateOf(false) }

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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("settings_sheet_root")
        ) {
            // 标题头
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "PAPERMATRIX // DESK DRAWER",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        letterSpacing = 1.sp,
                        color = subInk
                    )
                    Text(
                        text = "铜版纸桌面工坊抽屉",
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        color = ink
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("settings_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭桌面抽屉",
                        tint = ink
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = ink.copy(alpha = 0.14f), thickness = 0.75.dp)
            Spacer(modifier = Modifier.height(14.dp))

            // [01] 四套印刷配色主题
            SectionLabel(index = "01", title = "纸色主题切换", ink = ink, spot = spot)
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrintThemeCatalog.allThemes.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { theme ->
                            ThemeSwatchCard(
                                theme = theme,
                                selected = preferences.themeId == theme.id,
                                ink = ink,
                                spot = spot,
                                onClick = { onSelectTheme(theme.id) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // [02] 活页页面管理（DIR / DECK / FILE + 自定义方格贴板页）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SectionLabel(index = "02", title = "活页页面管理", ink = ink, spot = spot)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(spot)
                        .clickable { showCreatePageDialog = true }
                        .testTag("drawer_add_grid_page_btn")
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, tint = onSpot, modifier = Modifier.size(13.dp))
                    Text(
                        text = "新增贴板页",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = onSpot
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "点亮房屋图标可指定任意一页为按 Home / 返回键回到的默认主屏页：",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.5.sp,
                color = subInk
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                workspace.pages.forEachIndexed { idx, page ->
                    val isHome = workspace.defaultHomePageId == page.id
                    val widgetCount = workspace.widgetsForPage(page.id).size
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isHome) spot.copy(alpha = 0.12f) else ink.copy(alpha = 0.045f))
                            .border(
                                width = if (isHome) 1.dp else 0.7.dp,
                                color = if (isHome) spot.copy(alpha = 0.6f) else ink.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                onJumpToPage(page.id)
                                onDismiss()
                            }
                            .testTag("drawer_page_row_${page.id}")
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isHome) spot else ink.copy(alpha = 0.10f))
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = page.shortTabLabel,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp,
                                    color = if (isHome) onSpot else ink
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = page.title,
                                    fontFamily = SpaceGroteskFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    color = ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        page.isBuiltIn && isHome -> "内置页 · 当前主屏页"
                                        page.isBuiltIn -> "内置活页"
                                        isHome -> "方格贴板 · $widgetCount 个组件 · 主屏"
                                        else -> "方格贴板 · $widgetCount 个组件"
                                    },
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 9.sp,
                                    color = if (isHome) spot else subInk
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 设为主屏页
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onSetDefaultHomePage(page.id) }
                                    .testTag("drawer_set_home_${page.id}")
                                    .padding(5.dp)
                            ) {
                                Icon(
                                    imageVector = if (isHome) Icons.Rounded.Home else Icons.Outlined.Home,
                                    contentDescription = "设为主屏页",
                                    tint = if (isHome) spot else subInk,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            if (idx > 0) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { onMovePage(page.id, true) }
                                        .testTag("drawer_move_up_${page.id}")
                                        .padding(5.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowUpward, contentDescription = "前移页面", tint = ink, modifier = Modifier.size(15.dp))
                                }
                            }
                            if (idx < workspace.pages.lastIndex) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { onMovePage(page.id, false) }
                                        .testTag("drawer_move_down_${page.id}")
                                        .padding(5.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowDownward, contentDescription = "后移页面", tint = ink, modifier = Modifier.size(15.dp))
                                }
                            }
                            if (!page.isBuiltIn) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { renamingPage = page }
                                        .testTag("drawer_rename_${page.id}")
                                        .padding(5.dp)
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = "重命名贴板页", tint = subInk, modifier = Modifier.size(15.dp))
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { onDeletePage(page.id) }
                                        .testTag("drawer_delete_${page.id}")
                                        .padding(5.dp)
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除贴板页", tint = spot, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // [03] 添加桌面组件入口
            SectionLabel(index = "03", title = "添加桌面组件（原创 4 款 & 原生小组件）", ink = ink, spot = spot)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(spot.copy(alpha = 0.12f))
                    .border(1.dp, spot.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .clickable {
                        onDismiss()
                        onOpenAddWidgetPanel()
                    }
                    .testTag("drawer_open_add_widget_btn")
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.Widgets, contentDescription = null, tint = spot, modifier = Modifier.size(22.dp))
                    Column {
                        Text(
                            text = "打开桌面组件面板",
                            fontFamily = SpaceGroteskFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = ink
                        )
                        Text(
                            text = "热敏小票 · 打孔/年度点阵 · ASCII 硬件仪 · 半调拍立得 · 第三方小组件",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            color = subInk
                        )
                    }
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "[+ 添加]",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    color = spot
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // [04] 隐私遮蔽、档案袋风格与底部 Dock 自定义
            SectionLabel(index = "04", title = "隐私遮蔽、图标风格与底部 Dock", ink = ink, spot = spot)
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PrivacyMaskStyle.entries.forEach { style ->
                    val active = preferences.privacyMaskStyle == style
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) spot.copy(alpha = 0.14f) else ink.copy(alpha = 0.05f))
                            .border(
                                width = if (active) 1.2.dp else 0.75.dp,
                                color = if (active) spot else ink.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectPrivacyStyle(style) }
                            .testTag("privacy_style_${style.name}")
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = style.label,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            color = ink
                        )
                        Text(
                            text = if (active) "● ${style.code}" else style.code,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = if (active) spot else subInk
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "无操作超时自动锁：",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.5.sp,
                color = subInk
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AutoLockTimeout.entries.forEach { timeout ->
                    val selected = preferences.autoLockTimeout == timeout
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) spot else ink.copy(alpha = 0.08f))
                            .clickable { onSelectAutoLockTimeout(timeout) }
                            .testTag("autolock_${timeout.name}")
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = timeout.label,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = if (selected) onSpot else ink
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ink.copy(alpha = 0.045f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "息屏自动锁定回执卡",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                        color = ink
                    )
                    Text(
                        text = "关闭屏幕后自动启用所选隐私遮蔽",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.5.sp,
                        color = subInk
                    )
                }
                Switch(
                    checked = preferences.screenOffAutoLock,
                    onCheckedChange = onToggleScreenOffLock,
                    colors = SwitchDefaults.colors(checkedTrackColor = spot),
                    modifier = Modifier.testTag("screen_off_lock_switch")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppIconStyle.entries.forEach { style ->
                    val selected = preferences.appIconStyle == style
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) spot.copy(alpha = 0.14f) else ink.copy(alpha = 0.05f))
                            .border(
                                width = if (selected) 1.2.dp else 0.75.dp,
                                color = if (selected) spot else ink.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectIconStyle(style) }
                            .testTag("icon_style_${style.name}")
                            .padding(10.dp)
                    ) {
                        Text(
                            text = style.label,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = ink
                        )
                        Text(
                            text = style.code,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            color = if (selected) spot else subInk
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "底部 4 槽位 Dock 快捷换绑（单击系统设置已还原为手机设置）：",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = subInk
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                dockSlots.forEach { slot ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(ink.copy(alpha = 0.055f))
                            .border(0.7.dp, ink.copy(alpha = 0.18f), RoundedCornerShape(9.dp))
                            .clickable {
                                onDismiss()
                                onRequestEditDockSlot(slot)
                            }
                            .testTag("drawer_dock_slot_${slot.slotIndex}")
                            .padding(horizontal = 6.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "#${slot.slotIndex + 1} ${slot.label}",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.5.sp,
                            color = ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // [05] 系统通知使用权与默认桌面引导
            SectionLabel(index = "05", title = "通知权限与设为默认桌面引导", ink = ink, spot = spot)
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SystemGuideRow(
                    icon = Icons.Outlined.NotificationsActive,
                    title = "系统通知使用权（QQ/微信回执 & 媒体控制）",
                    statusEnabled = isNotificationAccessEnabled,
                    actionLabel = if (isNotificationAccessEnabled) "管理权限" else "去开启",
                    ink = ink,
                    subInk = subInk,
                    spot = spot,
                    onSpot = onSpot,
                    onClick = onOpenNotificationSettings,
                    testTag = "guide_notification_access"
                )
                SystemGuideRow(
                    icon = Icons.Outlined.Home,
                    title = "设为系统默认主屏幕（CATEGORY_HOME）",
                    statusEnabled = homeStatus.isDefault,
                    actionLabel = if (homeStatus.isDefault) "管理默认桌面" else "设为默认",
                    ink = ink,
                    subInk = subInk,
                    spot = spot,
                    onSpot = onSpot,
                    onClick = onOpenDefaultHomeSettings,
                    testTag = "guide_default_home"
                )
                val role = when (homeStatus.roleHeld) {
                    true -> "已授予纸阵"
                    false -> "未授予纸阵"
                    null -> "本机未提供角色查询"
                }
                val lastHome = if (homeStatus.lastHomeMillis > 0L) {
                    android.text.format.DateFormat.format("MM-dd HH:mm:ss", homeStatus.lastHomeMillis)
                } else "尚无记录"
                Text(
                    text = "系统桌面角色：$role\nHome 解析包名：${homeStatus.resolvedPackage ?: "未解析"}\n纸阵最近收到 Home：$lastHome\n纸阵近期异常退出：$recentExit",
                    color = subInk,
                    fontSize = 12.sp
                )
                JournalControls(onExportLog)
            }

            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ink.copy(alpha = 0.06f))
                    .border(0.75.dp, ink.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                    .clickable(onClick = onClearMessages)
                    .testTag("settings_clear_msg_btn")
                    .padding(vertical = 10.dp, horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "清空本地通知回执缓存",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = ink
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ink.copy(alpha = 0.04f))
                    .border(0.7.dp, ink.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "DATA & PRIVACY // 定位与数据隔离说明",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    color = spot
                )
                Text(
                    text = LiveWeatherService.PRIVACY_DISCLOSURE_SUMMARY,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.5.sp,
                    lineHeight = 14.sp,
                    color = subInk
                )
                Text(
                    text = "QQ / 微信通知回执与已发回复记录独立存于非备份数据库（papermatrix_chat_cache.db），已在新旧 Android 备份与换机迁移规则中排除。",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.5.sp,
                    lineHeight = 14.sp,
                    color = subInk
                )
            }
        }
    }

    if (showCreatePageDialog) {
        val nextNum = workspace.pages.count { !it.isBuiltIn } + 1
        PageTitleInputDialog(
            dialogTitle = "新增方格贴板页",
            initialValue = "方格贴板 ${nextNum.toString().padStart(2, '0')}",
            confirmLabel = "创建",
            onConfirm = { name ->
                onAddGridBoardPage(name)
                showCreatePageDialog = false
            },
            onDismiss = { showCreatePageDialog = false }
        )
    }

    renamingPage?.let { target ->
        PageTitleInputDialog(
            dialogTitle = "重命名方格贴板页",
            initialValue = target.title,
            confirmLabel = "保存",
            onConfirm = { name ->
                onRenamePage(target.id, name)
                renamingPage = null
            },
            onDismiss = { renamingPage = null }
        )
    }
}

@Composable
private fun PageTitleInputDialog(
    dialogTitle: String,
    initialValue: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        title = {
            Text(
                text = dialogTitle,
                fontFamily = SpaceGroteskFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = scheme.onSurface
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(16) },
                label = { Text("页面名称", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val trimmed = text.trim()
                if (trimmed.isNotEmpty()) onConfirm(trimmed)
            }) {
                Text(confirmLabel, fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = scheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontFamily = JetBrainsMonoFamily, color = scheme.onSurface)
            }
        }
    )
}

@Composable
private fun SectionLabel(index: String, title: String, ink: Color, spot: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "[$index]",
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = spot
        )
        Text(
            text = title,
            fontFamily = SpaceGroteskFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.5.sp,
            color = ink
        )
    }
}

@Composable
private fun ThemeSwatchCard(
    theme: PrintThemePalette,
    selected: Boolean,
    ink: Color,
    spot: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) spot.copy(alpha = 0.14f) else ink.copy(alpha = 0.045f))
            .border(
                width = if (selected) 1.5.dp else 0.75.dp,
                color = if (selected) spot else ink.copy(alpha = 0.18f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .testTag("theme_swatch_${theme.id.name}")
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            theme.coatedCardColors.forEach { c ->
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(c)
                        .border(0.6.dp, ink.copy(alpha = 0.25f), CircleShape)
                )
            }
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(theme.spotAccent)
            )
            Spacer(modifier = Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(theme.kraftFolderColors.first())
                    .border(0.6.dp, ink.copy(alpha = 0.25f), RoundedCornerShape(3.dp))
            )
        }
        Text(
            text = theme.displayName,
            fontFamily = SpaceGroteskFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 12.5.sp,
            color = ink
        )
    }
}

@Composable
private fun SystemGuideRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    statusEnabled: Boolean,
    actionLabel: String,
    ink: Color,
    subInk: Color,
    spot: Color,
    onSpot: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ink.copy(alpha = 0.05f))
            .border(0.75.dp, ink.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(imageVector = icon, contentDescription = title, tint = ink, modifier = Modifier.size(20.dp))
            Column {
                Text(
                    text = title,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = ink
                )
                Text(
                    text = if (statusEnabled) "状态：● 已启用" else "状态：○ 未开启",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.5.sp,
                    color = if (statusEnabled) spot else subInk
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (statusEnabled) ink.copy(alpha = 0.10f) else spot)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(
                text = actionLabel,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.5.sp,
                color = if (statusEnabled) ink else onSpot
            )
        }
    }
}
