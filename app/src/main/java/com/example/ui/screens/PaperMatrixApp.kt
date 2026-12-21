package com.example.ui.screens

import com.example.runJournal
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.BoardWorkspaceState
import com.example.data.model.DockSlotConfig
import com.example.data.model.LauncherPageConfig
import com.example.data.model.LauncherPageType
import com.example.system.BoardWorkspaceLoadState
import com.example.system.ColdStartHomePageAligner
import com.example.system.InstalledWidgetProviderEntry
import com.example.system.NotificationBridge
import com.example.system.rememberPaperTiltState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import com.example.ui.theme.PaperMatrixTheme
import com.example.viewmodel.LauncherViewModel
import kotlinx.coroutines.launch

/** 桌面顶层返回键分派结果（纯函数可单测，确保绝不退回系统原厂桌面） */
enum class LauncherBackAction {
    CLOSE_OVERLAY,
    EXIT_EDIT_MODE,
    SCROLL_TO_HOME,
    CONSUME_NOOP
}

fun resolveLauncherBackAction(
    hasOpenOverlay: Boolean,
    isEditMode: Boolean,
    currentPageIndex: Int,
    defaultHomePageIndex: Int
): LauncherBackAction = when {
    hasOpenOverlay -> LauncherBackAction.CLOSE_OVERLAY
    isEditMode -> LauncherBackAction.EXIT_EDIT_MODE
    currentPageIndex != defaultHomePageIndex -> LauncherBackAction.SCROLL_TO_HOME
    else -> LauncherBackAction.CONSUME_NOOP
}

private data class AddWidgetTarget(
    val pageId: String,
    val pageTitle: String
)

/**
 * 纸阵桌面（PaperMatrix）根页面容器：
 * - 冷启动严格等待 DataStore 活页配置就绪后再构造 Pager 初始页，确保设定的 FILE 或自定义贴板主页一步直达、绝不误停 DECK；
 * - 所有外部 ActivityResult 启动器与待办目标均委托 [rememberPaperMatrixExternalResultController] 在顶层无条件注册并持久化，
 *   支持 Activity 重建恢复、提交前复核绑定提供方与目标贴板存在性、以及无保存状态可恢复时的残留清理与重试提示；
 * - 顶层常驻 `BackHandler(enabled = true)` 拦截系统返回事件，彻底杜绝多按返回键退出至原厂桌面。
 */
@Composable
fun PaperMatrixApp(viewModel: LauncherViewModel, onOpenHomeSelection: () -> Unit, onExportLog: () -> Unit) {
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val workspaceLoadState by viewModel.boardWorkspaceLoadState.collectAsStateWithLifecycle()
    var pendingJumpPageId by rememberSaveable { mutableStateOf<String?>(null) }

    val externalResults = rememberPaperMatrixExternalResultController(
        onImportPolaroidPhoto = viewModel::importPolaroidPhoto,
        onImportMusicCover = viewModel::importCustomMusicCover,
        onCheckWidgetBinding = viewModel.appWidgetManager::getBoundProviderIdentity,
        onVerifyTargetBoardExists = viewModel::verifyTargetBoardExists,
        onCreateConfigureIntent = { appWidgetId ->
            viewModel.appWidgetManager.getAppWidgetInfo(appWidgetId)?.let { info ->
                viewModel.appWidgetManager.createConfigureIntent(appWidgetId, info)
            }
        },
        onIsConfigurationRequired = { appWidgetId ->
            viewModel.appWidgetManager.getAppWidgetInfo(appWidgetId)?.let { info ->
                viewModel.appWidgetManager.isConfigurationRequired(info)
            } ?: true
        },
        onCommitSystemWidget = viewModel::addSystemAppWidgetFromPayload,
        onDeleteAppWidgetId = viewModel.appWidgetManager::deleteAppWidgetId,
        onScheduleJumpPage = { pendingJumpPageId = it },
        onNotifyUser = viewModel::notifyUser,
        onAllocateAppWidgetId = viewModel.appWidgetManager::allocateAppWidgetId,
        onBindIfAllowed = { appWidgetId, entry ->
            viewModel.appWidgetManager.bindIfAllowed(appWidgetId, entry.providerInfo)
        },
        onCreateBindIntent = { appWidgetId, entry ->
            viewModel.appWidgetManager.createBindIntent(appWidgetId, entry.providerInfo)
        },
        onGetWidgetCommitSnapshot = viewModel::getWidgetCommitSnapshot
    )

    PaperMatrixTheme(themeId = preferences.themeId) {
        when (val loadState = workspaceLoadState) {
            is BoardWorkspaceLoadState.Loading -> {
                // 冷启动等待 DataStore 完成首次活页读取，同时常驻拦截返回键防止误退原厂桌面
                BackHandler(enabled = true) { /* 等待活页就绪，绝不退出桌面 */ }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                )
            }

            is BoardWorkspaceLoadState.Ready -> {
                PaperMatrixWorkspaceContent(
                    viewModel = viewModel,
                    workspace = loadState.workspace,
                    onOpenHomeSelection = onOpenHomeSelection,
                    onExportLog = onExportLog,
                    pendingJumpPageId = pendingJumpPageId,
                    onConsumePendingJump = { pendingJumpPageId = null },
                    onScheduleJumpPage = { pendingJumpPageId = it },
                    onPickMusicCover = externalResults::launchMusicCoverPicker,
                    onPickPolaroidPhoto = externalResults::launchPolaroidPicker,
                    onBeginBindSystemWidget = externalResults::beginBindSystemWidget
                )
            }
        }
    }
}

