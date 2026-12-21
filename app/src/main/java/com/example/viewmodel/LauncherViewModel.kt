package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.ChatReceiptRepository
import com.example.data.local.FolderAppCrossRef
import com.example.data.local.KraftFolderEntity
import com.example.data.local.LauncherConfigDatabase
import com.example.data.local.LauncherStartupCoordinator
import com.example.data.local.LegacyLauncherDbMigrator
import com.example.data.local.LegacyMigrationStatus
import com.example.data.local.PreferencesRepository
import com.example.data.model.AppIconStyle
import com.example.data.model.AutoLockTimeout
import com.example.data.model.BoardWidgetItem
import com.example.data.model.BoardWidgetKind
import com.example.data.model.BoardWorkspaceState
import com.example.data.model.DockActionType
import com.example.data.model.DockSlotConfig
import com.example.data.model.HomeCardId
import com.example.data.model.InstalledAppInfo
import com.example.data.model.KraftFolderUiModel
import com.example.data.model.LauncherPageConfig
import com.example.data.model.LauncherPageType
import com.example.data.model.LauncherPreferences
import com.example.data.model.MessageChannel
import com.example.data.model.MessageReceiptItem
import com.example.data.model.MusicCoverRenderMode
import com.example.data.model.MusicCoverSourceMode
import com.example.data.model.MusicTrackState
import com.example.data.model.OfflineWeatherCatalog
import com.example.data.model.PolaroidRenderMode
import com.example.data.model.PrintThemeId
import com.example.data.model.PrivacyMaskStyle
import com.example.data.model.PunchWidgetMode
import com.example.data.model.ReceiptTodoItem
import com.example.data.model.SystemTelemetrySnapshot
import com.example.data.model.WeatherCity
import com.example.data.model.WidgetGridSize
import com.example.system.AppInventoryManager
import com.example.system.BoardWorkspaceLoadState
import com.example.system.BoardWorkspaceMutationExecutor
import com.example.system.BoardWorkspaceStore
import com.example.system.InstalledWidgetProviderEntry
import com.example.system.LiveWeatherService
import com.example.runJournal
import com.example.system.HomeLauncher
import com.example.system.HomeStatus
import com.example.system.NotificationBridge
import com.example.system.PendingAppWidgetBindPayload
import com.example.system.PendingWidgetBindStore
import com.example.system.PolaroidPhotoStorage
import com.example.system.PreparedReplyAction
import com.example.system.PrivacyRedactionPolicy
import com.example.system.QuickReplyResult
import com.example.system.QuickReplySessionController
import com.example.system.QuickReplySessionState
import com.example.system.RemoteInputSendResult
import com.example.system.ReplyTargetBinding
import com.example.system.SystemAppWidgetManager
import com.example.system.SystemMediaBridge
import com.example.system.SystemTelemetryReader
import com.example.system.SystemWidgetCommitValidator
import com.example.system.WidgetCommitSnapshot
import com.example.system.WidgetCommitPrecheckResult
import com.example.system.WidgetResourceCleaner
import com.example.system.WorkspaceMutationPlan
import com.example.system.WorkspaceMutationResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 纸阵桌面（PaperMatrix）主 ViewModel。
 *
 * 统一调度：
 * - 分库存储：用户档案袋配置库（[LauncherConfigDatabase]）与独立非备份聊天缓存仓储（[ChatReceiptRepository]）
 * - DataStore 偏好设置（4 套印刷主题、隐私策略、图标风格、气象城市、Dock 自定义）
 * - 三卡物理层级栈（首屏铜版纸三卡 & 右页牛皮纸三袋）
 * - 快捷回复收件人固定、发送前校验与草稿保留（[QuickReplySessionController]）
 * - 隐私遮蔽进程重启默认锁定、息屏自动锁与无操作超时自动锁
 * - 系统媒体会话联动（带容错封面加载）与默认手选城市实时气象
 */
class LauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context = application.applicationContext
    private val configDatabase = LauncherConfigDatabase.getInstance(appContext)
    private val folderDao = configDatabase.folderDao()
    private val chatReceiptRepo = ChatReceiptRepository.getInstance(appContext)
    private val prefsRepo = PreferencesRepository(appContext)

    val appInventory = AppInventoryManager(appContext)
    val appWidgetManager = SystemAppWidgetManager(appContext)
    private val pendingWidgetBindStore = PendingWidgetBindStore(appContext)
    private val inFlightCommitWidgetIds: MutableSet<Int> = java.util.Collections.synchronizedSet(mutableSetOf())
    private val mediaBridge = SystemMediaBridge(appContext)
    private val weatherService = LiveWeatherService(appContext)
    private val replyController = QuickReplySessionController()

    private val workspaceExecutor = BoardWorkspaceMutationExecutor(
        store = object : BoardWorkspaceStore {
            override suspend fun read(): BoardWorkspaceState = prefsRepo.boardWorkspaceFlow.first()
            override suspend fun save(state: BoardWorkspaceState) = prefsRepo.saveBoardWorkspace(state)
        },
        cleaner = object : WidgetResourceCleaner {
            override fun deleteAppWidgetId(appWidgetId: Int) {
                appWidgetManager.deleteAppWidgetId(appWidgetId)
            }

            override fun deletePolaroidPhoto(fileName: String) {
                PolaroidPhotoStorage.deletePhoto(appContext, fileName)
            }
        }
    )

    /** 桌面用户偏好流 */
    val preferences: StateFlow<LauncherPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = LauncherPreferences()
    )

    /** 活页工作区冷启动加载态流：区分未加载完成（Loading）与已读取真实持久化状态（Ready），防止冷启动先锁死在 DECK */
    val boardWorkspaceLoadState: StateFlow<BoardWorkspaceLoadState> = prefsRepo.boardWorkspaceFlow
        .map<BoardWorkspaceState, BoardWorkspaceLoadState> { BoardWorkspaceLoadState.Ready(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = BoardWorkspaceLoadState.Loading
        )

    /** 活页桌面工作区流（内置三页 + 任意自定义方格贴板页 + 全部桌面组件持久化） */
    val boardWorkspace: StateFlow<BoardWorkspaceState> = prefsRepo.boardWorkspaceFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = BoardWorkspaceState()
    )

    /** 实时本机硬件状态（电量、内存、存储），驱动 ASCII 硬件状态仪 */
    private val _telemetry = MutableStateFlow(SystemTelemetryReader.capture(appContext))
    val telemetry: StateFlow<SystemTelemetrySnapshot> = _telemetry.asStateFlow()

    /** 系统已安装第三方桌面小组件列表 */
    private val _systemWidgetProviders = MutableStateFlow<List<InstalledWidgetProviderEntry>>(emptyList())
    val systemWidgetProviders: StateFlow<List<InstalledWidgetProviderEntry>> = _systemWidgetProviders.asStateFlow()

    private val _isLoadingWidgetProviders = MutableStateFlow(false)
    val isLoadingWidgetProviders: StateFlow<Boolean> = _isLoadingWidgetProviders.asStateFlow()

    /** 拍立得本地相片变更版本号（用于通知组件重载图片） */
    private val _polaroidPhotoVersion = MutableStateFlow(0L)
    val polaroidPhotoVersion: StateFlow<Long> = _polaroidPhotoVersion.asStateFlow()

    /** 系统 Home 键事件触发时间戳（驱动 singleTask 下平滑回到用户指定主屏页） */
    private val _homeKeyTrigger = MutableStateFlow(0L)
    val homeKeyTrigger: StateFlow<Long> = _homeKeyTrigger.asStateFlow()

    /** 当前城市实时气象状态（默认手选城市北京，仅在用户主动开启后使用自动定位） */
    private val _selectedWeatherCity = MutableStateFlow(
        weatherService.loadCachedWeather(LiveWeatherService.DEFAULT_MANUAL_CITY_ID)
            ?: OfflineWeatherCatalog.findById(LiveWeatherService.DEFAULT_MANUAL_CITY_ID)
    )
    val selectedWeatherCity: StateFlow<WeatherCity> = _selectedWeatherCity.asStateFlow()

    /** 天气手动/自动联网刷新加载态 */
    private val _isRefreshingWeather = MutableStateFlow(false)
    val isRefreshingWeather: StateFlow<Boolean> = _isRefreshingWeather.asStateFlow()

    /** 实时系统时间戳（每秒更新，驱动点阵时钟与世界地图昼夜分布） */
    private val _currentTimeMillis = MutableStateFlow(System.currentTimeMillis())
    val currentTimeMillis: StateFlow<Long> = _currentTimeMillis.asStateFlow()

    /** 首屏铜版纸 3 卡叠放顺序：index 0 = 最底层，index 1 = 中层，index 2 = 顶层展开态 */
    private val _homeDeckOrder = MutableStateFlow(
        listOf(
            HomeCardId.MUSIC_PLAYER,
            HomeCardId.MESSAGES_RECEIPT,
            HomeCardId.CLOCK_MAP_WEATHER
        )
    )
    val homeDeckOrder: StateFlow<List<HomeCardId>> = _homeDeckOrder.asStateFlow()

    /** 右页牛皮纸档案袋 3 层叠放顺序：index 2 = 顶层展开态 */
    private val _kraftDeckOrder = MutableStateFlow(listOf(3, 2, 1))
    val kraftDeckOrder: StateFlow<List<Int>> = _kraftDeckOrder.asStateFlow()

    /**
     * 消息回执卡隐私遮蔽开关状态：
     * 进程每次启动或重建默认处于锁定态（true），防止冷启动瞬间泄露发送人、正文或草稿。
     */
    private val _isMessagesLocked = MutableStateFlow(PrivacyRedactionPolicy.DEFAULT_LOCKED_ON_PROCESS_START)
    val isMessagesLocked: StateFlow<Boolean> = _isMessagesLocked.asStateFlow()

    /** 卡片 2 快捷回复会话状态（含固定收件人、草稿保留与明确错误/降级提示） */
    private val _quickReplyState = MutableStateFlow(replyController.state)
    val quickReplyState: StateFlow<QuickReplySessionState> = _quickReplyState.asStateFlow()

    /** 已安装应用原始列表 */
    private val _rawInstalledApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())

    /** 融合实时未读角标后的全机已安装应用列表 */
    val installedApps: StateFlow<List<InstalledAppInfo>> = combine(
        _rawInstalledApps,
        NotificationBridge.unreadByPackage
    ) { apps, unreads ->
        apps.map { app -> app.copy(unreadCount = unreads[app.packageName] ?: 0) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    /** 左滑页总目录搜索关键字 */
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    /** 过滤后的 ASCII 总目录应用列表 */
    val filteredApps: StateFlow<List<InstalledAppInfo>> = combine(
        installedApps,
        _searchQuery
    ) { apps, query ->
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            apps
        } else {
            apps.filter { app ->
                app.label.contains(trimmed, ignoreCase = true) ||
                    app.packageName.contains(trimmed, ignoreCase = true) ||
                    app.asciiCode.contains(trimmed, ignoreCase = true)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    /** 右滑页三只牛皮纸档案袋聚合状态 */
    val kraftFolders: StateFlow<List<KraftFolderUiModel>> = combine(
        folderDao.observeFolders(),
        folderDao.observeFolderApps(),
        installedApps
    ) { folders, crossRefs, apps ->
        val appByPkg = apps.associateBy { it.packageName }
        folders.map { folder ->
            val folderApps = crossRefs
                .filter { it.folderId == folder.id }
                .mapNotNull { appByPkg[it.packageName] }
            KraftFolderUiModel(
                id = folder.id,
                serialCode = folder.serialCode,
                title = folder.title,
                apps = folderApps
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    /** 底部 4 入口 Dock 槽位解析模型 */
    val dockSlots: StateFlow<List<DockSlotConfig>> = combine(
        preferences,
        installedApps
    ) { prefs, apps ->
        val appByPkg = apps.associateBy { it.packageName }
        val defaults = listOf(
            DockActionType.DIAL to "电话",
            DockActionType.CAMERA to "相机",
            DockActionType.BROWSER to "浏览器",
            DockActionType.SETTINGS to "设置"
        )
        defaults.mapIndexed { index, (defaultAction, defaultLabel) ->
            val customPkg = prefs.dockCustomPackages.getOrElse(index) { "" }
            val matchedApp = if (customPkg.isNotBlank()) appByPkg[customPkg] else null
            if (matchedApp != null) {
                DockSlotConfig(
                    slotIndex = index,
                    actionType = DockActionType.CUSTOM_APP,
                    customPackageName = matchedApp.packageName,
                    label = matchedApp.label
                )
            } else {
                DockSlotConfig(
                    slotIndex = index,
                    actionType = defaultAction,
                    customPackageName = null,
                    label = defaultLabel
                )
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = listOf(
            DockSlotConfig(0, DockActionType.DIAL, null, "电话"),
            DockSlotConfig(1, DockActionType.CAMERA, null, "相机"),
            DockSlotConfig(2, DockActionType.BROWSER, null, "浏览器"),
            DockSlotConfig(3, DockActionType.SETTINGS, null, "设置")
        )
    )

    /**
     * 卡片 2 近期真实 QQ / 微信消息回执流：
     * 联动独立聊天缓存库与 [NotificationBridge.handleVersion]，确保通知移除或重连后立即刷新快捷回复可用状态。
     */
    val messages: StateFlow<List<MessageReceiptItem>> = combine(
        chatReceiptRepo.observeRecentMessages(),
        NotificationBridge.handleVersion
    ) { entities, _ ->
        entities.mapNotNull { entity ->
            val channel = MessageChannel.fromPackage(entity.channelPackage) ?: return@mapNotNull null
            val live = NotificationBridge.getLiveSnapshot(entity.notificationKey)
            val matchesLiveConversation = live != null &&
                live.packageName == entity.channelPackage &&
                live.sender == entity.sender
            val conversationKey = if (matchesLiveConversation && live != null) {
                live.conversationKey
            } else {
                ReplyTargetBinding.buildConversationKey(entity.channelPackage, entity.sender)
            }
            MessageReceiptItem(
                id = entity.id,
                notificationKey = entity.notificationKey,
                channel = channel,
                sender = entity.sender,
                content = entity.content,
                timestampMillis = entity.timestampMillis,
                isOutgoing = entity.isOutgoing,
                isUnread = entity.isUnread,
                hasLiveRemoteInput = matchesLiveConversation && (live?.hasRemoteInput == true),
                conversationKey = conversationKey,
                replyActionToken = if (matchesLiveConversation) live?.replyActionToken else null
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    /** 卡片 3 音乐播放状态 */
    private val _musicState = MutableStateFlow(mediaBridge.createDemoTrackState(index = 0))
    val musicState: StateFlow<MusicTrackState> = _musicState.asStateFlow()

    /** 用户自定义塞入音乐封面框的持久化图片（存储于 filesDir/custom_music_cover.jpg） */
    private val _customMusicCover = MutableStateFlow<Bitmap?>(null)
    val customMusicCover: StateFlow<Bitmap?> = _customMusicCover.asStateFlow()

    private val _customCoverVersion = MutableStateFlow(0L)
    val customCoverVersion: StateFlow<Long> = _customCoverVersion.asStateFlow()

    /** 系统权限与默认桌面状态 */
    private val _isNotificationAccessEnabled = MutableStateFlow(false)
    val isNotificationAccessEnabled: StateFlow<Boolean> = _isNotificationAccessEnabled.asStateFlow()

    private val _homeStatus = MutableStateFlow(HomeStatus())
    val homeStatus: StateFlow<HomeStatus> = _homeStatus.asStateFlow()

    fun refreshHomeStatus(): HomeStatus = HomeLauncher.read(appContext).also { _homeStatus.value = it }

    /** 底部轻量印刷风操作提示条 */
    private val _toastBanner = MutableStateFlow<String?>(null)
    val toastBanner: StateFlow<String?> = _toastBanner.asStateFlow()

    private var autoLockTimerJob: Job? = null
    private var weatherFetchJob: Job? = null

    init {
        refreshSystemStatuses()
        startClockTicker()
        startMusicTicker()
        startTelemetryTicker()
        observeMessagesForReplySession()
        observeWeatherSelection()
        startWeatherPeriodicRefresh()
        viewModelScope.launch {
            chatReceiptRepo.purgeSimulatedMessages()
            val savedCover = mediaBridge.loadSavedCustomCover()
            if (savedCover != null) {
                _customMusicCover.value = savedCover
                _customCoverVersion.value = System.currentTimeMillis()
            }
            val apps = appInventory.loadInstalledApps(NotificationBridge.unreadByPackage.value)
            _rawInstalledApps.value = apps
            // 启动迁移与默认档案袋初始化联动：若 1.0.1 旧库迁移失败，必须保留旧库并暂停默认初始化，等待下次启动自动重试
            val migrationStatus = LauncherStartupCoordinator.runStartupInitialization(
                store = LegacyLauncherDbMigrator.createAndroidStore(appContext, configDatabase),
                seedDefaultFoldersIfNeeded = { seedInitialFoldersIfNeeded(apps) }
            )
            if (migrationStatus == LegacyMigrationStatus.FAILED_PRESERVED_LEGACY) {
                appContext.runJournal.event("旧配置库迁移失败，已保留原库")
                showBanner("旧版档案袋迁移暂未完成，已保留原数据，重启桌面将自动重试")
            }
        }
    }

    /** 刷新通知使用权、默认桌面与定位权限撤销状态（在 Activity onResume 时调用） */
    fun refreshSystemStatuses() {
        val notifEnabled = NotificationBridge.isNotificationAccessEnabled(appContext)
        _isNotificationAccessEnabled.value = notifEnabled
        refreshHomeStatus()
        if (notifEnabled) {
            mediaBridge.startObserving(viewModelScope) { refreshMediaNow() }
            refreshMediaNow()
        }

        // 若用户在系统设置中撤销了定位权限，立即清理历史定位坐标并安全切回手选城市
        val locationRevoked = weatherService.checkAndCleanupIfLocationPermissionRevoked()
        if (locationRevoked) {
            viewModelScope.launch {
                val currentCityId = prefsRepo.preferencesFlow.first().selectedCityId
                if (currentCityId == LiveWeatherService.AUTO_CITY_ID) {
                    prefsRepo.setSelectedCity(LiveWeatherService.DEFAULT_MANUAL_CITY_ID)
                    showBanner("定位权限已撤销，已清理旧坐标并切回手选城市")
                } else {
                    showBanner("定位权限已撤销，已清理本地历史定位坐标")
                }
            }
        }
    }

    override fun onCleared() {
        mediaBridge.release()
        super.onCleared()
    }

    /** 当设备安装/卸载应用时刷新已安装应用清单 */
    fun refreshInstalledApps() {
        viewModelScope.launch {
            val apps = appInventory.loadInstalledApps(NotificationBridge.unreadByPackage.value)
            _rawInstalledApps.value = apps
        }
    }

    /** 将首屏指定铜版纸卡片抽至最顶层 */
    fun bringHomeCardToFront(cardId: HomeCardId) {
        val current = _homeDeckOrder.value
        if (current.lastOrNull() == cardId) return
        _homeDeckOrder.value = current.filterNot { it == cardId } + cardId
        if (cardId == HomeCardId.MESSAGES_RECEIPT && !_isMessagesLocked.value) {
            recordPrivacyActivity()
        }
    }

    /** 通过上下滑动循环切换首屏卡片层级 */
    fun cycleHomeDeck(forward: Boolean) {
        val current = _homeDeckOrder.value
        if (current.size < 3) return
        _homeDeckOrder.value = if (forward) {
            listOf(current[2], current[0], current[1])
        } else {
            listOf(current[1], current[2], current[0])
        }
    }

    /** 将指定牛皮纸档案袋抽至最顶层 */
    fun bringKraftFolderToFront(folderId: Int) {
        val current = _kraftDeckOrder.value
        if (current.lastOrNull() == folderId) return
        _kraftDeckOrder.value = current.filterNot { it == folderId } + folderId
    }

    /** 通过上下滑动循环切换牛皮纸档案袋层级 */
    fun cycleKraftDeck(forward: Boolean) {
        val current = _kraftDeckOrder.value
        if (current.size < 3) return
        _kraftDeckOrder.value = if (forward) {
            listOf(current[2], current[0], current[1])
        } else {
            listOf(current[1], current[2], current[0])
        }
    }

    // ==================== 隐私遮蔽与自动锁 ====================

    /** 切换隐私遮蔽锁定状态 */
    fun togglePrivacyLock() {
        val nextLocked = !_isMessagesLocked.value
        _isMessagesLocked.value = nextLocked
        if (nextLocked) {
            autoLockTimerJob?.cancel()
            showBanner("隐私遮蔽已锁定 [${preferences.value.privacyMaskStyle.code}]")
        } else {
            recordPrivacyActivity()
            viewModelScope.launch { chatReceiptRepo.markAllRead() }
        }
    }

    /** 强制立即锁定消息卡（双击卡片或息屏广播触发） */
    fun lockMessagesImmediately(reason: String? = null) {
        if (!_isMessagesLocked.value) {
            _isMessagesLocked.value = true
            autoLockTimerJob?.cancel()
            if (reason != null) showBanner(reason)
        }
    }

    /** 息屏广播回调：若开启息屏自动锁则立即上锁 */
    fun onDeviceScreenOff() {
        if (preferences.value.screenOffAutoLock) {
            _isMessagesLocked.value = true
            autoLockTimerJob?.cancel()
        }
    }

    /** 记录用户在消息卡的交互活跃时间，重置超时自动锁计时器 */
    fun recordPrivacyActivity() {
        autoLockTimerJob?.cancel()
        val timeoutSec = preferences.value.autoLockTimeout.seconds
        if (timeoutSec <= 0L || _isMessagesLocked.value) return
        autoLockTimerJob = viewModelScope.launch {
            delay(timeoutSec * 1000L)
            _isMessagesLocked.value = true
        }
    }

    // ==================== QQ / 微信快捷回复（固定收件人 + 校验 + 草稿保留） ====================

    fun onReplyDraftChanged(newText: String) {
        if (_isMessagesLocked.value) return
        recordPrivacyActivity()
        _quickReplyState.value = replyController.onDraftChanged(
            newText = newText,
            messages = messages.value,
            isLocked = false
        )
    }

    fun selectReplyTarget(target: MessageReceiptItem) {
        if (_isMessagesLocked.value) return
        recordPrivacyActivity()
        _quickReplyState.value = replyController.selectTarget(
            target = target,
            isLocked = false
        )
    }

    fun releaseReplyTargetPin() {
        if (_isMessagesLocked.value) return
        recordPrivacyActivity()
        _quickReplyState.value = replyController.releasePinnedTarget(isLocked = false)
    }

    fun dismissReplyNotice() {
        _quickReplyState.value = replyController.dismissNotice()
    }

    /**
     * 发送快捷回复：
     * - 锁定时严格禁止执行；
     * - 发送前校验固定收件人的通知句柄与 RemoteInput 是否有效；
     * - 通知失效、不含 RemoteInput 或发送异常时完整保留草稿并给出明确提示与原应用打开入口；
     * - 仅在 RemoteInput 成功投递后才清空草稿并写入已发回执。
     */
    fun sendQuickReply() {
        if (_isMessagesLocked.value) return
        recordPrivacyActivity()

        val prepared = replyController.prepareSend(
            isLocked = false,
            messages = messages.value,
            validator = NotificationBridge::validateReplyBinding
        )
        _quickReplyState.value = replyController.state

        when (prepared) {
            is PreparedReplyAction.Ignore -> return
            is PreparedReplyAction.BlockedWithNotice -> {
                showBanner(prepared.bannerMessage)
                return
            }
            is PreparedReplyAction.ReadyToSend -> {
                viewModelScope.launch {
                    val result = NotificationBridge.sendRemoteInputOnly(
                        context = appContext,
                        binding = prepared.binding,
                        replyText = prepared.text
                    )
                    val (updatedState, globalFeedback) = replyController.onSendCompleted(result, prepared.target)
                    _quickReplyState.value = updatedState
                    if (result == RemoteInputSendResult.SENT) {
                        chatReceiptRepo.recordOutgoingReply(
                            notificationKey = prepared.target.notificationKey,
                            channel = prepared.target.channel,
                            recipientName = prepared.target.sender,
                            replyText = prepared.text
                        )
                    }
                    // 全局提示条严格使用无联系人姓名文案，会话详情仅在解锁后的消息卡内展示
                    showBanner(globalFeedback)
                }
            }
        }
    }

    /** 打开原聊天应用降级入口（不清空当前回复草稿，便于用户粘贴发送） */
    fun openChatAppFallback(channel: MessageChannel, notificationKey: String? = null) {
        if (_isMessagesLocked.value) return
        val launched = NotificationBridge.openConversationFallback(
            context = appContext,
            notificationKey = notificationKey,
            targetPackage = channel.packageName
        )
        if (launched == QuickReplyResult.Failed) {
            showBanner("未检测到 ${channel.displayName} 客户端，草稿已保留")
        }
    }

    fun clearCachedMessages() {
        viewModelScope.launch {
            chatReceiptRepo.clearAll()
            _quickReplyState.value = replyController.clearAllOnMessagesCleared()
            showBanner("已清空本地通知回执缓存")
        }
    }

    // ==================== 音乐播放控制 ====================

    fun toggleMusicPlayPause() {
        if (mediaBridge.toggleSystemPlayPause()) {
            pollMediaOnce()
            return
        }
        _musicState.value = _musicState.value.copy(isPlaying = !_musicState.value.isPlaying)
    }

    fun skipMusicNext() {
        if (mediaBridge.skipSystemNext()) {
            pollMediaOnce()
            return
        }
        val nextIdx = _musicState.value.demoTrackIndex + 1
        _musicState.value = mediaBridge.createDemoTrackState(nextIdx, isPlaying = true, positionMs = 0L)
    }

    fun skipMusicPrevious() {
        if (mediaBridge.skipSystemPrevious()) {
            pollMediaOnce()
            return
        }
        val prevIdx = _musicState.value.demoTrackIndex - 1
        _musicState.value = mediaBridge.createDemoTrackState(prevIdx, isPlaying = true, positionMs = 0L)
    }

    fun seekMusic(fraction: Float) {
        val cur = _musicState.value
        val targetMs = (cur.durationMs * fraction.coerceIn(0f, 1f)).toLong()
        if (cur.isLiveSystemSession && mediaBridge.seekSystemTo(targetMs)) {
            _musicState.value = cur.copy(positionMs = targetMs)
            return
        }
        _musicState.value = cur.copy(positionMs = targetMs)
    }

    fun toggleMusicCoverMode() {
        val next = if (preferences.value.musicCoverRenderMode == MusicCoverRenderMode.HALFTONE_DOTS) {
            MusicCoverRenderMode.ASCII_ART
        } else {
            MusicCoverRenderMode.HALFTONE_DOTS
        }
        viewModelScope.launch {
            prefsRepo.setMusicCoverRenderMode(next)
            showBanner("封面渲染切换为：${next.label}")
        }
    }

    fun setMusicCoverSourceMode(mode: MusicCoverSourceMode) {
        viewModelScope.launch {
            prefsRepo.setMusicCoverSourceMode(mode)
            val label = if (mode == MusicCoverSourceMode.CUSTOM) "自定义相册画面" else "自动同步播放封面"
            showBanner("封面来源：$label")
        }
    }

    fun importCustomMusicCover(uri: Uri) {
        viewModelScope.launch {
            when (val result = mediaBridge.saveCustomCoverFromUri(uri)) {
                is SystemMediaBridge.CustomCoverSaveResult.Saved -> {
                    _customMusicCover.value = result.bitmap
                    _customCoverVersion.value = System.currentTimeMillis()
                    prefsRepo.setMusicCoverSourceMode(MusicCoverSourceMode.CUSTOM)
                    showBanner("已保存并应用自定义封面")
                }
                is SystemMediaBridge.CustomCoverSaveResult.DecodeFailed -> {
                    showBanner("图片无法访问或已损坏，已保留原封面")
                }
                is SystemMediaBridge.CustomCoverSaveResult.PersistFailed -> {
                    showBanner("自定义封面保存失败，已保留原封面")
                }
            }
        }
    }

    fun clearCustomMusicCover() {
        viewModelScope.launch {
            mediaBridge.clearSavedCustomCover()
            _customMusicCover.value = null
            _customCoverVersion.value = System.currentTimeMillis()
            prefsRepo.setMusicCoverSourceMode(MusicCoverSourceMode.AUTO)
            showBanner("已清除自定义封面，恢复自动同步")
        }
    }

    // ==================== 偏好设置、主题与城市天气 ====================

    fun setTheme(themeId: PrintThemeId) {
        viewModelScope.launch { prefsRepo.setTheme(themeId) }
    }

    fun cycleNextTheme() {
        val all = PrintThemeId.entries
        val currentIdx = all.indexOf(preferences.value.themeId)
        val next = all[(currentIdx + 1) % all.size]
        viewModelScope.launch { prefsRepo.setTheme(next) }
    }

    fun setPrivacyMaskStyle(style: PrivacyMaskStyle) {
        viewModelScope.launch { prefsRepo.setPrivacyMaskStyle(style) }
    }

    fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        viewModelScope.launch {
            prefsRepo.setAutoLockTimeout(timeout)
            autoLockTimerJob?.cancel()
            if (!_isMessagesLocked.value && timeout.seconds > 0L) {
                autoLockTimerJob = viewModelScope.launch {
                    delay(timeout.seconds * 1000L)
                    _isMessagesLocked.value = true
                }
            }
        }
    }

    fun setScreenOffAutoLock(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setScreenOffAutoLock(enabled) }
    }

    fun setAppIconStyle(style: AppIconStyle) {
        viewModelScope.launch { prefsRepo.setAppIconStyle(style) }
    }

    fun toggleAppIconStyle() {
        val next = if (preferences.value.appIconStyle == AppIconStyle.MONOCHROME_DOT_MATRIX) {
            AppIconStyle.PURE_ASCII_LABEL
        } else {
            AppIconStyle.MONOCHROME_DOT_MATRIX
        }
        viewModelScope.launch { prefsRepo.setAppIconStyle(next) }
    }

    fun selectWeatherCity(cityId: String) {
        viewModelScope.launch {
            if (cityId != LiveWeatherService.AUTO_CITY_ID) {
                // 切回手选城市时清理旧自动定位坐标缓存
                weatherService.clearAutoLocationCache()
            } else {
                weatherService.checkAndCleanupIfLocationPermissionRevoked()
            }
            prefsRepo.setSelectedCity(cityId)
        }
    }

    fun cycleNextWeatherCity() {
        val cities = OfflineWeatherCatalog.cities
        val currentId = preferences.value.selectedCityId
        val idx = cities.indexOfFirst { it.id == currentId }
        val nextCity = if (idx < 0) cities.first() else cities[(idx + 1) % cities.size]
        selectWeatherCity(nextCity.id)
    }

    /** 手动强制刷新当前城市的 Open-Meteo 实时天气 */
    fun refreshWeatherManually(showFeedback: Boolean = true) {
        val cityId = preferences.value.selectedCityId
        requestWeatherFetch(cityId = cityId, forceRefresh = true, showFeedback = showFeedback)
    }

    // ==================== 底部 4 入口 Dock 与应用启动 ====================

    fun setDockSlotCustomApp(slotIndex: Int, packageName: String, label: String? = null) {
        viewModelScope.launch {
            prefsRepo.setDockSlotPackage(slotIndex, packageName)
            if (packageName.isBlank()) {
                showBanner("Dock 槽位 #${slotIndex + 1} 已恢复默认")
            } else {
                showBanner("已将 ${label ?: packageName} 固定至 Dock #${slotIndex + 1}")
            }
        }
    }

    fun launchDockSlot(slot: DockSlotConfig) {
        when (slot.actionType) {
            DockActionType.DIAL,
            DockActionType.CAMERA,
            DockActionType.BROWSER,
            DockActionType.SETTINGS -> appInventory.launchDockDefault(slot.actionType)
            DockActionType.CUSTOM_APP -> {
                val pkg = slot.customPackageName ?: return
                appInventory.launchApp(pkg)
            }
        }
    }

    fun launchApp(app: InstalledAppInfo) {
        appInventory.launchApp(app.packageName, app.activityName)
    }

    // ==================== Home 键事件、活页页面管理与桌面组件 ====================

    fun recordHomeDelivery() {
        HomeLauncher.recordDelivery(appContext)
        refreshHomeStatus()
    }

    fun onHomeKeyPressed() {
        _homeKeyTrigger.value = System.currentTimeMillis()
    }

    fun refreshTelemetry(showFeedback: Boolean = false) {
        val snapshot = SystemTelemetryReader.capture(appContext)
        _telemetry.value = snapshot
        if (showFeedback) {
            showBanner("硬件状态已刷新：BAT ${snapshot.batteryPercent}% · MEM ${snapshot.memUsedPercent}%")
        }
    }

    fun loadSystemWidgetProviders() {
        viewModelScope.launch {
            _isLoadingWidgetProviders.value = true
            try {
                _systemWidgetProviders.value = appWidgetManager.loadInstalledProviders()
            } finally {
                _isLoadingWidgetProviders.value = false
            }
        }
    }

    fun notifyUser(message: String) {
        showBanner(message)
    }

    private fun updateWorkspaceAsync(
        transform: (BoardWorkspaceState) -> BoardWorkspaceState,
        onCommitted: ((BoardWorkspaceState) -> Unit)? = null,
        onFailed: (() -> Unit)? = null
    ) {
        viewModelScope.launch {
            when (
                val result = workspaceExecutor.execute { current ->
                    val next = transform(current)
                    WorkspaceMutationPlan(
                        nextState = next,
                        widgetsToCleanupAfterCommit = emptyList(),
                        changed = next != current
                    )
                }
            ) {
                is WorkspaceMutationResult.Committed -> onCommitted?.invoke(result.state)
                is WorkspaceMutationResult.NoOp -> Unit
                is WorkspaceMutationResult.PersistFailed -> {
                    onFailed?.invoke()
                    showBanner("桌面布局保存失败，已保留原状态")
                }
            }
        }
    }

    fun addGridBoardPage(title: String, onCreated: ((String) -> Unit)? = null) {
        val cleanTitle = title.trim()
        var createdId = ""
        var finalName = ""
        updateWorkspaceAsync(
            transform = { state ->
                val boardCount = state.pages.count { it.type == LauncherPageType.GRID_BOARD } + 1
                finalName = cleanTitle.ifEmpty { "方格贴板 ${boardCount.toString().padStart(2, '0')}" }
                createdId = "board_${UUID.randomUUID().toString().take(8)}"
                val newPage = LauncherPageConfig(
                    id = createdId,
                    type = LauncherPageType.GRID_BOARD,
                    title = finalName,
                    shortTabLabel = buildBoardTabLabel(finalName, boardCount)
                )
                state.copy(pages = state.pages + newPage)
            },
            onCommitted = {
                showBanner("已新增方格贴板页「$finalName」")
                onCreated?.invoke(createdId)
            }
        )
    }

    /** 若当前不在方格贴板页，自动定位到已有贴板页或创建首个「方格贴板 01」后再打开添加面板 */
    fun ensureGridBoardForWidget(currentPageId: String, onReady: (pageId: String, pageTitle: String) -> Unit) {
        viewModelScope.launch {
            var resolvedPage: LauncherPageConfig? = null
            val result = workspaceExecutor.execute { current ->
                val cur = current.pages.firstOrNull { it.id == currentPageId }
                if (cur != null && cur.type == LauncherPageType.GRID_BOARD) {
                    resolvedPage = cur
                    WorkspaceMutationPlan(nextState = current, changed = false)
                } else {
                    val existingBoard = current.pages.firstOrNull { it.type == LauncherPageType.GRID_BOARD }
                    if (existingBoard != null) {
                        resolvedPage = existingBoard
                        WorkspaceMutationPlan(nextState = current, changed = false)
                    } else {
                        val created = LauncherPageConfig(
                            id = "board_${UUID.randomUUID().toString().take(8)}",
                            type = LauncherPageType.GRID_BOARD,
                            title = "方格贴板 01",
                            shortTabLabel = "B.01"
                        )
                        resolvedPage = created
                        WorkspaceMutationPlan(
                            nextState = current.copy(pages = current.pages + created),
                            changed = true
                        )
                    }
                }
            }
            if (result is WorkspaceMutationResult.PersistFailed) {
                showBanner("创建方格贴板页失败，请重试")
            } else {
                resolvedPage?.let { onReady(it.id, it.title) }
            }
        }
    }

    fun renamePage(pageId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        updateWorkspaceAsync(
            transform = { state ->
                val boardIndex = state.pages
                    .filter { it.type == LauncherPageType.GRID_BOARD }
                    .indexOfFirst { it.id == pageId } + 1
                state.copy(
                    pages = state.pages.map { page ->
                        if (page.id == pageId) {
                            val nextTab = if (page.isBuiltIn) {
                                page.shortTabLabel
                            } else {
                                buildBoardTabLabel(trimmed, boardIndex.coerceAtLeast(1))
                            }
                            page.copy(title = trimmed, shortTabLabel = nextTab)
                        } else {
                            page
                        }
                    }
                )
            },
            onCommitted = { showBanner("页面已重命名为「$trimmed」") }
        )
    }

    fun movePage(pageId: String, moveUp: Boolean) {
        updateWorkspaceAsync(
            transform = { state ->
                val list = state.pages.toMutableList()
                val idx = list.indexOfFirst { it.id == pageId }
                if (idx < 0) return@updateWorkspaceAsync state
                val target = if (moveUp) idx - 1 else idx + 1
                if (target !in list.indices) return@updateWorkspaceAsync state
                val item = list.removeAt(idx)
                list.add(target, item)
                state.copy(pages = list)
            }
        )
    }

    /** 严格先持久化删除后的活页布局，确认落盘成功后再清理该页关联的相片与系统小组件绑定 */
    fun deletePage(pageId: String) {
        viewModelScope.launch {
            val pageTitleBefore = boardWorkspace.value.pages.firstOrNull { it.id == pageId }?.title
            when (workspaceExecutor.deletePage(pageId)) {
                is WorkspaceMutationResult.Committed -> {
                    pageTitleBefore?.let { showBanner("已删除活页「$it」") }
                }
                is WorkspaceMutationResult.NoOp -> Unit
                is WorkspaceMutationResult.PersistFailed -> {
                    showBanner("活页删除保存失败，已保留原页面及组件资源")
                }
            }
        }
    }

    fun setDefaultHomePage(pageId: String) {
        var pageTitle = ""
        updateWorkspaceAsync(
            transform = { state ->
                val page = state.pages.firstOrNull { it.id == pageId } ?: return@updateWorkspaceAsync state
                pageTitle = page.title
                state.copy(defaultHomePageId = page.id)
            },
            onCommitted = {
                if (pageTitle.isNotEmpty()) {
                    showBanner("已设「$pageTitle」为 Home 键主屏页")
                }
            }
        )
    }

    fun addBuiltInWidget(pageId: String, kind: BoardWidgetKind, size: WidgetGridSize) {
        updateWorkspaceAsync(
            transform = { state ->
                val maxOrder = state.widgets.filter { it.pageId == pageId }.maxOfOrNull { it.sortOrder } ?: -1
                val newWidget = BoardWidgetItem(
                    id = "w_${UUID.randomUUID().toString().take(8)}",
                    pageId = pageId,
                    kind = kind,
                    size = size,
                    sortOrder = maxOrder + 1
                )
                state.copy(widgets = state.widgets + newWidget)
            },
            onCommitted = {
                showBanner("已添加「${kind.displayName}」[${size.label}]")
            }
        )
    }

    fun addSystemAppWidget(
        pageId: String,
        appWidgetId: Int,
        entry: InstalledWidgetProviderEntry,
        printFrame: Boolean,
        desaturate: Boolean
    ) {
        addSystemAppWidgetFromPayload(
            PendingAppWidgetBindPayload.fromEntry(
                pageId = pageId,
                appWidgetId = appWidgetId,
                entry = entry,
                printFrame = printFrame,
                desaturate = desaturate
            )
        )
    }

    /** 从真实持久化工作区校验目标方格贴板页是否仍存在（不受冷启动初始占位态影响） */
    fun verifyTargetBoardExists(pageId: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val exists = runCatching {
                val persisted = prefsRepo.boardWorkspaceFlow.first()
                persisted.pages.any { it.id == pageId && it.type == LauncherPageType.GRID_BOARD }
            }.getOrDefault(false)
            onResult(exists)
        }
    }

    /** 与工作区提交串行读取已持久化布局中的在用系统小组件 ID；读取失败返回 null 供调用方跳过清理 */
    fun getWidgetCommitSnapshot(onResult: (WidgetCommitSnapshot?) -> Unit) {
        viewModelScope.launch {
            val workspaceResult = workspaceExecutor.readCommittedWorkspace()
            if (workspaceResult.isFailure) {
                onResult(null)
                return@launch
            }
            val workspace = workspaceResult.getOrNull() ?: run {
                onResult(null)
                return@launch
            }
            val persistedCommitted = workspace.widgets
                .asSequence()
                .filter { it.kind == BoardWidgetKind.SYSTEM_APP_WIDGET && it.appWidgetId >= 0 }
                .map { it.appWidgetId }
                .toSet()
            val protectedInFlight = synchronized(inFlightCommitWidgetIds) {
                inFlightCommitWidgetIds.toSet()
            }
            onResult(WidgetCommitSnapshot(persistedCommitted, protectedInFlight))
        }
    }

    /** 基于可跨 Activity 重建恢复的纯字段 Payload 落盘第三方小组件：提交前强制复核提供方绑定与目标贴板存在性，且保证幂等不重复添加 */
    fun addSystemAppWidgetFromPayload(payload: PendingAppWidgetBindPayload) {
        // 同步标记正在落盘的 ID，防止与启动核对并发竞争误删
        if (!inFlightCommitWidgetIds.add(payload.appWidgetId)) return
        viewModelScope.launch {
            var precheckFailure: WidgetCommitPrecheckResult? = null
            try {
                when (
                    workspaceExecutor.execute { state ->
                        val actualBound = appWidgetManager.getBoundProviderIdentity(payload.appWidgetId)
                        when (val check = SystemWidgetCommitValidator.validate(payload, actualBound, state)) {
                            WidgetCommitPrecheckResult.VALID -> {
                                val maxOrder = state.widgets
                                    .filter { it.pageId == payload.pageId }
                                    .maxOfOrNull { it.sortOrder } ?: -1
                                val newWidget = BoardWidgetItem(
                                    id = "ext_${UUID.randomUUID().toString().take(8)}",
                                    pageId = payload.pageId,
                                    kind = BoardWidgetKind.SYSTEM_APP_WIDGET,
                                    size = payload.recommendedSize,
                                    sortOrder = maxOrder + 1,
                                    appWidgetId = payload.appWidgetId,
                                    providerPackage = payload.providerPackage,
                                    providerClassName = payload.providerClassName,
                                    providerLabel = payload.displayLabel(),
                                    printFrameEnabled = payload.printFrame,
                                    printFrameDesaturate = payload.desaturate
                                )
                                WorkspaceMutationPlan(
                                    nextState = state.copy(widgets = state.widgets + newWidget),
                                    changed = true
                                )
                            }
                            WidgetCommitPrecheckResult.ALREADY_ADDED -> {
                                WorkspaceMutationPlan(nextState = state, changed = false)
                            }
                            WidgetCommitPrecheckResult.PROVIDER_BINDING_MISMATCH_OR_MISSING,
                            WidgetCommitPrecheckResult.TARGET_BOARD_MISSING -> {
                                precheckFailure = check
                                WorkspaceMutationPlan(nextState = state, changed = false)
                            }
                        }
                    }
                ) {
                    is WorkspaceMutationResult.Committed -> {
                        pendingWidgetBindStore.removePendingWidgetId(payload.appWidgetId)
                        showBanner("已添加系统小组件：${payload.widgetLabel}")
                    }
                    is WorkspaceMutationResult.NoOp -> {
                        when (precheckFailure) {
                            WidgetCommitPrecheckResult.PROVIDER_BINDING_MISMATCH_OR_MISSING -> {
                                val deleted = appWidgetManager.tryDeleteAppWidgetId(payload.appWidgetId)
                                if (deleted) {
                                    pendingWidgetBindStore.removePendingWidgetId(payload.appWidgetId)
                                    showBanner("小组件「${payload.widgetLabel}」未绑定到预期提供方，添加失败")
                                } else {
                                    showBanner("小组件「${payload.widgetLabel}」提供方校验失败且回收失败，已保留记录以便重试")
                                }
                            }
                            WidgetCommitPrecheckResult.TARGET_BOARD_MISSING -> {
                                val deleted = appWidgetManager.tryDeleteAppWidgetId(payload.appWidgetId)
                                if (deleted) {
                                    pendingWidgetBindStore.removePendingWidgetId(payload.appWidgetId)
                                    showBanner("目标贴板已不存在，小组件「${payload.widgetLabel}」添加失败")
                                } else {
                                    showBanner("目标贴板已不存在且绑定回收失败，已保留记录以便重试")
                                }
                            }
                            else -> {
                                // ALREADY_ADDED：组件已在桌面布局中，安全移除待办记录
                                pendingWidgetBindStore.removePendingWidgetId(payload.appWidgetId)
                            }
                        }
                    }
                    is WorkspaceMutationResult.PersistFailed -> {
                        val deleted = appWidgetManager.tryDeleteAppWidgetId(payload.appWidgetId)
                        if (deleted) {
                            pendingWidgetBindStore.removePendingWidgetId(payload.appWidgetId)
                            showBanner("小组件布局保存失败，已回收绑定，请重试")
                        } else {
                            showBanner("小组件布局保存失败且绑定回收失败，已保留记录以便重试")
                        }
                    }
                }
            } finally {
                inFlightCommitWidgetIds.remove(payload.appWidgetId)
            }
        }
    }

    fun cycleWidgetSize(widgetId: String) {
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) w.copy(size = w.size.nextSize()) else w
                    }
                )
            }
        )
    }

    fun moveWidget(widgetId: String, moveUp: Boolean) {
        updateWorkspaceAsync(
            transform = { state ->
                val target = state.widgets.firstOrNull { it.id == widgetId } ?: return@updateWorkspaceAsync state
                val pageList = state.widgetsForPage(target.pageId).toMutableList()
                val idx = pageList.indexOfFirst { it.id == widgetId }
                if (idx < 0) return@updateWorkspaceAsync state
                val newIdx = if (moveUp) idx - 1 else idx + 1
                if (newIdx !in pageList.indices) return@updateWorkspaceAsync state
                val moved = pageList.removeAt(idx)
                pageList.add(newIdx, moved)
                val reindexed = pageList.mapIndexed { i, w -> w.copy(sortOrder = i) }
                val others = state.widgets.filterNot { it.pageId == target.pageId }
                state.copy(widgets = others + reindexed)
            }
        )
    }

    /** 严格先持久化删除后的布局，确认落盘成功后再释放系统 appWidgetId 或删除拍立得相片文件 */
    fun removeWidget(widgetId: String) {
        viewModelScope.launch {
            when (workspaceExecutor.removeWidget(widgetId)) {
                is WorkspaceMutationResult.Committed -> showBanner("已移除组件")
                is WorkspaceMutationResult.NoOp -> Unit
                is WorkspaceMutationResult.PersistFailed -> {
                    showBanner("布局保存失败，已保留原组件及关联资源")
                }
            }
        }
    }

    fun toggleWidgetPrintFrame(widgetId: String) {
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) w.copy(printFrameEnabled = !w.printFrameEnabled) else w
                    }
                )
            }
        )
    }

    fun toggleWidgetPrintDesaturate(widgetId: String) {
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) w.copy(printFrameDesaturate = !w.printFrameDesaturate) else w
                    }
                )
            }
        )
    }

    // ---- ① 热敏小票便签交互 ----

    fun addReceiptTodo(widgetId: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) {
                            val item = ReceiptTodoItem(
                                id = "td_${UUID.randomUUID().toString().take(8)}",
                                text = clean,
                                checked = false
                            )
                            w.copy(receiptItems = w.receiptItems + item)
                        } else w
                    }
                )
            }
        )
    }

    fun toggleReceiptTodo(widgetId: String, todoId: String) {
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) {
                            w.copy(
                                receiptItems = w.receiptItems.map { item ->
                                    if (item.id == todoId) item.copy(checked = !item.checked) else item
                                }
                            )
                        } else w
                    }
                )
            }
        )
    }

    fun tearReceiptCompleted(widgetId: String) {
        var tornCount = 0
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) {
                            val completed = w.receiptItems.count { it.checked }
                            tornCount = completed
                            if (completed == 0) w
                            else w.copy(
                                receiptItems = w.receiptItems.filterNot { it.checked },
                                receiptArchivedCount = w.receiptArchivedCount + completed
                            )
                        } else w
                    }
                )
            },
            onCommitted = {
                if (tornCount > 0) {
                    showBanner("已撕掉归档 $tornCount 项已完成小票便签")
                }
            }
        )
    }

    // ---- ② 打孔打卡 & 年度点阵交互 ----

    fun togglePunchMode(widgetId: String) {
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) {
                            val next = if (w.punchMode == PunchWidgetMode.YEAR_DOTS) {
                                PunchWidgetMode.PUNCH_CARD
                            } else {
                                PunchWidgetMode.YEAR_DOTS
                            }
                            w.copy(punchMode = next)
                        } else w
                    }
                )
            }
        )
    }

    fun toggleTodayPunch(widgetId: String, todayKey: String) {
        var punchedNow = false
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) {
                            val currentSet = w.punchedDates.toMutableSet()
                            if (todayKey in currentSet) {
                                currentSet.remove(todayKey)
                                punchedNow = false
                            } else {
                                currentSet.add(todayKey)
                                punchedNow = true
                            }
                            w.copy(punchedDates = currentSet.sorted().takeLast(366))
                        } else w
                    }
                )
            },
            onCommitted = {
                showBanner(if (punchedNow) "今日已打孔打卡 [● $todayKey]" else "已撤销今日打孔记录")
            }
        )
    }

    fun updatePunchConfig(widgetId: String, habit: String, cdTitle: String, cdDate: String) {
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) {
                            w.copy(
                                punchHabitTitle = habit.trim().ifEmpty { "DAILY HABIT" },
                                countdownTitle = cdTitle.trim(),
                                countdownTargetDate = cdDate.trim()
                            )
                        } else w
                    }
                )
            },
            onCommitted = { showBanner("已保存打卡 / 倒数日配置") }
        )
    }

    // ---- ④ 拍立得相框交互 ----

    fun importPolaroidPhoto(widgetId: String, uri: Uri) {
        viewModelScope.launch {
            val saved = PolaroidPhotoStorage.saveFromUri(appContext, widgetId, uri)
            if (saved == null) {
                showBanner("相片读取或保存失败，请重试")
                return@launch
            }
            val (fileName, _) = saved
            when (
                workspaceExecutor.execute { state ->
                    val target = state.widgets.firstOrNull { it.id == widgetId }
                        ?: return@execute WorkspaceMutationPlan(nextState = state, changed = false)
                    val next = state.copy(
                        widgets = state.widgets.map { w ->
                            if (w.id == widgetId) w.copy(polaroidPhotoFileName = fileName) else w
                        }
                    )
                    WorkspaceMutationPlan(
                        nextState = next,
                        changed = target.polaroidPhotoFileName != fileName
                    )
                }
            ) {
                is WorkspaceMutationResult.Committed,
                is WorkspaceMutationResult.NoOp -> {
                    _polaroidPhotoVersion.value = System.currentTimeMillis()
                    showBanner("已冲印新相片至拍立得相框")
                }
                is WorkspaceMutationResult.PersistFailed -> {
                    showBanner("拍立得相片记录保存失败，请重试")
                }
            }
        }
    }

    fun cyclePolaroidRenderMode(widgetId: String) {
        var nextModeLabel = ""
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) {
                            val next = w.polaroidRenderMode.next()
                            nextModeLabel = next.label
                            w.copy(polaroidRenderMode = next)
                        } else w
                    }
                )
            },
            onCommitted = {
                if (nextModeLabel.isNotEmpty()) {
                    showBanner("拍立得质感切换：$nextModeLabel")
                }
            }
        )
    }

    fun updatePolaroidCaption(widgetId: String, caption: String) {
        val clean = caption.trim().ifEmpty { "PAPERMATRIX // INSTANT FILM" }
        updateWorkspaceAsync(
            transform = { state ->
                state.copy(
                    widgets = state.widgets.map { w ->
                        if (w.id == widgetId) w.copy(polaroidCaption = clean) else w
                    }
                )
            }
        )
    }

    private fun buildBoardTabLabel(title: String, boardNumber: Int): String {
        val asciiPrefix = title.filter { it.isLetterOrDigit() && it.code < 128 }.uppercase().take(4)
        if (asciiPrefix.length >= 2) return asciiPrefix
        val cjkPrefix = title.trim().take(2)
        return if (cjkPrefix.isNotEmpty()) cjkPrefix else "B.${boardNumber.toString().padStart(2, '0')}"
    }

    // ==================== 牛皮纸档案袋 CRUD ====================

    fun renameKraftFolder(folderId: Int, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            folderDao.renameFolder(folderId, trimmed)
            showBanner("档案袋已重命名为「$trimmed」")
        }
    }

    fun addAppToKraftFolder(folderId: Int, packageName: String, appLabel: String? = null) {
        viewModelScope.launch {
            folderDao.addAppToFolder(FolderAppCrossRef(folderId = folderId, packageName = packageName))
            showBanner("已归档 ${appLabel ?: packageName} 至档案袋 NO.0$folderId")
        }
    }

    fun removeAppFromKraftFolder(folderId: Int, packageName: String) {
        viewModelScope.launch {
            folderDao.removeAppFromFolder(folderId, packageName)
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun dismissBanner() {
        _toastBanner.value = null
    }

    // ==================== 内部后台轮询与初始化 ====================

    private fun observeMessagesForReplySession() {
        viewModelScope.launch {
            messages.collect { latestList ->
                _quickReplyState.value = replyController.onMessagesUpdated(
                    messages = latestList,
                    snapshotProvider = NotificationBridge::getLiveSnapshot
                )
            }
        }
    }

    private fun observeWeatherSelection() {
        viewModelScope.launch {
            preferences
                .map { it.selectedCityId }
                .distinctUntilChanged()
                .collect { cityId ->
                    val cached = weatherService.loadCachedWeather(cityId)
                    if (cached != null) {
                        _selectedWeatherCity.value = cached
                    } else if (cityId != LiveWeatherService.AUTO_CITY_ID) {
                        _selectedWeatherCity.value = OfflineWeatherCatalog.findById(cityId)
                    }
                    requestWeatherFetch(cityId = cityId, forceRefresh = false, showFeedback = false)
                }
        }
    }

    private fun startWeatherPeriodicRefresh() {
        viewModelScope.launch {
            while (isActive) {
                delay(LiveWeatherService.CACHE_TTL_MS)
                requestWeatherFetch(
                    cityId = preferences.value.selectedCityId,
                    forceRefresh = false,
                    showFeedback = false
                )
            }
        }
    }

    private fun requestWeatherFetch(
        cityId: String,
        forceRefresh: Boolean,
        showFeedback: Boolean
    ) {
        weatherFetchJob?.cancel()
        weatherFetchJob = viewModelScope.launch {
            _isRefreshingWeather.value = true
            try {
                val result = weatherService.fetchLiveWeather(cityId = cityId, forceRefresh = forceRefresh)
                result.onSuccess { liveCity ->
                    _selectedWeatherCity.value = liveCity
                    if (showFeedback) {
                        showBanner("已更新实时天气：${liveCity.nameCn} ${liveCity.temperatureC}°C")
                    }
                }.onFailure { err ->
                    if (err !is kotlinx.coroutines.CancellationException) appContext.runJournal.event("天气更新失败 ${err.javaClass.simpleName}")
                    if (showFeedback) {
                        showBanner(err.message ?: "网络异常，已保留上次气象数据")
                    }
                }
            } finally {
                _isRefreshingWeather.value = false
            }
        }
    }

    private fun startClockTicker() {
        viewModelScope.launch {
            while (isActive) {
                _currentTimeMillis.value = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }

    private fun startTelemetryTicker() {
        viewModelScope.launch {
            while (isActive) {
                _telemetry.value = SystemTelemetryReader.capture(appContext)
                delay(5_000L)
            }
        }
    }

    private fun startMusicTicker() {
        viewModelScope.launch {
            while (isActive) {
                val live = mediaBridge.pollSystemMediaState()
                if (live != null) {
                    _musicState.value = live
                } else {
                    val cur = _musicState.value
                    if (cur.isLiveSystemSession) {
                        _musicState.value = mediaBridge.createDemoTrackState(0, isPlaying = false, positionMs = 42_000L)
                    } else if (cur.isPlaying) {
                        val nextPos = cur.positionMs + 1_000L
                        _musicState.value = if (nextPos >= cur.durationMs) {
                            mediaBridge.createDemoTrackState(cur.demoTrackIndex + 1, isPlaying = true, positionMs = 0L)
                        } else {
                            cur.copy(positionMs = nextPos)
                        }
                    }
                }
                delay(1_000L)
            }
        }
    }

    private fun refreshMediaNow() {
        viewModelScope.launch {
            val live = mediaBridge.pollSystemMediaState()
            if (live != null) {
                _musicState.value = live
            } else if (_musicState.value.isLiveSystemSession) {
                _musicState.value = mediaBridge.createDemoTrackState(0, isPlaying = false, positionMs = 42_000L)
            }
        }
    }

    private fun pollMediaOnce() {
        viewModelScope.launch {
            delay(250L)
            refreshMediaNow()
        }
    }

    /** 首次安装时自动创建 3 只默认牛皮纸档案袋，并智能分配本机已有应用便于开箱体验 */
    private suspend fun seedInitialFoldersIfNeeded(apps: List<InstalledAppInfo>) {
        if (folderDao.folderCount() > 0) return

        val defaultFolders = listOf(
            KraftFolderEntity(id = 1, serialCode = "NO.01", title = "社交通讯", sortOrder = 0),
            KraftFolderEntity(id = 2, serialCode = "NO.02", title = "影音游戏", sortOrder = 1),
            KraftFolderEntity(id = 3, serialCode = "NO.03", title = "效率工具", sortOrder = 2)
        )
        folderDao.upsertFolders(defaultFolders)

        if (apps.isEmpty()) return

        val socialKeywords = listOf("dialer", "phone", "messaging", "mms", "contacts", "mail", "chat", "mm", "qq", "telegram")
        val mediaKeywords = listOf("music", "youtube", "photos", "gallery", "camera", "video", "game", "play", "spotify", "media")
        val utilityKeywords = listOf("settings", "chrome", "browser", "calendar", "deskclock", "clock", "calculator", "files", "documents", "maps")

        val assigned = mutableSetOf<String>()

        fun assignMatches(folderId: Int, keywords: List<String>) {
            val matched = apps.filter { app ->
                val lower = "${app.packageName} ${app.label}".lowercase()
                keywords.any { lower.contains(it) }
            }.take(6)
            matched.forEach { app ->
                assigned += app.packageName
                viewModelScope.launch {
                    folderDao.addAppToFolder(FolderAppCrossRef(folderId, app.packageName))
                }
            }
        }

        assignMatches(1, socialKeywords)
        assignMatches(2, mediaKeywords)
        assignMatches(3, utilityKeywords)

        val remaining = apps.filterNot { it.packageName in assigned }.ifEmpty { apps }
        val allExisting = folderDao.observeFolderApps().first()
        for (folderId in 1..3) {
            val count = allExisting.count { it.folderId == folderId }
            if (count < 3) {
                val slice = remaining.drop((folderId - 1) * 3).take(4).ifEmpty { apps.take(3) }
                slice.forEach { app ->
                    folderDao.addAppToFolder(FolderAppCrossRef(folderId, app.packageName))
                }
            }
        }
    }

    private fun showBanner(message: String) {
        _toastBanner.value = message
        viewModelScope.launch {
            delay(3_200L)
            if (_toastBanner.value == message) {
                _toastBanner.value = null
            }
        }
    }
}
