package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppIconStyle
import com.example.data.model.AutoLockTimeout
import com.example.data.model.BoardWorkspaceState
import com.example.data.model.LauncherPreferences
import com.example.data.model.MusicCoverRenderMode
import com.example.data.model.MusicCoverSourceMode
import com.example.data.model.PrintThemeId
import com.example.data.model.PrivacyMaskStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.launcherDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "papermatrix_preferences"
)

/**
 * 基于 Jetpack DataStore 的桌面轻量偏好仓储。
 * 持久化印刷配色主题、隐私遮蔽策略、自动锁时长、图标风格、气象城市、底部 4 槽位 Dock 映射，
 * 以及活页式自定义页面与方格贴板组件布局。
 */
class PreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_ID = stringPreferencesKey("theme_id")
        val PRIVACY_STYLE = stringPreferencesKey("privacy_mask_style")
        val AUTO_LOCK_TIMEOUT = stringPreferencesKey("auto_lock_timeout")
        val SCREEN_OFF_LOCK = booleanPreferencesKey("screen_off_auto_lock")
        val ICON_STYLE = stringPreferencesKey("app_icon_style")
        val MUSIC_COVER_MODE = stringPreferencesKey("music_cover_mode")
        val MUSIC_COVER_SOURCE_MODE = stringPreferencesKey("music_cover_source_mode")
        val WEATHER_CITY = stringPreferencesKey("weather_city_id")
        val DOCK_SLOT_0 = stringPreferencesKey("dock_slot_0")
        val DOCK_SLOT_1 = stringPreferencesKey("dock_slot_1")
        val DOCK_SLOT_2 = stringPreferencesKey("dock_slot_2")
        val DOCK_SLOT_3 = stringPreferencesKey("dock_slot_3")
        val BOARD_WORKSPACE_JSON = stringPreferencesKey("board_workspace_json")
    }

    val preferencesFlow: Flow<LauncherPreferences> = context.launcherDataStore.data.map { prefs ->
        LauncherPreferences(
            themeId = prefs[Keys.THEME_ID]?.let { runCatching { PrintThemeId.valueOf(it) }.getOrNull() }
                ?: PrintThemeId.MATTE_WHITE,
            privacyMaskStyle = prefs[Keys.PRIVACY_STYLE]?.let { runCatching { PrivacyMaskStyle.valueOf(it) }.getOrNull() }
                ?: PrivacyMaskStyle.TRACING_PAPER_BLUR,
            autoLockTimeout = prefs[Keys.AUTO_LOCK_TIMEOUT]?.let { runCatching { AutoLockTimeout.valueOf(it) }.getOrNull() }
                ?: AutoLockTimeout.SEC_30,
            screenOffAutoLock = prefs[Keys.SCREEN_OFF_LOCK] ?: true,
            appIconStyle = prefs[Keys.ICON_STYLE]?.let { runCatching { AppIconStyle.valueOf(it) }.getOrNull() }
                ?: AppIconStyle.MONOCHROME_DOT_MATRIX,
            musicCoverRenderMode = prefs[Keys.MUSIC_COVER_MODE]?.let { runCatching { MusicCoverRenderMode.valueOf(it) }.getOrNull() }
                ?: MusicCoverRenderMode.HALFTONE_DOTS,
            musicCoverSourceMode = prefs[Keys.MUSIC_COVER_SOURCE_MODE]?.let { runCatching { MusicCoverSourceMode.valueOf(it) }.getOrNull() }
                ?: MusicCoverSourceMode.AUTO,
            selectedCityId = prefs[Keys.WEATHER_CITY] ?: "beijing",
            dockCustomPackages = listOf(
                prefs[Keys.DOCK_SLOT_0] ?: "",
                prefs[Keys.DOCK_SLOT_1] ?: "",
                prefs[Keys.DOCK_SLOT_2] ?: "",
                prefs[Keys.DOCK_SLOT_3] ?: ""
            )
        )
    }

    val boardWorkspaceFlow: Flow<BoardWorkspaceState> = context.launcherDataStore.data.map { prefs ->
        BoardWorkspaceCodec.decode(prefs[Keys.BOARD_WORKSPACE_JSON])
    }

    suspend fun setTheme(themeId: PrintThemeId) {
        context.launcherDataStore.edit { it[Keys.THEME_ID] = themeId.name }
    }

    suspend fun setPrivacyMaskStyle(style: PrivacyMaskStyle) {
        context.launcherDataStore.edit { it[Keys.PRIVACY_STYLE] = style.name }
    }

    suspend fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        context.launcherDataStore.edit { it[Keys.AUTO_LOCK_TIMEOUT] = timeout.name }
    }

    suspend fun setScreenOffAutoLock(enabled: Boolean) {
        context.launcherDataStore.edit { it[Keys.SCREEN_OFF_LOCK] = enabled }
    }

    suspend fun setAppIconStyle(style: AppIconStyle) {
        context.launcherDataStore.edit { it[Keys.ICON_STYLE] = style.name }
    }

    suspend fun setMusicCoverRenderMode(mode: MusicCoverRenderMode) {
        context.launcherDataStore.edit { it[Keys.MUSIC_COVER_MODE] = mode.name }
    }

    suspend fun setMusicCoverSourceMode(mode: MusicCoverSourceMode) {
        context.launcherDataStore.edit { it[Keys.MUSIC_COVER_SOURCE_MODE] = mode.name }
    }

    suspend fun setSelectedCity(cityId: String) {
        context.launcherDataStore.edit { it[Keys.WEATHER_CITY] = cityId }
    }

    suspend fun setDockSlotPackage(slotIndex: Int, packageName: String) {
        val key = when (slotIndex) {
            0 -> Keys.DOCK_SLOT_0
            1 -> Keys.DOCK_SLOT_1
            2 -> Keys.DOCK_SLOT_2
            3 -> Keys.DOCK_SLOT_3
            else -> return
        }
        context.launcherDataStore.edit { it[key] = packageName }
    }

    suspend fun saveBoardWorkspace(state: BoardWorkspaceState) {
        context.launcherDataStore.edit {
            it[Keys.BOARD_WORKSPACE_JSON] = BoardWorkspaceCodec.encode(state)
        }
    }
}
