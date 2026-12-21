package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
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

            PaperMatrixApp(viewModel = viewModel)
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.appWidgetManager.startListening()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemStatuses()
        viewModel.refreshTelemetry(showFeedback = false)
    }

    override fun onStop() {
        viewModel.appWidgetManager.stopListening()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME) || intent.action == Intent.ACTION_MAIN) {
            viewModel.onHomeKeyPressed()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { unregisterReceiver(screenOffReceiver) }
        runCatching { unregisterReceiver(packageChangeReceiver) }
    }
}
