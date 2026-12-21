package com.example.system

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

data class HomeStatus(
    val roleHeld: Boolean? = null,
    val resolvedPackage: String? = null,
    val isDefault: Boolean = false,
    val lastHomeMillis: Long = 0L
)

object HomeLauncher {
    private const val PREFS = "papermatrix_home_delivery"
    private const val LAST_HOME = "last_home_millis"

    @Volatile private var lastDeliveryInProcess: Long? = null

    fun isHomeIntent(intent: Intent?): Boolean =
        intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)

    fun recordDelivery(context: Context) {
        val now = System.currentTimeMillis()
        lastDeliveryInProcess = now
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(LAST_HOME, now).apply()
    }

    fun read(context: Context): HomeStatus {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        @Suppress("DEPRECATION")
        val resolved = context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        val held = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val roles = context.getSystemService(RoleManager::class.java)
                roles?.takeIf { it.isRoleAvailable(RoleManager.ROLE_HOME) }?.isRoleHeld(RoleManager.ROLE_HOME)
            } catch (_: SecurityException) {
                null
            }
        } else null
        val last = lastDeliveryInProcess ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST_HOME, 0L)
        return HomeStatus(held, resolved, held ?: (resolved == context.packageName), last)
    }

    /** Read the system's own process-exit history only when the settings drawer is opened. */
    fun recentAbnormalExit(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "本机不支持查询"
        val manager = context.getSystemService(ActivityManager::class.java) ?: return "无法读取"
        val history = try {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 8)
        } catch (_: SecurityException) {
            return "系统限制读取"
        }
        for (exit in history) {
            if (exit.processName != Application.getProcessName()) continue
            val reason = when (exit.reason) {
                ApplicationExitInfo.REASON_CRASH -> "应用崩溃"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "原生崩溃"
                ApplicationExitInfo.REASON_ANR -> "应用无响应"
                else -> continue
            }
            val time = android.text.format.DateFormat.format("MM-dd HH:mm:ss", exit.timestamp)
            return "$time · $reason"
        }
        return "最近记录中未发现"
    }

    fun createRoleRequest(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val roles = context.getSystemService(RoleManager::class.java) ?: return null
        if (!roles.isRoleAvailable(RoleManager.ROLE_HOME) || roles.isRoleHeld(RoleManager.ROLE_HOME)) return null
        return roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
    }
}
