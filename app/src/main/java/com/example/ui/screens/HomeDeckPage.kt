package com.example.ui.screens

import android.Manifest
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import com.example.data.model.DockActionType
import com.example.data.model.DockSlotConfig
import com.example.data.model.HomeCardId
import com.example.data.model.InstalledAppInfo
import com.example.data.model.LauncherPreferences
import com.example.data.model.MessageChannel
import com.example.data.model.MessageReceiptItem
import com.example.data.model.MusicCoverRenderMode
import com.example.data.model.MusicCoverSourceMode
import com.example.data.model.MusicTrackState
import com.example.data.model.OfflineWeatherCatalog
import com.example.data.model.PaperTiltState
import com.example.data.model.PrivacyMaskStyle
import com.example.data.model.WeatherCity
import com.example.system.AppInventoryManager
import com.example.system.LiveWeatherService
import com.example.system.PrivacyRedactionPolicy
import com.example.system.QuickReplySessionState
import com.example.ui.components.AsciiProgressBar
import com.example.ui.components.DotMatrixClock
import com.example.ui.components.DotMatrixDockIcon
import com.example.ui.components.DotMatrixWeatherIcon
import com.example.ui.components.DotMatrixWorldMap
import com.example.ui.components.HighResAlbumCoverRenderer
import com.example.ui.components.PrivacyMaskedBlock
import com.example.ui.components.SteppedThreeCardDeck
import com.example.ui.components.coatedPaperCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import com.example.ui.theme.SpaceGroteskFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * 首屏（中页）：三张纵向阶梯堆叠的高克重铜版纸大圆角卡片 + 底部极简 4 入口 Dock。
 */
