package com.example.system

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.compose.runtime.Immutable
import com.example.data.model.WidgetGridSize
import com.example.runJournal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 系统已安装第三方小组件元数据条目 */
@Immutable
data class InstalledWidgetProviderEntry(
    val providerInfo: AppWidgetProviderInfo,
    val appLabel: String,
    val widgetLabel: String,
    val packageName: String,
    val className: String,
    val recommendedSize: WidgetGridSize,
    val minWidthDp: Int,
    val minHeightDp: Int
)

/**
 * Android 原生 AppWidgetHost / AppWidgetManager 宿主管理器：
 * - 统一分配、绑定、授权、渲染与释放第三方桌面小组件 ID；
 * - 配合宿主 Activity 生命周期安全调用 [startListening] 与 [stopListening]；
 * - 兼容 Android 7.0 – Android 16，所有系统 IPC 调用均做容错保护。
 */
class SystemAppWidgetManager(context: Context) {

    companion object {
        /** 纸阵桌面专属 AppWidgetHost ID（ASCII "PMWH"） */
        const val APPWIDGET_HOST_ID = 0x504D5748
    }

    private val appContext = context.applicationContext
    private val appWidgetManager: AppWidgetManager? = runCatching {
        AppWidgetManager.getInstance(appContext)
    }.getOrNull()

    val appWidgetHost: AppWidgetHost = AppWidgetHost(appContext, APPWIDGET_HOST_ID)

    @Volatile
    private var isListening = false

    /** 在 Activity onStart 或宿主组件进入活跃态时开始监听第三方小组件更新 */
    fun startListening() {
        if (isListening) return
        runCatching {
            appWidgetHost.startListening()
            isListening = true
        }.onFailure { appContext.runJournal.event("小组件开始监听失败 ${it.javaClass.simpleName}") }
    }

    /** 在 Activity onStop 或宿主销毁时停止监听以节省电量与内存 */
    fun stopListening() {
        if (!isListening) return
        runCatching {
            appWidgetHost.stopListening()
        }.onFailure { appContext.runJournal.event("小组件停止监听失败 ${it.javaClass.simpleName}") }
        isListening = false
    }