@Composable
private fun PaperMatrixWorkspaceContent(
    viewModel: LauncherViewModel,
    workspace: BoardWorkspaceState,
    onOpenHomeSelection: () -> Unit,
    onExportLog: () -> Unit,
    pendingJumpPageId: String?,
    onConsumePendingJump: () -> Unit,
    onScheduleJumpPage: (String) -> Unit,
    onPickMusicCover: () -> Unit,
    onPickPolaroidPhoto: (String) -> Unit,
    onBeginBindSystemWidget: (String, InstalledWidgetProviderEntry, Boolean, Boolean) -> Unit
) {
    val context = LocalContext.current
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val systemProviders by viewModel.systemWidgetProviders.collectAsStateWithLifecycle()
    val isLoadingProviders by viewModel.isLoadingWidgetProviders.collectAsStateWithLifecycle()
    val polaroidPhotoVersion by viewModel.polaroidPhotoVersion.collectAsStateWithLifecycle()
    val homeKeyTrigger by viewModel.homeKeyTrigger.collectAsStateWithLifecycle()

    val homeDeckOrder by viewModel.homeDeckOrder.collectAsStateWithLifecycle()
    val kraftDeckOrder by viewModel.kraftDeckOrder.collectAsStateWithLifecycle()
    val currentTimeMillis by viewModel.currentTimeMillis.collectAsStateWithLifecycle()
    val weatherCity by viewModel.selectedWeatherCity.collectAsStateWithLifecycle()
    val isRefreshingWeather by viewModel.isRefreshingWeather.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val isMessagesLocked by viewModel.isMessagesLocked.collectAsStateWithLifecycle()
    val quickReplyState by viewModel.quickReplyState.collectAsStateWithLifecycle()
    val musicState by viewModel.musicState.collectAsStateWithLifecycle()
    val customMusicCover by viewModel.customMusicCover.collectAsStateWithLifecycle()
    val customCoverVersion by viewModel.customCoverVersion.collectAsStateWithLifecycle()
    val dockSlots by viewModel.dockSlots.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val filteredApps by viewModel.filteredApps.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val kraftFolders by viewModel.kraftFolders.collectAsStateWithLifecycle()
    val isNotifEnabled by viewModel.isNotificationAccessEnabled.collectAsStateWithLifecycle()
    val homeStatus by viewModel.homeStatus.collectAsStateWithLifecycle()
    val toastBanner by viewModel.toastBanner.collectAsStateWithLifecycle()

    val pages = workspace.pages.ifEmpty { BoardWorkspaceState.defaultPages() }
    val homeIndex = workspace.homePageIndex().coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val coldStartAligner = remember { ColdStartHomePageAligner() }
    val initialAlignedPage = remember {
        coldStartAligner.resolveInitialHomeIndex(BoardWorkspaceLoadState.Ready(workspace)) ?: homeIndex
    }

    val tiltState by rememberPaperTiltState()
    val pagerState = rememberPagerState(initialPage = initialAlignedPage, pageCount = { pages.size })
    val coroutineScope = rememberCoroutineScope()

    var showSettingsDrawer by remember { mutableStateOf(false) }
    var addWidgetTarget by remember { mutableStateOf<AddWidgetTarget?>(null) }
    var editingDockSlot by remember { mutableStateOf<DockSlotConfig?>(null) }
    var isGridEditMode by remember { mutableStateOf(false) }

    // 新增活页或授权小组件返回后等待 pages 更新完成再平滑滚动至目标页
    LaunchedEffect(pages, pendingJumpPageId) {
        val targetId = pendingJumpPageId ?: return@LaunchedEffect
        val idx = pages.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            onConsumePendingJump()
            pagerState.animateScrollToPage(idx)
        }
    }

    // 离开方格贴板页时自动退出组件编辑态
    LaunchedEffect(pagerState.currentPage, pages) {
        val activePage = pages.getOrNull(pagerState.currentPage)
        if (activePage?.type != LauncherPageType.GRID_BOARD && isGridEditMode) {
            isGridEditMode = false
        }
    }

    // 响应 singleTask 下按下系统 Home 键：收起所有浮层并平滑回到用户指定的默认主屏页
    LaunchedEffect(homeKeyTrigger) {
        if (homeKeyTrigger > 0L) {
            context.runJournal.event("处理 Home 页码=${pagerState.currentPage} 目标=$homeIndex")
            editingDockSlot = null
            addWidgetTarget = null
            showSettingsDrawer = false
            isGridEditMode = false
            if (pagerState.currentPage != homeIndex) {
                pagerState.animateScrollToPage(homeIndex)
            }
        }
    }

    fun openSettingsDrawer() {
        viewModel.refreshSystemStatuses()
        showSettingsDrawer = true
    }

    fun openAddWidgetSheetForCurrentOrBoard() {
        val currentPageId = pages.getOrNull(pagerState.currentPage)?.id ?: BoardWorkspaceState.PAGE_ID_DECK
        viewModel.loadSystemWidgetProviders()
        viewModel.ensureGridBoardForWidget(currentPageId) { targetPageId, targetPageTitle ->
            addWidgetTarget = AddWidgetTarget(pageId = targetPageId, pageTitle = targetPageTitle)
            onScheduleJumpPage(targetPageId)
        }
    }

    // 顶层常驻 BackHandler(enabled = true)：彻底拦截返回键，绝不调用 finish() 退回系统原厂桌面
    BackHandler(enabled = true) {
        val action = resolveLauncherBackAction(
            hasOpenOverlay = editingDockSlot != null || addWidgetTarget != null || showSettingsDrawer,
            isEditMode = isGridEditMode,
            currentPageIndex = pagerState.currentPage,
            defaultHomePageIndex = homeIndex
        )
        context.runJournal.event("处理 Back action=$action")
        when (action) {
            LauncherBackAction.CLOSE_OVERLAY -> {
                when {
                    editingDockSlot != null -> editingDockSlot = null
                    addWidgetTarget != null -> addWidgetTarget = null
                    showSettingsDrawer -> showSettingsDrawer = false
                }
            }
            LauncherBackAction.EXIT_EDIT_MODE -> {
                isGridEditMode = false
            }
            LauncherBackAction.SCROLL_TO_HOME -> {
                coroutineScope.launch { pagerState.animateScrollToPage(homeIndex) }
            }
            LauncherBackAction.CONSUME_NOOP -> {
                // 已停留在默认主屏页且无浮层：直接吞掉返回事件，什么都不做，永不退出桌面
            }
        }
    }

    val palette = LocalPrintPalette.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 620.dp)
                .statusBarsPadding()
        ) {
            // 顶部极简印刷页眉、全局一键换肤色卡、动态活页导航与右上角设置图标
            LauncherTopHeader(
                pages = pages,
                currentPage = pagerState.currentPage,
                defaultHomePageId = workspace.defaultHomePageId,
                onSelectPage = { target ->
                    coroutineScope.launch { pagerState.animateScrollToPage(target) }
                },
                onCycleTheme = viewModel::cycleNextTheme,
                onOpenSettings = ::openSettingsDrawer
            )

            // 动态活页横向滑动主画布
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                key = { index -> pages.getOrNull(index)?.id ?: "page_$index" },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("launcher_horizontal_pager")
            ) { pageIndex ->
                val pageConfig = pages.getOrNull(pageIndex) ?: return@HorizontalPager
                val scrollBias = pagerState.currentPageOffsetFraction.coerceIn(-1f, 1f)

                when (pageConfig.type) {
                    LauncherPageType.ALL_APPS_DIR -> AllAppsAsciiPage(
                        apps = filteredApps,
                        searchQuery = searchQuery,
                        kraftFolders = kraftFolders,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        onLaunchApp = viewModel::launchApp,
                        onArchiveAppToFolder = { folderId, app ->
                            viewModel.addAppToKraftFolder(folderId, app.packageName, app.label)
                        },
                        onPinAppToDock = { slot, app ->
                            viewModel.setDockSlotCustomApp(slot, app.packageName, app.label)
                        },
                        onOpenAppInfo = viewModel.appInventory::openAppInfo
                    )

                    LauncherPageType.HOME_DECK -> HomeDeckPage(
                        deckOrder = homeDeckOrder,
                        currentTimeMillis = currentTimeMillis,
                        weatherCity = weatherCity,
                        isRefreshingWeather = isRefreshingWeather,
                        messages = messages,
                        isMessagesLocked = isMessagesLocked,
                        quickReplyState = quickReplyState,
                        musicState = musicState,
                        customMusicCover = customMusicCover,
                        customCoverVersion = customCoverVersion,
                        preferences = preferences,
                        dockSlots = dockSlots,
                        inventoryManager = viewModel.appInventory,
                        tiltState = tiltState,
                        pageScrollBias = scrollBias,
                        onBringCardToFront = viewModel::bringHomeCardToFront,
                        onCycleDeck = viewModel::cycleHomeDeck,
                        onSelectCity = viewModel::selectWeatherCity,
                        onCycleCity = viewModel::cycleNextWeatherCity,
                        onRefreshWeather = { viewModel.refreshWeatherManually(showFeedback = true) },
                        onTogglePrivacyLock = viewModel::togglePrivacyLock,
                        onLockMessagesDoubleTap = { viewModel.lockMessagesImmediately("双击已锁定隐私遮蔽") },
                        onReplyDraftChanged = viewModel::onReplyDraftChanged,
                        onSelectReplyTarget = viewModel::selectReplyTarget,
                        onReleaseReplyTargetPin = viewModel::releaseReplyTargetPin,
                        onDismissReplyNotice = viewModel::dismissReplyNotice,
                        onSendReply = viewModel::sendQuickReply,
                        onOpenChatFallback = viewModel::openChatAppFallback,
                        onToggleMusicPlay = viewModel::toggleMusicPlayPause,
                        onSkipMusicNext = viewModel::skipMusicNext,
                        onSkipMusicPrev = viewModel::skipMusicPrevious,
                        onSeekMusic = viewModel::seekMusic,
                        onToggleMusicCoverMode = viewModel::toggleMusicCoverMode,
                        onRequestPickCustomMusicCover = onPickMusicCover,
                        onSelectMusicCoverSourceMode = viewModel::setMusicCoverSourceMode,
                        onClearCustomMusicCover = viewModel::clearCustomMusicCover,
                        onDockSlotClick = viewModel::launchDockSlot,
                        onRequestCustomizeDockSlot = { slot -> editingDockSlot = slot },
                        onOpenSettingsDrawer = ::openSettingsDrawer
                    )

                    LauncherPageType.KRAFT_ARCHIVE -> KraftArchivePage(
                        folders = kraftFolders,
                        deckOrder = kraftDeckOrder,
                        iconStyle = preferences.appIconStyle,
                        installedApps = installedApps,
                        inventoryManager = viewModel.appInventory,
                        onBringFolderToFront = viewModel::bringKraftFolderToFront,
                        onCycleDeck = viewModel::cycleKraftDeck,
                        onToggleIconStyle = viewModel::toggleAppIconStyle,
                        onLaunchApp = viewModel::launchApp,
                        onRenameFolder = viewModel::renameKraftFolder,
                        onAddAppToFolder = viewModel::addAppToKraftFolder,
                        onRemoveAppFromFolder = viewModel::removeAppFromKraftFolder,
                        onLongPressBlank = ::openSettingsDrawer
                    )

                    LauncherPageType.GRID_BOARD -> GridBoardPage(
                        page = pageConfig,
                        widgets = workspace.widgetsForPage(pageConfig.id),
                        isEditMode = isGridEditMode,
                        currentTimeMillis = currentTimeMillis,
                        telemetry = telemetry,
                        polaroidPhotoVersion = polaroidPhotoVersion,
                        appWidgetManager = viewModel.appWidgetManager,
                        onToggleEditMode = { isGridEditMode = !isGridEditMode },
                        onOpenAddWidget = {
                            viewModel.loadSystemWidgetProviders()
                            addWidgetTarget = AddWidgetTarget(
                                pageId = pageConfig.id,
                                pageTitle = pageConfig.title
                            )
                        },
                        onLongPressBlank = ::openSettingsDrawer,
                        onCycleWidgetSize = viewModel::cycleWidgetSize,
                        onMoveWidget = viewModel::moveWidget,
                        onRemoveWidget = viewModel::removeWidget,
                        onTogglePrintFrame = viewModel::toggleWidgetPrintFrame,
                        onTogglePrintDesaturate = viewModel::toggleWidgetPrintDesaturate,
                        onAddReceiptTodo = viewModel::addReceiptTodo,
                        onToggleReceiptTodo = viewModel::toggleReceiptTodo,
                        onTearReceiptCompleted = viewModel::tearReceiptCompleted,
                        onTogglePunchMode = viewModel::togglePunchMode,
                        onToggleTodayPunch = viewModel::toggleTodayPunch,
                        onUpdatePunchConfig = viewModel::updatePunchConfig,
                        onRefreshTelemetry = { viewModel.refreshTelemetry(showFeedback = true) },
                        onPickPolaroidPhoto = onPickPolaroidPhoto,
                        onCyclePolaroidMode = viewModel::cyclePolaroidRenderMode,
                        onUpdatePolaroidCaption = viewModel::updatePolaroidCaption
                    )
                }
            }
        }

        // 轻量印刷印章操作反馈提示条
        AnimatedVisibility(
            visible = toastBanner != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 48.dp, start = 20.dp, end = 20.dp)
        ) {
            toastBanner?.let { text ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.globalInk)
                        .border(0.8.dp, palette.spotAccent, RoundedCornerShape(10.dp))
                        .clickable(onClick = viewModel::dismissBanner)
                        .testTag("global_status_banner")
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = text,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = palette.desktopBackdrop
                    )
                }
            }
        }
    }

    // 桌面内嵌「半屏铜版纸抽屉（ModalBottomSheet）」
    if (showSettingsDrawer) {
        SettingsModalSheet(
            preferences = preferences,
            workspace = workspace,
            dockSlots = dockSlots,
            isNotificationAccessEnabled = isNotifEnabled,
            homeStatus = homeStatus,
            onSelectTheme = viewModel::setTheme,
            onAddGridBoardPage = { title ->
                viewModel.addGridBoardPage(title) { newId ->
                    onScheduleJumpPage(newId)
                }
            },
            onRenamePage = viewModel::renamePage,
            onMovePage = viewModel::movePage,
            onDeletePage = viewModel::deletePage,
            onSetDefaultHomePage = viewModel::setDefaultHomePage,
            onJumpToPage = { pageId ->
                showSettingsDrawer = false
                val idx = pages.indexOfFirst { it.id == pageId }
                if (idx >= 0) {
                    coroutineScope.launch { pagerState.animateScrollToPage(idx) }
                }
            },
            onOpenAddWidgetPanel = {
                showSettingsDrawer = false
                openAddWidgetSheetForCurrentOrBoard()
            },
            onSelectPrivacyStyle = viewModel::setPrivacyMaskStyle,
            onSelectAutoLockTimeout = viewModel::setAutoLockTimeout,
            onToggleScreenOffLock = viewModel::setScreenOffAutoLock,
            onSelectIconStyle = viewModel::setAppIconStyle,
            onRequestEditDockSlot = { slot ->
                showSettingsDrawer = false
                editingDockSlot = slot
            },
            onOpenNotificationSettings = {
                NotificationBridge.openNotificationListenerSettings(context)
            },
            onOpenDefaultHomeSettings = onOpenHomeSelection,
            onExportLog = onExportLog,
            onClearMessages = viewModel::clearCachedMessages,
            onDismiss = { showSettingsDrawer = false }
        )
    }

    // 添加桌面组件半屏抽屉（内置 4 款印刷组件 + Android 原生第三方小组件）
    addWidgetTarget?.let { target ->
        AddWidgetBottomSheet(
            targetPageTitle = target.pageTitle,
            systemProviders = systemProviders,
            isLoadingProviders = isLoadingProviders,
            onAddBuiltInWidget = { kind, size ->
                viewModel.addBuiltInWidget(target.pageId, kind, size)
                addWidgetTarget = null
                onScheduleJumpPage(target.pageId)
            },
            onSelectSystemProvider = { entry, printFrame, desaturate ->
                addWidgetTarget = null
                onScheduleJumpPage(target.pageId)
                onBeginBindSystemWidget(target.pageId, entry, printFrame, desaturate)
            },
            onDismiss = { addWidgetTarget = null }
        )
    }

    // 底部 Dock 4 槽位自由换绑本机 App 弹窗（支持从 Dock 长按或半屏抽屉呼出）
    editingDockSlot?.let { slot ->
        DockCustomizeDialog(
            slot = slot,
            installedApps = installedApps,
            onSelectApp = { pkg, label ->
                viewModel.setDockSlotCustomApp(slot.slotIndex, pkg, label)
                editingDockSlot = null
            },
            onRestoreDefault = {
                viewModel.setDockSlotCustomApp(slot.slotIndex, "", null)
                editingDockSlot = null
            },
            onDismiss = { editingDockSlot = null }
        )
    }
}

