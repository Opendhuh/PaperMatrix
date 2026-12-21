package com.example

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.widget.Toast
import com.example.system.summary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import com.example.system.HomeLauncher
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.screens.PaperMatrixApp
import com.example.ui.theme.PrintThemeCatalog
import com.example.viewmodel.LauncherViewModel

/**
 * 纸阵桌面（PaperMatrix）主入口 Activity。
 *
 * 同时声明了 `CATEGORY_HOME` 与 `CATEGORY_DEFAULT` Intent Filter，可直接设为系统默认主屏幕。
 * 负责：
 * - 启用全面屏 Edge-to-Edge 并随 4 套印刷主题动态切换状态栏文字明暗
 * - 监听息屏广播（ACTION_SCREEN_OFF）触发消息回执卡自动隐私锁定
 * - 监听应用安装/卸载广播即时刷新 ASCII 总目录与牛皮纸档案袋
 */
class MainActivity : ComponentActivity() {

    private val viewModel: LauncherViewModel by viewModels()

    private val activityTag = Integer.toHexString(System.identityHashCode(this))

    private fun log(event: String) = runJournal.event("activity=$activityTag task=$taskId $event")

    private fun source(intent: Intent?) = when {
        HomeLauncher.isHomeIntent(intent) -> "HOME"
        intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER) -> "ICON"
        else -> "OTHER"
    }

    private val exportLog = activityResultRegistry.register(
        "papermatrix.export.diagnostics.v1", this, ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            val app = applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                val feedback = try {
                    val report = app.runJournal.report()
                    val stream = app.contentResolver.openOutputStream(uri, "wt")
                        ?: throw java.io.IOException("document unavailable")
                    stream.bufferedWriter(Charsets.UTF_8).use { it.write(report) }
                    "运行日志已保存"
                } catch (e: Exception) {
                    app.runJournal.event("导出失败 ${e.javaClass.simpleName}")
                    "日志保存失败，请重新选择位置"
                }
                withContext(Dispatchers.Main) { Toast.makeText(app, feedback, Toast.LENGTH_LONG).show() }
            }
        }
    }

    internal fun saveLog() {
        try {
            exportLog.launch("PaperMatrix-运行日志-${System.currentTimeMillis()}.txt")
        } catch (e: ActivityNotFoundException) {
            log("导出失败 ${e.javaClass.simpleName}")
            viewModel.notifyUser("未找到系统文件保存器，可在日志预览中长按复制")
        }
    }

    private val homeRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val status = viewModel.refreshHomeStatus()
        log("默认桌面申请回执 result=${it.resultCode} ${status.summary()}")
        viewModel.notifyUser(if (status.isDefault) "纸阵已是系统默认桌面" else "当前系统默认桌面仍是其他应用")
    }

    internal fun openHomeSelection() {
        log("用户打开默认桌面选择")
        try {
            val request = HomeLauncher.createRoleRequest(this)
            if (request != null) {
                homeRequest.launch(request)
                return
            }
        } catch (e: ActivityNotFoundException) {
            log("桌面角色申请失败 ${e.javaClass.simpleName}")
            // Some system images only expose the default-app settings screen.
        } catch (e: SecurityException) {
            log("桌面角色申请失败 ${e.javaClass.simpleName}")
            // A restricted role controller may still allow selection through Settings.
        }
        for (action in listOf(Settings.ACTION_HOME_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) {
            try {
                startActivity(Intent(action))
                return
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        viewModel.notifyUser("请在手机设置中搜索“默认桌面”并选择纸阵")
    }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                viewModel.onDeviceScreenOff()
            }
        }
    }

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            viewModel.refreshInstalledApps()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        log("CREATE source=${source(intent)} restored=${savedInstanceState != null}")
        if (savedInstanceState == null && HomeLauncher.isHomeIntent(intent)) viewModel.recordHomeDelivery()
        enableEdgeToEdge()

        registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        val pkgFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        registerReceiver(packageChangeReceiver, pkgFilter)

        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val palette = PrintThemeCatalog.byId(prefs.themeId)

            LaunchedEffect(palette.isDarkCanvas) {
                val style = if (palette.isDarkCanvas) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    )
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            PaperMatrixApp(viewModel = viewModel, onOpenHomeSelection = ::openHomeSelection, onExportLog = ::saveLog)
        }
    }

    override fun onStart() {
        super.onStart()
        log("START")
        viewModel.appWidgetManager.startListening()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemStatuses()
        log("RESUME ${viewModel.homeStatus.value.summary()}")
        viewModel.refreshTelemetry(showFeedback = false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        log("FOCUS $hasFocus")
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        log("USER_LEAVE_HINT")
    }

    override fun onPause() {
        log("PAUSE finishing=$isFinishing")
        super.onPause()
    }

    override fun onStop() {
        val status = runCatching { HomeLauncher.read(this).summary() }.getOrElse { "状态读取失败" }
        log("STOP finishing=$isFinishing $status")
        viewModel.appWidgetManager.stopListening()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        log("NEW_INTENT source=${source(intent)}")
        if (HomeLauncher.isHomeIntent(intent)) {
            viewModel.recordHomeDelivery()
            log("HOME 已送达 ${viewModel.homeStatus.value.summary()}")
            viewModel.onHomeKeyPressed()
        }
    }

    override fun onDestroy() {
        log("DESTROY finishing=$isFinishing configChange=$isChangingConfigurations")
        super.onDestroy()
        runCatching { unregisterReceiver(screenOffReceiver) }
        runCatching { unregisterReceiver(packageChangeReceiver) }
    }
}