@Composable
fun HomeDeckPage(
    deckOrder: List<HomeCardId>,
    currentTimeMillis: Long,
    weatherCity: WeatherCity,
    isRefreshingWeather: Boolean,
    messages: List<MessageReceiptItem>,
    isMessagesLocked: Boolean,
    quickReplyState: QuickReplySessionState,
    musicState: MusicTrackState,
    customMusicCover: Bitmap?,
    customCoverVersion: Long,
    preferences: LauncherPreferences,
    dockSlots: List<DockSlotConfig>,
    inventoryManager: AppInventoryManager,
    tiltState: PaperTiltState,
    pageScrollBias: Float,
    onBringCardToFront: (HomeCardId) -> Unit,
    onCycleDeck: (Boolean) -> Unit,
    onSelectCity: (String) -> Unit,
    onCycleCity: () -> Unit,
    onRefreshWeather: () -> Unit,
    onTogglePrivacyLock: () -> Unit,
    onLockMessagesDoubleTap: () -> Unit,
    onReplyDraftChanged: (String) -> Unit,
    onSelectReplyTarget: (MessageReceiptItem) -> Unit,
    onReleaseReplyTargetPin: () -> Unit,
    onDismissReplyNotice: () -> Unit,
    onSendReply: () -> Unit,
    onOpenChatFallback: (MessageChannel, String?) -> Unit,
    onToggleMusicPlay: () -> Unit,
    onSkipMusicNext: () -> Unit,
    onSkipMusicPrev: () -> Unit,
    onSeekMusic: (Float) -> Unit,
    onToggleMusicCoverMode: () -> Unit,
    onRequestPickCustomMusicCover: () -> Unit,
    onSelectMusicCoverSourceMode: (MusicCoverSourceMode) -> Unit,
    onClearCustomMusicCover: () -> Unit,
    onDockSlotClick: (DockSlotConfig) -> Unit,
    onRequestCustomizeDockSlot: (DockSlotConfig) -> Unit,
    onOpenSettingsDrawer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalPrintPalette.current
    var dragSheen by remember { mutableFloatStateOf(0f) }
    var showCityPicker by remember { mutableStateOf(false) }

    val launchCustomCoverPicker = onRequestPickCustomMusicCover

    // 前台定位权限请求（授权后优先使用 GPS/网络定位，拒绝时自动降级免 Key IP 定位）
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        onSelectCity(LiveWeatherService.AUTO_CITY_ID)
        onRefreshWeather()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { onOpenSettingsDrawer() })
            }
            .padding(horizontal = 14.dp)
    ) {
        // 中央三卡阶梯叠层区域（底层 -1.6°/-5dp、中层 +1.2°/+4dp，活跃顶层自动弹簧回正 0°/0dp）
        SteppedThreeCardDeck(
            orderedIds = deckOrder,
            onBringToFront = onBringCardToFront,
            onCycleDeck = onCycleDeck,
            onDragSheenChanged = { dragSheen = it },
            backTiltDeg = -1.6f,
            midTiltDeg = 1.2f,
            backShiftX = (-5).dp,
            midShiftX = 4.dp,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { cardId, stackRank, isFront, peekHeight, onPullToFront ->
            val cardSlotIndex = cardId.defaultIndex
            val cardHierarchy = palette.coatedCardHierarchyAt(cardSlotIndex)
            val paperColor = cardHierarchy.paperSurface
            val inkColor = cardHierarchy.primaryInk
            val secondaryInk = cardHierarchy.secondaryInk
            val spotColor = cardHierarchy.spotInk
            val onSpotColor = cardHierarchy.onSpotInk
            val depthShadow = when (stackRank) {
                0 -> 0.60f
                1 -> 0.94f
                else -> 1.34f
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .coatedPaperCard(
                        paperColor = paperColor,
                        palette = palette,
                        tiltState = tiltState,
                        gestureSheenBias = pageScrollBias + dragSheen,
                        cornerRadius = 28.dp,
                        shadowElevationDepth = depthShadow,
                        grainSeed = 19 + cardSlotIndex * 31
                    )
                    .clip(RoundedCornerShape(28.dp))
            ) {
                when (cardId) {
                    HomeCardId.CLOCK_MAP_WEATHER -> ClockMapWeatherCard(
                        isFront = isFront,
                        peekHeight = peekHeight,
                        currentTimeMillis = currentTimeMillis,
                        city = weatherCity,
                        isRefreshingWeather = isRefreshingWeather,
                        inkColor = inkColor,
                        secondaryInk = secondaryInk,
                        spotColor = spotColor,
                        onPullToFront = onPullToFront,
                        onOpenCityPicker = { showCityPicker = true },
                        onQuickCycleCity = onCycleCity,
                        onRefreshWeather = onRefreshWeather
                    )

                    HomeCardId.MESSAGES_RECEIPT -> MessageReceiptCard(
                        isFront = isFront,
                        peekHeight = peekHeight,
                        messages = messages,
                        isLocked = isMessagesLocked,
                        quickReplyState = quickReplyState,
                        maskStyle = preferences.privacyMaskStyle,
                        paperColor = paperColor,
                        inkColor = inkColor,
                        secondaryInk = secondaryInk,
                        spotColor = spotColor,
                        onPullToFront = onPullToFront,
                        onTogglePrivacyLock = onTogglePrivacyLock,
                        onDoubleTapLock = onLockMessagesDoubleTap,
                        onReplyDraftChanged = onReplyDraftChanged,
                        onSelectReplyTarget = onSelectReplyTarget,
                        onReleaseReplyTargetPin = onReleaseReplyTargetPin,
                        onDismissReplyNotice = onDismissReplyNotice,
                        onSendReply = onSendReply,
                        onOpenChatFallback = onOpenChatFallback
                    )

                    HomeCardId.MUSIC_PLAYER -> MusicPlayerCard(
                        isFront = isFront,
                        peekHeight = peekHeight,
                        musicState = musicState,
                        customCoverBitmap = customMusicCover,
                        customCoverVersion = customCoverVersion,
                        coverMode = preferences.musicCoverRenderMode,
                        coverSourceMode = preferences.musicCoverSourceMode,
                        paperColor = paperColor,
                        inkColor = inkColor,
                        secondaryInk = secondaryInk,
                        spotColor = spotColor,
                        onSpotColor = onSpotColor,
                        onPullToFront = onPullToFront,
                        onTogglePlay = onToggleMusicPlay,
                        onSkipNext = onSkipMusicNext,
                        onSkipPrev = onSkipMusicPrev,
                        onSeek = onSeekMusic,
                        onToggleCoverMode = onToggleMusicCoverMode,
                        onPickCustomImage = launchCustomCoverPicker,
                        onSelectCoverSourceMode = { mode ->
                            if (mode == MusicCoverSourceMode.CUSTOM && customMusicCover == null) {
                                launchCustomCoverPicker()
                            } else {
                                onSelectMusicCoverSourceMode(mode)
                            }
                        },
                        onClearCustomImage = onClearCustomMusicCover
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 底部极简 4 入口 Dock（点击设置直达系统设置；长按任意槽位自由换绑，长按默认设置槽位呼出半屏抽屉）
        MinimalPaperDock(
            slots = dockSlots,
            inventoryManager = inventoryManager,
            onSlotClick = onDockSlotClick,
            onSlotLongClick = { slot ->
                if (slot.actionType == DockActionType.SETTINGS) {
                    onOpenSettingsDrawer()
                } else {
                    onRequestCustomizeDockSlot(slot)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 10.dp)
        )
    }

    // 实时定位与多城市选择弹窗
    if (showCityPicker) {
        CityPickerDialog(
            selectedCityId = preferences.selectedCityId,
            activeWeatherCity = weatherCity,
            onRequestAutoLocation = {
                showCityPicker = false
                locationPermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    )
                )
            },
            onSelect = {
                onSelectCity(it)
                showCityPicker = false
            },
            onDismiss = { showCityPicker = false }
        )
    }
}

// ==================== 卡片 1：点阵时钟 + 世界地图 + 实时联网天气 ====================

@Composable
private fun ClockMapWeatherCard(
    isFront: Boolean,
    peekHeight: Dp,
    currentTimeMillis: Long,
    city: WeatherCity,
    isRefreshingWeather: Boolean,
    inkColor: Color,
    secondaryInk: Color,
    spotColor: Color,
    onPullToFront: () -> Unit,
    onOpenCityPicker: () -> Unit,
    onQuickCycleCity: () -> Unit,
    onRefreshWeather: () -> Unit
) {
    val cityTz = remember(city.timeZoneId, city.isAutoLocated) {
        if (city.timeZoneId.isBlank()) TimeZone.getDefault() else TimeZone.getTimeZone(city.timeZoneId)
    }
    val timeText = remember(currentTimeMillis / 1000L, city.timeZoneId) {
        SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = cityTz }.format(Date(currentTimeMillis))
    }
    val dateLine = remember(currentTimeMillis / 60_000L, city.timeZoneId) {
        SimpleDateFormat("yyyy.MM.dd  EEE", Locale.CHINA).apply { timeZone = cityTz }.format(Date(currentTimeMillis))
    }
    val colonVisible = ((currentTimeMillis / 1000L) % 2L) == 0L
    val coordLabel = remember(city.latitude, city.longitude) {
        val ns = if (city.latitude >= 0.0) "N" else "S"
        val ew = if (city.longitude >= 0.0) "E" else "W"
        String.format(Locale.US, "%.1f°%s %.1f°%s", abs(city.latitude), ns, abs(city.longitude), ew)
    }

    if (!isFront) {
        // 堆叠露边态：紧凑点阵时间 + 当前温度（强制单行不换行）与迷你点阵天气图标
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(peekHeight)
                .clickable(onClick = onPullToFront)
                .testTag("card_clock_peek")
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DotMatrixClock(
                    timeText = timeText,
                    inkColor = inkColor,
                    spotColor = spotColor,
                    dotSize = 2.4.dp,
                    dotGap = 0.9.dp,
                    colonVisible = colonVisible
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (city.isAutoLocated) "01 // ◎ ${city.nameCn}" else "01 // ${city.nameEn}",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = dateLine,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.5.sp,
                        color = secondaryInk.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onQuickCycleCity)
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                DotMatrixWeatherIcon(
                    condition = city.condition,
                    inkColor = inkColor,
                    spotColor = spotColor,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = "${city.temperatureC}°",
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp,
                    color = inkColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                    modifier = Modifier.widthIn(min = 36.dp)
                )
            }
        }
    } else {
        // 顶层展开态：紧凑垂直排版，确保底部 5 时段气温与 HUM/WND 完整露出、永不遮挡裁切
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("card_clock_expanded")
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 顶栏印章与城市切换芯片
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "NO.01 // CHRONO MATRIX",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp,
                    color = secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(inkColor.copy(alpha = 0.08f))
                        .border(0.75.dp, inkColor.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenCityPicker)
                        .testTag("weather_city_selector")
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (city.isAutoLocated) {
                            "[◎ ${city.nameCn}] ▾"
                        } else {
                            "[${city.nameCn} · ${city.nameEn}] ▾"
                        },
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = inkColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 大号点阵时钟 + 日期星期与经纬度
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                DotMatrixClock(
                    timeText = timeText,
                    inkColor = inkColor,
                    spotColor = spotColor,
                    dotSize = 4.2.dp,
                    dotGap = 1.4.dp,
                    colonVisible = colonVisible
                )
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = dateLine,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        color = inkColor,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = coordLabel,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        color = secondaryInk,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 高精度圆形点阵世界地图（116×52 矢量光栅采样 + 实时 UTC 晨昏线与定位红点）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenCityPicker)
                    .testTag("world_map_section")
            ) {
                DotMatrixWorldMap(
                    city = city,
                    currentTimeMillis = currentTimeMillis,
                    inkColor = inkColor,
                    spotColor = spotColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(124.dp)
                )
                Spacer(modifier = Modifier.height(5.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "DAY/NIGHT SOLAR TERMINATOR",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 8.sp,
                        letterSpacing = 1.4.sp,
                        color = secondaryInk.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "• ${city.nameEn}",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 8.sp,
                        letterSpacing = 1.4.sp,
                        color = spotColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(7.dp))

            // 实时气象数据区（点击手动刷新 Open-Meteo 实时天气，左右明确间距防碰撞）
            HorizontalDivider(color = inkColor.copy(alpha = 0.14f), thickness = 0.75.dp)
            Spacer(modifier = Modifier.height(7.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onRefreshWeather)
                    .testTag("weather_refresh_area")
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DotMatrixWeatherIcon(
                        condition = city.condition,
                        inkColor = inkColor,
                        spotColor = spotColor,
                        modifier = Modifier.size(36.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${city.temperatureC}°C",
                                fontFamily = SpaceGroteskFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 23.sp,
                                color = inkColor,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = "${city.condition.label} ${city.lowC}°/${city.highC}°",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.5.sp,
                                color = secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .padding(bottom = 2.dp)
                            )
                        }
                        Text(
                            text = if (isRefreshingWeather) "正在同步实时气象数据…" else city.forecastSummary,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.5.sp,
                            color = if (isRefreshingWeather) spotColor else secondaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "HUM ${city.humidityPercent}%",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        color = secondaryInk,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "WND ${city.windKmh}KMH",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        color = secondaryInk,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = when {
                            isRefreshingWeather -> "↻ 同步中"
                            city.isLiveData -> "↻ LIVE"
                            else -> "↻ 点击刷新"
                        },
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 8.sp,
                        color = if (city.isLiveData || isRefreshingWeather) spotColor else secondaryInk.copy(alpha = 0.7f),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 紧凑 5 时段实时气温纸条（垂直留白克制，确保底部完整露出不裁切）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(inkColor.copy(alpha = 0.05f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                city.hourlyPreview.take(5).forEach { (hour, temp) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = hour,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 8.5.sp,
                            color = secondaryInk,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = "${temp}°",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = inkColor,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

// ==================== 卡片 2：QQ / 微信快捷回复回执卡 + 隐私遮蔽 ====================

@Composable
private fun MessageReceiptCard(
    isFront: Boolean,
    peekHeight: Dp,
    messages: List<MessageReceiptItem>,
    isLocked: Boolean,
    quickReplyState: QuickReplySessionState,
    maskStyle: PrivacyMaskStyle,
    paperColor: Color,
    inkColor: Color,
    secondaryInk: Color,
    spotColor: Color,
    onPullToFront: () -> Unit,
    onTogglePrivacyLock: () -> Unit,
    onDoubleTapLock: () -> Unit,
    onReplyDraftChanged: (String) -> Unit,
    onSelectReplyTarget: (MessageReceiptItem) -> Unit,
    onReleaseReplyTargetPin: () -> Unit,
    onDismissReplyNotice: () -> Unit,
    onSendReply: () -> Unit,
    onOpenChatFallback: (MessageChannel, String?) -> Unit
) {
    val latest = messages.firstOrNull()
    val unreadCount = remember(messages) { messages.count { it.isUnread && !it.isOutgoing } }
    val activeReplyTarget = quickReplyState.pinnedTarget

    if (!isFront) {
        // 堆叠露边态：锁定态严格使用纯占位内容，严禁泄露发送人或正文给视觉界面及读屏服务
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(peekHeight)
                .clickable(onClick = onPullToFront)
                .testTag("card_messages_peek")
                .padding(start = 20.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (isLocked) {
                            Modifier.clearAndSetSemantics {
                                contentDescription = PrivacyRedactionPolicy.lockedAccessibilityLabel(maskStyle)
                            }
                        } else {
                            Modifier
                        }
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 印刷专色未读点阵提示点
                if (unreadCount > 0) {
                    Canvas(modifier = Modifier.size(12.dp)) {
                        drawCircle(color = spotColor, radius = 4.dp.toPx())
                        drawCircle(color = spotColor.copy(alpha = 0.25f), radius = 6.dp.toPx())
                    }
                } else {
                    Canvas(modifier = Modifier.size(8.dp)) {
                        drawCircle(color = secondaryInk.copy(alpha = 0.45f), radius = 3.dp.toPx())
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    val headerTag = if (isLocked) {
                        PrivacyRedactionPolicy.peekHeaderPlaceholder(maskStyle)
                    } else {
                        latest?.let { "02 // [${it.channel.tag}] ${it.sender}" } ?: "02 // 通讯回执"
                    }
                    Text(
                        text = headerTag,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = if (isLocked) spotColor else secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    val previewText = if (isLocked) {
                        PrivacyRedactionPolicy.peekBodyPlaceholder(maskStyle)
                    } else {
                        latest?.content ?: "等待 QQ 或微信新消息…"
                    }
                    Text(
                        text = previewText,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp,
                        color = inkColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 露边快捷隐私锁开关（直接点击，不误触发抽卡）
            IconButton(
                onClick = onTogglePrivacyLock,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("peek_privacy_toggle")
            ) {
                Icon(
                    imageVector = if (isLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                    contentDescription = if (isLocked) "解除隐私遮蔽" else "开启隐私遮蔽",
                    tint = if (isLocked) spotColor else inkColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    } else {
        // 顶层展开态：双击卡片即可锁定/解锁隐私 + 真实通知回执流 + 固定收件人快捷回复栏
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("card_messages_expanded")
                .pointerInput(isLocked) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (isLocked) onTogglePrivacyLock() else onDoubleTapLock()
                        }
                    )
                }
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            // 卡片顶部：简洁标题印章 + 右侧单一隐私锁按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NO.02 // QQ · WECHAT RECEIPT",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                        letterSpacing = 0.8.sp,
                        color = secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isLocked) {
                            "隐私已锁 [${maskStyle.label}]"
                        } else {
                            "双击卡面快速上锁 · 共 ${messages.size} 条真实回执"
                        },
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.5.sp,
                        color = if (isLocked) spotColor else secondaryInk.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                IconButton(
                    onClick = onTogglePrivacyLock,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("card_privacy_lock_btn")
                ) {
                    Icon(
                        imageVector = if (isLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                        contentDescription = if (isLocked) "解除隐私遮蔽" else "开启隐私遮蔽",
                        tint = if (isLocked) spotColor else inkColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = inkColor.copy(alpha = 0.16f), thickness = 0.75.dp)
            Spacer(modifier = Modifier.height(8.dp))

            // 消息回执主体（锁定态绝不组合真实内容，Android 11/16 与 TalkBack 均不可读）
            PrivacyMaskedBlock(
                isLocked = isLocked,
                maskStyle = maskStyle,
                inkColor = inkColor,
                paperColor = paperColor,
                spotColor = spotColor,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (messages.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "WAITING FOR RECEIPTS // 等待 QQ 或微信新消息...",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 11.sp,
                            letterSpacing = 0.6.sp,
                            color = inkColor.copy(alpha = 0.78f),
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "请在桌面设置中开启系统通知使用权以实时接收",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            color = secondaryInk.copy(alpha = 0.72f),
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        items(messages.take(12), key = { it.id }) { msg ->
                            val isSelected = !msg.isOutgoing &&
                                activeReplyTarget != null &&
                                activeReplyTarget.notificationKey == msg.notificationKey &&
                                activeReplyTarget.channel == msg.channel &&
                                activeReplyTarget.sender == msg.sender
                            val timeStr = remember(msg.timestampMillis) {
                                SimpleDateFormat("HH:mm", Locale.US).format(Date(msg.timestampMillis))
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (msg.isOutgoing) inkColor.copy(alpha = 0.08f)
                                        else if (isSelected) spotColor.copy(alpha = 0.08f)
                                        else inkColor.copy(alpha = 0.035f)
                                    )
                                    .border(
                                        width = if (isSelected) 1.dp else 0.6.dp,
                                        color = if (isSelected) spotColor.copy(alpha = 0.55f) else inkColor.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        if (!msg.isOutgoing) {
                                            onSelectReplyTarget(msg)
                                        }
                                    }
                                    .padding(horizontal = 11.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "[${msg.channel.tag}]",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            color = if (msg.isOutgoing) secondaryInk else spotColor
                                        )
                                        Text(
                                            text = msg.sender,
                                            fontFamily = SpaceGroteskFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            color = inkColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (msg.isUnread && !msg.isOutgoing) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(spotColor)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (!msg.isOutgoing && !msg.hasLiveRemoteInput) "$timeStr · 已失效" else timeStr,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.sp,
                                        color = if (!msg.isOutgoing && !msg.hasLiveRemoteInput) spotColor.copy(alpha = 0.8f) else secondaryInk,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = msg.content,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = inkColor.copy(alpha = 0.92f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 解锁状态下，展示当前固定收件人标签与失败/失效保留草稿提示条
            if (!isLocked) {
                val notice = quickReplyState.notice
                if (notice != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(spotColor.copy(alpha = 0.11f))
                            .border(0.75.dp, spotColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("quick_reply_notice_bar"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = notice.message,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            lineHeight = 13.sp,
                            color = inkColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (notice.requiresReconfirmation) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "[重选会话]",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp,
                                color = spotColor,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(onClick = onReleaseReplyTargetPin)
                                    .testTag("quick_reply_reselect_btn")
                                    .padding(horizontal = 4.dp, vertical = 3.dp)
                            )
                        }
                        if (notice.fallbackChannel != null) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "[打开${notice.fallbackChannel.displayName}]",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp,
                                color = spotColor,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        onOpenChatFallback(
                                            notice.fallbackChannel,
                                            notice.fallbackNotificationKey
                                        )
                                    }
                                    .testTag("quick_reply_open_app_btn")
                                    .padding(horizontal = 4.dp, vertical = 3.dp)
                            )
                        }
                        Text(
                            text = "×",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = secondaryInk,
                            modifier = Modifier
                                .clickable(onClick = onDismissReplyNotice)
                                .padding(start = 4.dp, top = 2.dp, bottom = 2.dp)
                        )
                    }
                } else if (quickReplyState.isAwaitingRecipientSelection) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "待选择收件人 · 请点选上方列表中的目标联系人后再发送",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp,
                        color = spotColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("quick_reply_awaiting_selection_hint")
                    )
                } else if (activeReplyTarget != null && (quickReplyState.isTargetPinned || quickReplyState.draftText.isNotEmpty())) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val statusSuffix = when {
                            quickReplyState.requiresRecipientReconfirmation -> " (需重新确认)"
                            !activeReplyTarget.hasLiveRemoteInput -> " (通知已失效)"
                            else -> ""
                        }
                        Text(
                            text = "锁定收件人：[${activeReplyTarget.channel.tag}] ${activeReplyTarget.sender}$statusSuffix",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.5.sp,
                            color = if (activeReplyTarget.hasLiveRemoteInput && !quickReplyState.requiresRecipientReconfirmation) spotColor else secondaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "[重选]",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            color = secondaryInk,
                            modifier = Modifier
                                .clickable(onClick = onReleaseReplyTargetPin)
                                .testTag("quick_reply_unpin_btn")
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 底部原地快捷回复输入栏：锁定态下绝不向组合树暴露草稿文本，并彻底禁用输入与发送
            if (isLocked) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(inkColor.copy(alpha = 0.05f))
                        .border(0.8.dp, inkColor.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                        .clearAndSetSemantics {
                            contentDescription = PrivacyRedactionPolicy.lockedInputPlaceholder()
                        }
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .testTag("quick_reply_locked_bar"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = PrivacyRedactionPolicy.lockedInputPlaceholder(),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.5.sp,
                        color = secondaryInk.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = spotColor.copy(alpha = 0.75f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(inkColor.copy(alpha = 0.06f))
                        .border(0.8.dp, inkColor.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val targetLabel = when {
                        quickReplyState.isAwaitingRecipientSelection -> "请先点选上方会话确定收件人…"
                        activeReplyTarget != null -> "回复 ${activeReplyTarget.sender}…"
                        else -> "等待可回复会话…"
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        if (quickReplyState.draftText.isEmpty()) {
                            Text(
                                text = targetLabel,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                color = secondaryInk.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = quickReplyState.draftText,
                            onValueChange = onReplyDraftChanged,
                            enabled = true,
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.5.sp,
                                color = inkColor
                            ),
                            cursorBrush = SolidColor(spotColor),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = { if (quickReplyState.canSend) onSendReply() }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("quick_reply_input")
                        )
                    }

                    IconButton(
                        onClick = onSendReply,
                        enabled = quickReplyState.canSend,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("quick_reply_send_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "发送快捷回复",
                            tint = if (quickReplyState.draftText.isNotBlank()) spotColor else secondaryInk.copy(alpha = 0.5f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

// ==================== 卡片 3：声纹印版音乐播放卡 ====================

@Composable
private fun MusicPlayerCard(
    isFront: Boolean,
    peekHeight: Dp,
    musicState: MusicTrackState,
    customCoverBitmap: Bitmap?,
    customCoverVersion: Long,
    coverMode: MusicCoverRenderMode,
    coverSourceMode: MusicCoverSourceMode,
    paperColor: Color,
    inkColor: Color,
    secondaryInk: Color,
    spotColor: Color,
    onSpotColor: Color,
    onPullToFront: () -> Unit,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onSeek: (Float) -> Unit,
    onToggleCoverMode: () -> Unit,
    onPickCustomImage: () -> Unit,
    onSelectCoverSourceMode: (MusicCoverSourceMode) -> Unit,
    onClearCustomImage: () -> Unit
) {
    if (!isFront) {
        // 堆叠露边态：保留歌名 + 迷你点阵播放/暂停与下一曲按钮（直接绑定真实 MediaController 或演示曲目）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(peekHeight)
                .clickable(onClick = onPullToFront)
                .testTag("card_music_peek")
                .padding(start = 20.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "03 // ${musicState.sourceLabel}",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    color = secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${musicState.title} — ${musicState.artist}",
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = inkColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("peek_music_play_btn")
                ) {
                    Icon(
                        imageVector = if (musicState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (musicState.isPlaying) "暂停音乐" else "播放音乐",
                        tint = spotColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("peek_music_next_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "下一曲",
                        tint = inkColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    } else {
        val usingCustomCover = coverSourceMode == MusicCoverSourceMode.CUSTOM && customCoverBitmap != null
        val displayBitmap = if (usingCustomCover) customCoverBitmap else musicState.coverBitmap
        val displayArtworkKey = if (usingCustomCover) "custom_$customCoverVersion" else musicState.artworkKey

        // 顶层展开态：超高精度 116×66 半调点阵 / 112×48 ASCII 封面 + 紧凑排版防底部按钮裁切
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("card_music_expanded")
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 顶栏：序号来源 + [+ IMG] 相册入口 + RENDER 渲染模式切换
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "NO.03 // ${musicState.sourceLabel}",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.6.sp,
                    color = secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    MiniStampChip(
                        text = "[+IMG]",
                        inkColor = inkColor,
                        spotColor = spotColor,
                        onClick = onPickCustomImage,
                        testTag = "music_pick_custom_img_btn"
                    )
                    MiniStampChip(
                        text = "RENDER:${coverMode.code} ⇄",
                        inkColor = inkColor,
                        spotColor = spotColor,
                        onClick = onToggleCoverMode,
                        testTag = "music_cover_mode_toggle"
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 超高精度封面画布（116×66 半调点阵 / 112×48 精细 ASCII；单击切模式，长按相册换图）
            HighResAlbumCoverRenderer(
                bitmap = displayBitmap,
                artworkKey = displayArtworkKey,
                mode = coverMode,
                isPlaying = musicState.isPlaying,
                paperColor = paperColor,
                inkColor = inkColor,
                spotColor = spotColor,
                onToggleRenderMode = onToggleCoverMode,
                onPickCustomImage = onPickCustomImage,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
            )

            Spacer(modifier = Modifier.height(5.dp))

            // 轻量封面来源切换栏：AUTO / CUSTOM + 一键清除恢复自动同步
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CoverSourceTogglePill(
                        label = "AUTO",
                        selected = !usingCustomCover,
                        inkColor = inkColor,
                        spotColor = spotColor,
                        onSpotColor = onSpotColor,
                        onClick = { onSelectCoverSourceMode(MusicCoverSourceMode.AUTO) },
                        testTag = "music_source_auto_btn"
                    )
                    CoverSourceTogglePill(
                        label = "CUSTOM",
                        selected = usingCustomCover,
                        inkColor = inkColor,
                        spotColor = spotColor,
                        onSpotColor = onSpotColor,
                        onClick = { onSelectCoverSourceMode(MusicCoverSourceMode.CUSTOM) },
                        testTag = "music_source_custom_btn"
                    )
                }

                if (customCoverBitmap != null) {
                    Text(
                        text = "[ × 清除恢复自动 ]",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 9.5.sp,
                        letterSpacing = 0.4.sp,
                        color = secondaryInk,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onClearCustomImage)
                            .testTag("music_clear_custom_img_btn")
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                } else {
                    Text(
                        text = if (coverMode == MusicCoverRenderMode.HALFTONE_DOTS) {
                            "116×66 // 长按画面选图"
                        } else {
                            "112×48 // 长按画面选图"
                        },
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        letterSpacing = 0.5.sp,
                        color = secondaryInk.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 曲目与歌手信息
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = musicState.title,
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = inkColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${musicState.artist}  //  ${musicState.album}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(5.dp))

            // ASCII 字符进度条（支持实时 MediaSession 拖动定位与演示曲目跳转）
            AsciiProgressBar(
                progress = musicState.progressFraction,
                elapsedLabel = formatDuration(musicState.positionMs),
                totalLabel = formatDuration(musicState.durationMs),
                inkColor = inkColor,
                spotColor = spotColor,
                onSeek = onSeek
            )

            Spacer(modifier = Modifier.height(6.dp))

            // 点阵播控按钮栏（确保 PREV / PAUSE / NEXT 在卡片底部完整露出、绝不裁切）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DotControlKey(
                    icon = Icons.Rounded.SkipPrevious,
                    label = "PREV",
                    isPrimary = false,
                    inkColor = inkColor,
                    spotColor = spotColor,
                    onSpotColor = onSpotColor,
                    onClick = onSkipPrev,
                    testTag = "music_prev_btn"
                )
                DotControlKey(
                    icon = if (musicState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    label = if (musicState.isPlaying) "PAUSE" else "PLAY",
                    isPrimary = true,
                    inkColor = inkColor,
                    spotColor = spotColor,
                    onSpotColor = onSpotColor,
                    onClick = onTogglePlay,
                    testTag = "music_play_pause_btn"
                )
                DotControlKey(
                    icon = Icons.Rounded.SkipNext,
                    label = "NEXT",
                    isPrimary = false,
                    inkColor = inkColor,
                    spotColor = spotColor,
                    onSpotColor = onSpotColor,
                    onClick = onSkipNext,
                    testTag = "music_next_btn"
                )
            }
        }
    }
}

@Composable
private fun CoverSourceTogglePill(
    label: String,
    selected: Boolean,
    inkColor: Color,
    spotColor: Color,
    onSpotColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) spotColor else inkColor.copy(alpha = 0.06f))
            .border(
                width = 0.7.dp,
                color = if (selected) spotColor else inkColor.copy(alpha = 0.24f),
                shape = RoundedCornerShape(6.dp)
            )
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            letterSpacing = 0.6.sp,
            color = if (selected) onSpotColor else inkColor.copy(alpha = 0.72f)
        )
    }
}

@Composable
private fun DotControlKey(
    icon: ImageVector,
    label: String,
    isPrimary: Boolean,
    inkColor: Color,
    spotColor: Color,
    onSpotColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (isPrimary) spotColor else inkColor.copy(alpha = 0.08f))
            .border(
                width = 0.8.dp,
                color = if (isPrimary) spotColor else inkColor.copy(alpha = 0.25f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = if (isPrimary) 20.dp else 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isPrimary) onSpotColor else inkColor,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            color = if (isPrimary) onSpotColor else inkColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

// ==================== 底部极简 4 入口 Dock ====================

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MinimalPaperDock(
    slots: List<DockSlotConfig>,
    inventoryManager: AppInventoryManager,
    onSlotClick: (DockSlotConfig) -> Unit,
    onSlotLongClick: (DockSlotConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalPrintPalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(palette.dockSurface.copy(alpha = 0.94f))
            .border(0.85.dp, palette.hairline, RoundedCornerShape(22.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        slots.forEach { slot ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .combinedClickable(
                        onClick = { onSlotClick(slot) },
                        onLongClick = { onSlotLongClick(slot) }
                    )
                    .testTag("dock_slot_${slot.slotIndex}")
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val customPkg = slot.customPackageName
                if (slot.actionType == DockActionType.CUSTOM_APP && !customPkg.isNullOrBlank()) {
                    DockCustomAppDotMatrixIcon(
                        packageName = customPkg,
                        inventoryManager = inventoryManager,
                        inkColor = palette.globalInk,
                        modifier = Modifier.size(22.dp)
                    )
                } else {
                    DotMatrixDockIcon(
                        actionType = slot.actionType,
                        contentDescription = slot.label,
                        inkColor = palette.globalInk,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = slot.label,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 10.sp,
                    color = palette.globalSecondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 将换绑到 Dock 的第三方 App 图标实时转为统一单色点阵风格 */
@Composable
private fun DockCustomAppDotMatrixIcon(
    packageName: String,
    inventoryManager: AppInventoryManager,
    inkColor: Color,
    modifier: Modifier = Modifier
) {
    var matrix by remember(packageName) { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(packageName) {
        matrix = inventoryManager.getOrComputeDotMatrix(packageName)
    }
    Canvas(modifier = modifier) {
        val grid = matrix
        if (grid == null) {
            drawCircle(color = inkColor.copy(alpha = 0.35f), radius = size.minDimension * 0.25f)
            return@Canvas
        }
        val n = AppInventoryManager.DOT_GRID_SIZE
        val step = minOf(size.width / n, size.height / n)
        val maxR = step * 0.46f
        for (y in 0 until n) {
            for (x in 0 until n) {
                val density = grid[y * n + x]
                if (density > 0.12f) {
                    drawCircle(
                        color = inkColor.copy(alpha = (0.4f + density * 0.6f).coerceIn(0f, 1f)),
                        radius = maxR * (0.42f + density * 0.58f),
                        center = androidx.compose.ui.geometry.Offset((x + 0.5f) * step, (y + 0.5f) * step)
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniStampChip(
    text: String,
    inkColor: Color,
    spotColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(inkColor.copy(alpha = 0.08f))
            .border(0.75.dp, spotColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            color = inkColor
        )
    }
}

@Composable
private fun CityPickerDialog(
    selectedCityId: String,
    activeWeatherCity: WeatherCity,
    onRequestAutoLocation: () -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val isAutoSelected = selectedCityId == LiveWeatherService.AUTO_CITY_ID || activeWeatherCity.isAutoLocated
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        titleContentColor = scheme.onSurface,
        textContentColor = scheme.onSurface,
        title = {
            Text(
                text = "选择城市与实时定位",
                fontFamily = SpaceGroteskFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = LiveWeatherService.PRIVACY_DISCLOSURE_SUMMARY,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.5.sp,
                    lineHeight = 13.5.sp,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(scheme.onSurface.copy(alpha = 0.045f))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                )
                LazyColumn(
                    modifier = Modifier.height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item(key = LiveWeatherService.AUTO_CITY_ID) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isAutoSelected) scheme.primary.copy(alpha = 0.16f)
                                    else scheme.onSurface.copy(alpha = 0.06f)
                                )
                                .border(
                                    width = if (isAutoSelected) 1.dp else 0.7.dp,
                                    color = if (isAutoSelected) scheme.primary else scheme.onSurface.copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable(onClick = onRequestAutoLocation)
                                .testTag("city_picker_auto")
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "◎ 启用自动定位当前位置",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    color = if (isAutoSelected) scheme.primary else scheme.onSurface
                                )
                                Text(
                                    text = "需主动启用 · 优先系统定位，未授权时走公开 IP 定位",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 9.5.sp,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isAutoSelected) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${activeWeatherCity.temperatureC}°C",
                                    fontFamily = SpaceGroteskFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = scheme.primary
                                )
                            }
                        }
                    }

                    items(OfflineWeatherCatalog.cities, key = { it.id }) { city ->
                        val selected = !isAutoSelected && city.id == selectedCityId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) scheme.primary.copy(alpha = 0.14f)
                                    else scheme.onSurface.copy(alpha = 0.05f)
                                )
                                .clickable { onSelect(city.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${city.nameCn} // ${city.nameEn}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    color = if (selected) scheme.primary else scheme.onSurface
                                )
                                Text(
                                    text = "Open-Meteo 实时天气 · ${city.timeZoneId}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 9.5.sp,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (selected) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${activeWeatherCity.temperatureC}°C",
                                    fontFamily = SpaceGroteskFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = scheme.primary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", fontFamily = JetBrainsMonoFamily, color = scheme.primary)
            }
        }
    )
}

@Composable
internal fun DockCustomizeDialog(
    slot: DockSlotConfig,
    installedApps: List<InstalledAppInfo>,
    onSelectApp: (String, String) -> Unit,
    onRestoreDefault: () -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        titleContentColor = scheme.onSurface,
        textContentColor = scheme.onSurface,
        title = {
            Text(
                text = "自定义 Dock 槽位 #${slot.slotIndex + 1}",
                fontFamily = SpaceGroteskFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(modifier = Modifier.height(300.dp)) {
                Text(
                    text = "选择要固定的本机应用，或恢复默认入口：",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(installedApps, key = { it.packageName }) { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelectApp(app.packageName, app.label) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = app.label,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.5.sp,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "[${app.asciiCode}]",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onRestoreDefault) {
                Text("恢复默认", fontFamily = JetBrainsMonoFamily, color = scheme.primary)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontFamily = JetBrainsMonoFamily, color = scheme.onSurface)
            }
        }
    )
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", min, sec)
}