@Composable
private fun LauncherTopHeader(
    pages: List<LauncherPageConfig>,
    currentPage: Int,
    defaultHomePageId: String,
    onSelectPage: (Int) -> Unit,
    onCycleTheme: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val palette = LocalPrintPalette.current
    val scheme = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { onOpenSettings() })
            }
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 全局一键切换 4 套印刷配色色卡胶囊
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.surface.copy(alpha = 0.88f))
                .border(0.75.dp, scheme.outline, RoundedCornerShape(10.dp))
                .clickable(onClick = onCycleTheme)
                .testTag("global_theme_cycle_btn")
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            palette.coatedCardColors.forEach { paperTone ->
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(paperTone)
                        .border(0.5.dp, scheme.onSurface.copy(alpha = 0.35f), CircleShape)
                )
            }
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(scheme.primary)
            )
            Text(
                text = palette.shortBadge,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                color = scheme.onSurface
            )
        }

        // 动态活页索引栏（支持横向滚动容纳任意数量自定义方格贴板页）
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)
        ) {
            pages.forEachIndexed { idx, page ->
                val active = currentPage == idx
                val isHome = page.id == defaultHomePageId
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) scheme.primary else Color.Transparent)
                        .border(
                            width = 0.75.dp,
                            color = if (active) scheme.primary else scheme.outline,
                            shape = RoundedCornerShape(6.dp)
                        )
                        .clickable { onSelectPage(idx) }
                        .testTag("page_tab_$idx")
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (isHome) {
                        Box(
                            modifier = Modifier
                                .size(4.5.dp)
                                .clip(CircleShape)
                                .background(if (active) scheme.onPrimary else scheme.primary)
                        )
                    }
                    Text(
                        text = page.shortTabLabel,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp,
                        color = if (active) scheme.onPrimary else scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // 顶部右上角极简设置图标（呼出半屏铜版纸抽屉）
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .size(48.dp)
                .testTag("header_settings_btn")
        ) {
            Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = "打开桌面半屏抽屉设置",
                tint = scheme.onBackground,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}