    /** 后台加载系统所有已安装的第三方桌面小组件列表 */
    suspend fun loadInstalledProviders(): List<InstalledWidgetProviderEntry> = withContext(Dispatchers.IO) {
        val manager = appWidgetManager ?: return@withContext emptyList()
        val pm = appContext.packageManager
        val providers = runCatching { manager.installedProviders }.getOrDefault(emptyList())
        providers.mapNotNull { info ->
            val provider = info.provider ?: return@mapNotNull null
            val pkg = provider.packageName
            if (pkg == appContext.packageName) return@mapNotNull null
            val appLabel = runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo)?.toString().orEmpty()
            }.getOrDefault("").ifBlank { pkg.substringAfterLast('.') }
            val widgetLabel = runCatching { info.loadLabel(pm).orEmpty() }.getOrDefault("")
                .ifBlank { appLabel }
            val minW = info.minWidth.coerceAtLeast(40)
            val minH = info.minHeight.coerceAtLeast(40)
            val recommended = when {
                minH >= 220 -> WidgetGridSize.SIZE_4X4
                minW >= 180 -> WidgetGridSize.SIZE_4X2
                else -> WidgetGridSize.SIZE_2X2
            }
            InstalledWidgetProviderEntry(
                providerInfo = info,
                appLabel = appLabel,
                widgetLabel = widgetLabel,
                packageName = pkg,
                className = provider.className,
                recommendedSize = recommended,
                minWidthDp = minW,
                minHeightDp = minH
            )
        }.sortedWith(compareBy<InstalledWidgetProviderEntry> { it.appLabel.lowercase() }.thenBy { it.widgetLabel.lowercase() })
    }

    fun allocateAppWidgetId(): Int = runCatching {
        appWidgetHost.allocateAppWidgetId()
    }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)

    /** 删除系统 AppWidgetId；若底层系统宿主抛错则向上抛出，以便调用方保留待办记录稍后重试 */
    fun deleteAppWidgetId(appWidgetId: Int) {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || appWidgetId < 0) return
        appWidgetHost.deleteAppWidgetId(appWidgetId)
    }

    /** 尝试删除系统 AppWidgetId，返回系统是否确认删除成功（无异常） */
    fun tryDeleteAppWidgetId(appWidgetId: Int): Boolean {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || appWidgetId < 0) return false
        return runCatching {
            appWidgetHost.deleteAppWidgetId(appWidgetId)
            true
        }.getOrDefault(false)
    }

    /** 尝试直接静默绑定小组件（已是默认桌面或已获授权时直接返回 true） */
    fun bindIfAllowed(appWidgetId: Int, providerInfo: AppWidgetProviderInfo): Boolean {
        val manager = appWidgetManager ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                manager.bindAppWidgetIdIfAllowed(appWidgetId, providerInfo.profile, providerInfo.provider, null)
            } else {
                manager.bindAppWidgetIdIfAllowed(appWidgetId, providerInfo.provider)
            }
        }.getOrDefault(false)
    }

    /** 构建系统小组件授权绑定 Intent（当 bindIfAllowed 返回 false 时弹出系统确认） */
    fun createBindIntent(appWidgetId: Int, providerInfo: AppWidgetProviderInfo): Intent {
        return Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, providerInfo.provider)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, providerInfo.profile)
            }
        }
    }

    /** 若该第三方小组件声明了独立配置页（configure Activity），返回配置 Intent */
    fun createConfigureIntent(appWidgetId: Int, providerInfo: AppWidgetProviderInfo): Intent? {
        val configureComponent: ComponentName = providerInfo.configure ?: return null
        return Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
            component = configureComponent
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
    }

    /** 判断该小组件的配置页是否为必填（仅 Android 12+ / API 31 声明 WIDGET_FEATURE_CONFIGURATION_OPTIONAL 时为可选） */
    fun isConfigurationRequired(providerInfo: AppWidgetProviderInfo): Boolean {
        val features = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            providerInfo.widgetFeatures
        } else {
            0
        }
        return AppWidgetConfigurePolicy.isConfigurationRequired(
            hasConfigureComponent = providerInfo.configure != null,
            sdkInt = Build.VERSION.SDK_INT,
            widgetFeatures = features
        )
    }

    fun getAppWidgetInfo(appWidgetId: Int): AppWidgetProviderInfo? {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || appWidgetId < 0) return null
        return runCatching { appWidgetManager?.getAppWidgetInfo(appWidgetId) }.getOrNull()
    }

    /** 查询系统中该 appWidgetId 当前实际绑定的提供方组件（未绑定时返回 null） */
    fun getBoundProviderIdentity(appWidgetId: Int): BoundWidgetProviderIdentity? {
        val component = getAppWidgetInfo(appWidgetId)?.provider ?: return null
        return BoundWidgetProviderIdentity(
            packageName = component.packageName,
            className = component.className
        )
    }

    /** Activity 重建恢复后按包名与类名重新查询系统 AppWidgetProviderInfo */
    fun findProviderInfo(packageName: String, className: String): AppWidgetProviderInfo? {
        if (packageName.isBlank() || className.isBlank()) return null
        val manager = appWidgetManager ?: return null
        return runCatching {
            manager.installedProviders.firstOrNull { info ->
                info.provider?.packageName == packageName && info.provider?.className == className
            }
        }.getOrNull()
    }

    /** 创建真实的系统 AppWidgetHostView 供 Compose AndroidView 嵌入渲染 */
    fun createHostView(hostContext: Context, appWidgetId: Int): AppWidgetHostView? {
        val info = getAppWidgetInfo(appWidgetId) ?: return null
        return runCatching {
            appWidgetHost.createView(hostContext, appWidgetId, info).apply {
                setAppWidget(appWidgetId, info)
            }
        }.getOrNull()
    }

    /** 通知系统小组件尺寸变化以便第三方组件自适应布局 */
    fun updateHostViewSize(hostView: AppWidgetHostView, gridSize: WidgetGridSize) {
        runCatching {
            val opts = Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, gridSize.minWidthDp)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, gridSize.minWidthDp + 24)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, gridSize.minHeightDp)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, gridSize.minHeightDp + 24)
            }
            @Suppress("DEPRECATION")
            hostView.updateAppWidgetSize(
                opts,
                gridSize.minWidthDp,
                gridSize.minHeightDp,
                gridSize.minWidthDp + 24,
                gridSize.minHeightDp + 24
            )
        }
    }
}
