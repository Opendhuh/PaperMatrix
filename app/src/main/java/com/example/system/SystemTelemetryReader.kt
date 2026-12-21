package com.example.system

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.example.data.model.SystemTelemetrySnapshot
import java.util.Locale

/**
 * 真实硬件遥测采集器（供「ASCII 硬件状态仪」组件使用）：
 * - 电量、充电状态、电源类型与电池温度（BatteryManager + sticky ACTION_BATTERY_CHANGED）
 * - 系统实时已用/总运行内存（ActivityManager.MemoryInfo）
 * - 机身内部存储可用/总容量（StatFs）
 */
object SystemTelemetryReader {

    fun capture(context: Context): SystemTelemetrySnapshot {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val levelFromIntent = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scaleFromIntent = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPercent = when {
            levelFromIntent >= 0 && scaleFromIntent > 0 -> ((levelFromIntent * 100f) / scaleFromIntent).toInt().coerceIn(0, 100)
            batteryManager != null -> batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
            else -> 0
        }

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val chargeSource = when {
            status == BatteryManager.BATTERY_STATUS_FULL -> "FULL"
            plugged == BatteryManager.BATTERY_PLUGGED_AC -> "CHG:AC"
            plugged == BatteryManager.BATTERY_PLUGGED_USB -> "CHG:USB"
            plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS -> "CHG:WL"
            isCharging -> "CHG"
            else -> "DIS"
        }
        val rawTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = rawTemp / 10f

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }
        val totalMem = memInfo.totalMem.coerceAtLeast(1L)
        val usedMem = (totalMem - memInfo.availMem).coerceIn(0L, totalMem)

        val (freeStorage, totalStorage) = runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            val blockSize = stat.blockSizeLong
            val total = (stat.blockCountLong * blockSize).coerceAtLeast(1L)
            val avail = (stat.availableBlocksLong * blockSize).coerceIn(0L, total)
            avail to total
        }.getOrElse { 0L to 1L }

        val model = runCatching { Build.MODEL.orEmpty().uppercase(Locale.US) }.getOrDefault("ANDROID").ifBlank { "ANDROID" }

        return SystemTelemetrySnapshot(
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            chargeSourceLabel = chargeSource,
            batteryTempC = tempC,
            usedMemBytes = usedMem,
            totalMemBytes = totalMem,
            freeStorageBytes = freeStorage,
            totalStorageBytes = totalStorage,
            deviceModel = model,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    /** 构造等宽 ASCII 进度条（如 [▓▓▓▓▓▓░░]） */
    fun formatAsciiBar(percent: Int, segments: Int = 8): String {
        val safeSegs = segments.coerceAtLeast(4)
        val clamped = percent.coerceIn(0, 100)
        val filled = ((clamped / 100f) * safeSegs + 0.35f).toInt().coerceIn(0, safeSegs)
        return "[" + "▓".repeat(filled) + "░".repeat(safeSegs - filled) + "]"
    }

    /** 格式化字节数为简洁 GB 文本（如 4.8G 或 128G） */
    fun formatGb(bytes: Long): String {
        val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 10.0) {
            String.format(Locale.US, "%.0fG", gb)
        } else {
            String.format(Locale.US, "%.1fG", gb.coerceAtLeast(0.0))
        }
    }
}
