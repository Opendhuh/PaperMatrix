package com.example

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.example.system.WidgetCommitSnapshot
import com.example.data.model.WidgetGridSize
import com.example.system.BoundWidgetProviderIdentity
import com.example.system.PendingAppWidgetBindPayload
import com.example.ui.screens.PaperMatrixExternalResultController
import com.example.ui.screens.rememberPaperMatrixExternalResultController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * 真实 Activity 重建端到端回归测试（Robolectric + Jetpack Compose rememberSaveable + ActivityResultRegistry）：
 * 1. 拍立得选图期间重建 Activity -> 返回后照片准确回到原拍立得组件且只添加一次；
 * 2. 系统第三方小组件授权期间重建 Activity -> 返回后准确回到原贴板且只添加一次；
 * 3. 无保存状态可恢复时（模拟 Compose SavedState 丢失）-> 拍立得与小组件授权均提示重试，且小组件清理回调携带的残留 appWidgetId；
 * 4. 授权回执及配置回执提交前若提供方绑定失配或目标贴板已删除 -> 回收 appWidgetId、拒绝添加并提示失败。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExternalActivityResultRecreationTest {

    private object TestHarness {
        var latestController: PaperMatrixExternalResultController? = null
        val importedPolaroids = mutableListOf<Pair<String, Uri>>()
        val committedWidgets = mutableListOf<PendingAppWidgetBindPayload>()
        val deletedWidgetIds = mutableListOf<Int>()
        val scheduledJumps = mutableListOf<String>()
        val notices = mutableListOf<String>()

        var boundProviderProvider: (Int) -> BoundWidgetProviderIdentity? = { null }
        var targetBoardExistsProvider: (String) -> Boolean = { true }
        var configureIntentProvider: (Int) -> Intent? = { null }
        var isConfigRequiredProvider: (Int) -> Boolean = { true }
        var committedWidgetIdsProvider: () -> Set<Int>? = { emptySet() }

        fun reset() {
            latestController = null
            importedPolaroids.clear()
            committedWidgets.clear()
            deletedWidgetIds.clear()
            scheduledJumps.clear()
            notices.clear()
            boundProviderProvider = { null }
            targetBoardExistsProvider = { true }
            configureIntentProvider = { null }
            isConfigRequiredProvider = { true }
            committedWidgetIdsProvider = { emptySet() }
        }
    }

    class ExternalResultRecreationHostActivity : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                val controller = rememberPaperMatrixExternalResultController(
                    onImportPolaroidPhoto = { widgetId, uri ->
                        TestHarness.importedPolaroids += widgetId to uri
                    },
                    onImportMusicCover = {},
                    onCheckWidgetBinding = { id -> TestHarness.boundProviderProvider(id) },
                    onVerifyTargetBoardExists = { pageId, onResult ->
                        onResult(TestHarness.targetBoardExistsProvider(pageId))
                    },
                    onCreateConfigureIntent = { id -> TestHarness.configureIntentProvider(id) },
                    onIsConfigurationRequired = { id -> TestHarness.isConfigRequiredProvider(id) },
                    onCommitSystemWidget = { payload -> TestHarness.committedWidgets += payload },
                    onDeleteAppWidgetId = { id -> TestHarness.deletedWidgetIds += id },
                    onScheduleJumpPage = { pageId -> TestHarness.scheduledJumps += pageId },
                    onNotifyUser = { msg -> TestHarness.notices += msg },
                    onAllocateAppWidgetId = { 777 },
                    onBindIfAllowed = { _, _ -> false },
                    onCreateBindIntent = { _, _ -> Intent(AppWidgetManager.ACTION_APPWIDGET_BIND) },
                    onGetWidgetCommitSnapshot = { reply ->
                        reply(TestHarness.committedWidgetIdsProvider()?.let { WidgetCommitSnapshot(it, emptySet()) })
                    }
                )
                TestHarness.latestController = controller
            }
        }
    }

    @Before
    fun setUp() {
        TestHarness.reset()
    }

    @After
    fun tearDown() {
        TestHarness.reset()
    }

    private fun launchVisibleHost(savedInstanceState: Bundle? = null) =
        Robolectric.buildActivity(ExternalResultRecreationHostActivity::class.java)
            .create(savedInstanceState)
            .start()
            .resume()
            .visible()
            .also { ShadowLooper.idleMainLooper() }

    @Test
    fun `real Activity recreation during Polaroid photo pick delivers URI to original widget exactly once`() {
        // 1. 启动 Activity #1 并触发拍立得选图
        val ac1 = launchVisibleHost()

        val controller1 = TestHarness.latestController
        assertNotNull(controller1)
        controller1!!.launchPolaroidPicker("w_polaroid_42")
        ShadowLooper.idleMainLooper()

        val started = Shadows.shadowOf(ac1.get()).nextStartedActivityForResult
        assertNotNull("PickVisualMedia should start an activity for result", started)

        // 2. 真实保存实例状态并销毁 Activity #1，随后用该 savedInstanceState 重建 Activity #2
        val savedState = Bundle()
        ac1.saveInstanceState(savedState).pause().stop().destroy()
        ShadowLooper.idleMainLooper()

        val ac2 = launchVisibleHost(savedState)

        // 3. 向重建后的 Activity #2 交付系统选图结果
        val pickedUri = Uri.parse("content://media/picker/0/photo_99")
        val resultIntent = Intent().setData(pickedUri)
        ac2.get().activityResultRegistry.dispatchResult(started.requestCode, Activity.RESULT_OK, resultIntent)
        ShadowLooper.idleMainLooper()

        assertEquals(
            "Photo must be imported back into original widget exactly once",
            listOf("w_polaroid_42" to pickedUri),
            TestHarness.importedPolaroids
        )
        assertTrue("No error notice expected on normal restored pick", TestHarness.notices.isEmpty())

        // 4. 再次重放同样结果不应重复添加原目标
        ac2.get().activityResultRegistry.dispatchResult(started.requestCode, Activity.RESULT_OK, resultIntent)
        ShadowLooper.idleMainLooper()
        assertEquals(1, TestHarness.importedPolaroids.size)

        ac2.pause().stop().destroy()
    }

    @Test
    fun `real Activity recreation during AppWidget bind delivers widget to original board exactly once`() {
        val payload = PendingAppWidgetBindPayload(
            pageId = "board_studio",
            appWidgetId = 777,
            providerPackage = "com.example.clock",
            providerClassName = "com.example.clock.ClockProvider",
            appLabel = "时钟",
            widgetLabel = "机械翻页钟",
            recommendedSize = WidgetGridSize.SIZE_4X2,
            printFrame = true,
            desaturate = true
        )
        TestHarness.boundProviderProvider = { id ->
            if (id == 777) BoundWidgetProviderIdentity("com.example.clock", "com.example.clock.ClockProvider") else null
        }
        TestHarness.targetBoardExistsProvider = { pageId -> pageId == "board_studio" }

        // 1. 启动 Activity #1 并发起系统小组件授权
        val ac1 = launchVisibleHost()

        val bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 777)
        }
        TestHarness.latestController!!.beginBindSystemWidgetPayload(
            payload = payload,
            boundImmediately = false,
            bindIntent = bindIntent
        )
        ShadowLooper.idleMainLooper()

        val started = Shadows.shadowOf(ac1.get()).nextStartedActivityForResult
        assertNotNull("ACTION_APPWIDGET_BIND should start an activity for result", started)

        // 2. 真实保存实例状态并销毁 Activity #1，随后重建 Activity #2
        val savedState = Bundle()
        ac1.saveInstanceState(savedState).pause().stop().destroy()
        ShadowLooper.idleMainLooper()

        val ac2 = launchVisibleHost(savedState)

        // 3. 向重建后的 Activity #2 交付授权成功回执
        val resultIntent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 777)
        ac2.get().activityResultRegistry.dispatchResult(started.requestCode, Activity.RESULT_OK, resultIntent)
        ShadowLooper.idleMainLooper()

        assertEquals(1, TestHarness.committedWidgets.size)
        assertEquals(payload, TestHarness.committedWidgets.single())
        assertEquals(listOf("board_studio"), TestHarness.scheduledJumps)
        assertTrue("Valid restored bind must not delete appWidgetId", TestHarness.deletedWidgetIds.isEmpty())

        // 4. 重复交付回执不能再次添加同一小组件
        ac2.get().activityResultRegistry.dispatchResult(started.requestCode, Activity.RESULT_OK, resultIntent)
        ShadowLooper.idleMainLooper()
        assertEquals(1, TestHarness.committedWidgets.size)

        ac2.pause().stop().destroy()
    }

    @Test
    fun `missing saved state on recreated Activity prompts retry and cleans up orphaned appWidgetId`() {
        // 场景 A：小组件授权返回时无保存状态可恢复 -> 提示重试 + 清理残留 appWidgetId
        run {
            TestHarness.reset()
            val payload = PendingAppWidgetBindPayload(
                pageId = "board_studio",
                appWidgetId = 888,
                providerPackage = "com.example.notes",
                providerClassName = "com.example.notes.NoteProvider",
                appLabel = "便签",
                widgetLabel = "速记卡",
                recommendedSize = WidgetGridSize.SIZE_4X2,
                printFrame = true,
                desaturate = true
            )

            val ac1 = launchVisibleHost()

            TestHarness.latestController!!.beginBindSystemWidgetPayload(
                payload = payload,
                boundImmediately = false,
                bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 888)
            )
            ShadowLooper.idleMainLooper()
            val started = Shadows.shadowOf(ac1.get()).nextStartedActivityForResult
            assertNotNull(started)

            val savedState = Bundle()
            ac1.saveInstanceState(savedState).pause().stop().destroy()
            ShadowLooper.idleMainLooper()
            stripComposeSavedStatePreservingActivityResultRegistry(savedState)

            val ac2 = launchVisibleHost(savedState)

            val resultIntent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 888)
            ac2.get().activityResultRegistry.dispatchResult(started.requestCode, Activity.RESULT_OK, resultIntent)
            ShadowLooper.idleMainLooper()

            assertTrue("Must NOT add widget when saved state is missing", TestHarness.committedWidgets.isEmpty())
            assertEquals("Must clean up orphaned appWidgetId from result Intent", listOf(888), TestHarness.deletedWidgetIds)
            assertTrue(
                "Must prompt user to retry when saved state cannot be restored (notices=${TestHarness.notices})",
                TestHarness.notices.any { it.contains("重试") }
            )

            ac2.pause().stop().destroy()
        }

        // 场景 B：拍立得选图返回时无保存状态可恢复 -> 提示重试且不导入照片
        run {
            TestHarness.reset()
            val ac1 = launchVisibleHost()

            TestHarness.latestController!!.launchPolaroidPicker("w_polaroid_lost")
            ShadowLooper.idleMainLooper()
            val started = Shadows.shadowOf(ac1.get()).nextStartedActivityForResult
            assertNotNull(started)

            val savedState = Bundle()
            ac1.saveInstanceState(savedState).pause().stop().destroy()
            ShadowLooper.idleMainLooper()
            stripComposeSavedStatePreservingActivityResultRegistry(savedState)

            val ac2 = launchVisibleHost(savedState)

            val pickedUri = Uri.parse("content://media/picker/0/photo_lost")
            ac2.get().activityResultRegistry.dispatchResult(
                started.requestCode,
                Activity.RESULT_OK,
                Intent().setData(pickedUri)
            )
            ShadowLooper.idleMainLooper()

            assertTrue("Must NOT import photo when saved state is missing", TestHarness.importedPolaroids.isEmpty())
            assertTrue(
                "Must prompt user to retry Polaroid pick when saved state is lost (notices=${TestHarness.notices})",
                TestHarness.notices.any { it.contains("重试") }
            )

            ac2.pause().stop().destroy()
        }
    }

    @Test
    fun `bind and configure callbacks reject provider mismatch and deleted target board by recycling appWidgetId`() {
        // 场景 A：授权返回后系统实际绑定到了其他提供方（或未绑定）
        run {
            TestHarness.reset()
            val payload = PendingAppWidgetBindPayload(
                pageId = "board_1",
                appWidgetId = 901,
                providerPackage = "com.example.expected",
                providerClassName = "com.example.expected.Widget",
                appLabel = "预期应用",
                widgetLabel = "预期卡片",
                recommendedSize = WidgetGridSize.SIZE_4X2,
                printFrame = true,
                desaturate = true
            )
            TestHarness.boundProviderProvider = {
                BoundWidgetProviderIdentity("com.example.unexpected", "com.example.unexpected.Other")
            }
            TestHarness.targetBoardExistsProvider = { true }

            val ac = launchVisibleHost()

            TestHarness.latestController!!.beginBindSystemWidgetPayload(
                payload = payload,
                boundImmediately = false,
                bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 901)
            )
            ShadowLooper.idleMainLooper()
            val started = Shadows.shadowOf(ac.get()).nextStartedActivityForResult
            ac.get().activityResultRegistry.dispatchResult(
                started.requestCode,
                Activity.RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 901)
            )
            ShadowLooper.idleMainLooper()

            assertTrue(TestHarness.committedWidgets.isEmpty())
            assertEquals(listOf(901), TestHarness.deletedWidgetIds)
            assertTrue(TestHarness.notices.any { it.contains("失败") })
            ac.pause().stop().destroy()
        }

        // 场景 B：授权返回后目标贴板已被删除
        run {
            TestHarness.reset()
            val payload = PendingAppWidgetBindPayload(
                pageId = "board_deleted",
                appWidgetId = 902,
                providerPackage = "com.example.expected",
                providerClassName = "com.example.expected.Widget",
                appLabel = "预期应用",
                widgetLabel = "预期卡片",
                recommendedSize = WidgetGridSize.SIZE_4X2,
                printFrame = true,
                desaturate = true
            )
            TestHarness.boundProviderProvider = {
                BoundWidgetProviderIdentity("com.example.expected", "com.example.expected.Widget")
            }
            TestHarness.targetBoardExistsProvider = { false }

            val ac = launchVisibleHost()

            TestHarness.latestController!!.beginBindSystemWidgetPayload(
                payload = payload,
                boundImmediately = false,
                bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 902)
            )
            ShadowLooper.idleMainLooper()
            val started = Shadows.shadowOf(ac.get()).nextStartedActivityForResult
            ac.get().activityResultRegistry.dispatchResult(
                started.requestCode,
                Activity.RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 902)
            )
            ShadowLooper.idleMainLooper()

            assertTrue(TestHarness.committedWidgets.isEmpty())
            assertEquals(listOf(902), TestHarness.deletedWidgetIds)
            assertTrue(TestHarness.notices.any { it.contains("失败") })
            ac.pause().stop().destroy()
        }

        // 场景 C：进入小组件配置页期间发生提供方变化或目标贴板被删 -> 配置页返回 OK 后仍拦截并回收 ID
        run {
            TestHarness.reset()
            val payload = PendingAppWidgetBindPayload(
                pageId = "board_config_gone",
                appWidgetId = 903,
                providerPackage = "com.example.expected",
                providerClassName = "com.example.expected.Widget",
                appLabel = "预期应用",
                widgetLabel = "可配置卡片",
                recommendedSize = WidgetGridSize.SIZE_4X2,
                printFrame = true,
                desaturate = true
            )
            var boardStillPresent = true
            TestHarness.boundProviderProvider = {
                BoundWidgetProviderIdentity("com.example.expected", "com.example.expected.Widget")
            }
            TestHarness.targetBoardExistsProvider = { boardStillPresent }
            TestHarness.configureIntentProvider = { id ->
                Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            }
            TestHarness.isConfigRequiredProvider = { true }

            val ac1 = launchVisibleHost()

            // 已直接绑定成功，立即跳转系统配置页
            TestHarness.latestController!!.beginBindSystemWidgetPayload(
                payload = payload,
                boundImmediately = true,
                bindIntent = null
            )
            ShadowLooper.idleMainLooper()
            val startedConfig = Shadows.shadowOf(ac1.get()).nextStartedActivityForResult
            assertNotNull("Configure activity should be launched", startedConfig)

            // 配置期间重建 Activity，同时目标贴板被删除
            val savedState = Bundle()
            ac1.saveInstanceState(savedState).pause().stop().destroy()
            ShadowLooper.idleMainLooper()
            boardStillPresent = false

            val ac2 = launchVisibleHost(savedState)
            ac2.get().activityResultRegistry.dispatchResult(
                startedConfig.requestCode,
                Activity.RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 903)
            )
            ShadowLooper.idleMainLooper()

            assertTrue("Deleted board must block configure commit", TestHarness.committedWidgets.isEmpty())
            assertEquals("Must recycle appWidgetId when board vanishes during configure", listOf(903), TestHarness.deletedWidgetIds)
            assertTrue(TestHarness.notices.any { it.contains("失败") })
            ac2.pause().stop().destroy()
        }
    }

    @Test
    fun `restart and empty callback reconcile against saved layout preserving committed widgets and reflecting actual cleanup in notices`() {
        val appContext = org.robolectric.RuntimeEnvironment.getApplication()
        val store = com.example.system.PendingWidgetBindStore(appContext)

        // 场景 A：桌面重启后（无任何回调），持久化待办同时存在「已在桌面使用的 101」与「已失去请求且未提交的 202」
        run {
            TestHarness.reset()
            store.recordPendingWidgetId(101)
            store.recordPendingWidgetId(202)
            TestHarness.committedWidgetIdsProvider = { setOf(101) }

            val restarted = launchVisibleHost(null)
            assertEquals("Only uncommitted lost-request widget 202 may be recycled", listOf(202), TestHarness.deletedWidgetIds)
            assertTrue("Persisted pending queue must be reconciled clean", store.getPendingWidgetIds().isEmpty())
            assertTrue(
                "Startup notice must reflect actual cleanup (notices=${TestHarness.notices})",
                TestHarness.notices.any { it.contains("已清理残留绑定") }
            )
            restarted.pause().stop().destroy()
        }

        // 场景 B：空回执到达时，该绑定 ID 已在桌面布局中使用 -> 绝不删除，提示文案如实反馈已保留而非谎称已清理
        run {
            TestHarness.reset()
            val payload = PendingAppWidgetBindPayload(
                pageId = "board_in_use",
                appWidgetId = 303,
                providerPackage = "com.example.weather",
                providerClassName = "com.example.weather.Widget",
                appLabel = "天气",
                widgetLabel = "天气卡",
                recommendedSize = WidgetGridSize.SIZE_4X2,
                printFrame = true,
                desaturate = true
            )
            val ac1 = launchVisibleHost()
            TestHarness.latestController!!.beginBindSystemWidgetPayload(
                payload = payload,
                boundImmediately = false,
                bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 303)
            )
            ShadowLooper.idleMainLooper()
            val started = Shadows.shadowOf(ac1.get()).nextStartedActivityForResult
            val savedState = Bundle()
            ac1.saveInstanceState(savedState).pause().stop().destroy()
            ShadowLooper.idleMainLooper()

            // 模拟 303 已在已保存桌面布局中投入使用，且 Compose 状态丢失后收到空回执
            TestHarness.committedWidgetIdsProvider = { setOf(303) }
            stripComposeSavedStatePreservingActivityResultRegistry(savedState)
            val ac2 = launchVisibleHost(savedState)
            val routed = ac2.get().activityResultRegistry.dispatchResult(started.requestCode, Activity.RESULT_CANCELED, null)
            ShadowLooper.idleMainLooper()

            assertTrue("Empty callback must still be routed", routed)
            assertTrue("Committed in-use widget 303 must NEVER be deleted", TestHarness.deletedWidgetIds.isEmpty())
            assertTrue(
                "Notice must truthfully report committed widget preserved (notices=${TestHarness.notices})",
                TestHarness.notices.any { it.contains("已保留") && !it.contains("已清理残留绑定") }
            )
            ac2.pause().stop().destroy()
        }

        // 场景 C：无任何持久化待办且收到空回执 -> 不删除任何绑定，提示文案如实反馈未发现需清理的残留绑定
        run {
            TestHarness.reset()
            val payload = PendingAppWidgetBindPayload(
                pageId = "board_none",
                appWidgetId = 404,
                providerPackage = "com.example.cal",
                providerClassName = "com.example.cal.Widget",
                appLabel = "日历",
                widgetLabel = "日程卡",
                recommendedSize = WidgetGridSize.SIZE_4X2,
                printFrame = true,
                desaturate = true
            )
            val ac1 = launchVisibleHost()
            TestHarness.latestController!!.beginBindSystemWidgetPayload(
                payload = payload,
                boundImmediately = false,
                bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 404)
            )
            ShadowLooper.idleMainLooper()
            val started = Shadows.shadowOf(ac1.get()).nextStartedActivityForResult
            val savedState = Bundle()
            ac1.saveInstanceState(savedState).pause().stop().destroy()
            ShadowLooper.idleMainLooper()

            // 模拟待办记录已被清空且无残留 ID，随后收到空回执
            store.removePendingWidgetId(404)
            stripComposeSavedStatePreservingActivityResultRegistry(savedState)
            val ac2 = launchVisibleHost(savedState)
            val routed = ac2.get().activityResultRegistry.dispatchResult(started.requestCode, Activity.RESULT_CANCELED, null)
            ShadowLooper.idleMainLooper()

            assertTrue(routed)
            assertTrue(TestHarness.deletedWidgetIds.isEmpty())
            assertTrue(
                "Notice must truthfully state no orphan binding was found (notices=${TestHarness.notices})",
                TestHarness.notices.any { it.contains("未发现需清理的残留绑定") }
            )
            ac2.pause().stop().destroy()
        }
    }

    @Test
    fun `layout read failure skips cleanup and preserves pending ids until layout becomes readable`() {
        val appContext = org.robolectric.RuntimeEnvironment.getApplication()
        val store = com.example.system.PendingWidgetBindStore(appContext)
        store.recordPendingWidgetId(606)

        // 1. 已用布局读取失败（返回 null）：跳过清理，绝不删除 606，且保留待办记录
        TestHarness.committedWidgetIdsProvider = { null }
        val ac1 = launchVisibleHost(null)
        assertTrue("Must skip deletion when saved layout cannot be read", TestHarness.deletedWidgetIds.isEmpty())
        assertTrue("Pending ID 606 must remain stored when layout read fails", 606 in store.getPendingWidgetIds())
        assertTrue("Must never claim cleanup succeeded on layout read failure", TestHarness.notices.none { it.contains("已清理") })
        ac1.pause().stop().destroy()

        // 2. 下次重启布局恢复可读且 606 不在已用布局中：此时才真正清理并移除待办
        TestHarness.notices.clear()
        TestHarness.committedWidgetIdsProvider = { setOf(101) }
        val ac2 = launchVisibleHost(null)
        assertEquals(listOf(606), TestHarness.deletedWidgetIds)
        assertTrue(store.getPendingWidgetIds().isEmpty())
        assertTrue(TestHarness.notices.any { it.contains("已清理残留绑定") })
        ac2.pause().stop().destroy()
    }

    /** 保留 ComponentActivity 的 ActivityResultRegistry 映射，仅移除 Compose SaveableState 以模拟无保存状态可恢复 */
    @Suppress("DEPRECATION")
    private fun stripComposeSavedStatePreservingActivityResultRegistry(savedState: Bundle) {
        val registryKey = "androidx.lifecycle.BundlableSavedStateRegistry.key"
        val registryBundle = savedState.getBundle(registryKey) ?: return
        val keysToRemove = registryBundle.keySet().filter { key ->
            key != "android:support:activity-result" && !key.contains("activity-result", ignoreCase = true)
        }
        keysToRemove.forEach { registryBundle.remove(it) }
    }
}
