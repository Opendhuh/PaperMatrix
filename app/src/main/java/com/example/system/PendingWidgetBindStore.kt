package com.example.system

import android.annotation.SuppressLint
import android.content.Context

/**
 * 待处理第三方小组件绑定持久化存储（设备本地 SharedPreferences，不参与云备份）：
 * 1. 在发起外部授权 / 配置页前同步落盘本次待处理的 `appWidgetId`，防止进程被杀或 Bundle 丢失后形成孤儿绑定；
 * 2. 同时持久化在途 `ActivityResultRegistry` 键与请求码映射，使完整 Bundle 丢失后重建的 Activity 仍能路由系统回执并执行核对清理。
 */
class PendingWidgetBindStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @SuppressLint("ApplySharedPref")
    fun recordPendingWidgetId(appWidgetId: Int) {
        if (appWidgetId < 0) return
        val updated = readPendingIdStrings().toMutableSet()
        updated += appWidgetId.toString()
        prefs.edit().putStringSet(KEY_PENDING_WIDGET_IDS, updated).commit()
    }

    @SuppressLint("ApplySharedPref")
    fun removePendingWidgetId(appWidgetId: Int) {
        if (appWidgetId < 0) return
        removePendingWidgetIds(listOf(appWidgetId))
    }

    @SuppressLint("ApplySharedPref")
    fun removePendingWidgetIds(appWidgetIds: Collection<Int>) {
        if (appWidgetIds.isEmpty()) return
        val existing = readPendingIdStrings()
        if (existing.isEmpty()) return
        val updated = existing.toMutableSet()
        var changed = false
        appWidgetIds.forEach { id ->
            if (updated.remove(id.toString())) {
                changed = true
            }
        }
        if (changed) {
            prefs.edit().putStringSet(KEY_PENDING_WIDGET_IDS, updated).commit()
        }
    }

    fun getPendingWidgetIds(): Set<Int> {
        return readPendingIdStrings()
            .mapNotNull { it.toIntOrNull() }
            .filter { it >= 0 }
            .toSet()
    }

    @SuppressLint("ApplySharedPref")
    fun saveLaunchedRegistryMapping(key: String, requestCode: Int) {
        if (key.isBlank()) return
        val keys = readLaunchedKeys().toMutableSet()
        keys += key
        prefs.edit()
            .putStringSet(KEY_LAUNCHED_REGISTRY_KEYS, keys)
            .putInt(KEY_REGISTRY_RC_PREFIX + key, requestCode)
            .commit()
    }

    @SuppressLint("ApplySharedPref")
    fun clearLaunchedRegistryMapping(key: String) {
        if (key.isBlank()) return
        val keys = readLaunchedKeys().toMutableSet()
        val removed = keys.remove(key)
        val hasRc = prefs.contains(KEY_REGISTRY_RC_PREFIX + key)
        if (removed || hasRc) {
            prefs.edit()
                .putStringSet(KEY_LAUNCHED_REGISTRY_KEYS, keys)
                .remove(KEY_REGISTRY_RC_PREFIX + key)
                .commit()
        }
    }

    @SuppressLint("ApplySharedPref")
    fun clearAllLaunchedRegistryMappings() {
        val keys = readLaunchedKeys()
        if (keys.isEmpty()) return
        val editor = prefs.edit().remove(KEY_LAUNCHED_REGISTRY_KEYS)
        keys.forEach { key -> editor.remove(KEY_REGISTRY_RC_PREFIX + key) }
        editor.commit()
    }

    fun getLaunchedRegistryMappings(): Map<String, Int> {
        val keys = readLaunchedKeys()
        if (keys.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Int>()
        keys.forEach { key ->
            val rcKey = KEY_REGISTRY_RC_PREFIX + key
            if (prefs.contains(rcKey)) {
                result[key] = prefs.getInt(rcKey, -1)
            }
        }
        return result
    }

    private fun readPendingIdStrings(): Set<String> {
        return prefs.getStringSet(KEY_PENDING_WIDGET_IDS, null)?.toSet().orEmpty()
    }

    private fun readLaunchedKeys(): Set<String> {
        return prefs.getStringSet(KEY_LAUNCHED_REGISTRY_KEYS, null)?.toSet().orEmpty()
    }

    companion object {
        const val PREFS_NAME = "papermatrix_pending_widget_binds"
        private const val KEY_PENDING_WIDGET_IDS = "pending_widget_ids"
        private const val KEY_LAUNCHED_REGISTRY_KEYS = "launched_registry_keys"
        private const val KEY_REGISTRY_RC_PREFIX = "registry_rc_"
    }
}
