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

/** 在测试宿主上覆盖两种状态丢失路径，检查待办绑定清理与提示。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IndependentRestoreAuditTest {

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
                    onGetWidgetCommitSnapshot = { it(WidgetCommitSnapshot(emptySet(), emptySet())) },
                    onAllocateAppWidgetId = { 777 },
                    onBindIfAllowed = { _, _ -> false },
                    onCreateBindIntent = { _, _ -> Intent(AppWidgetManager.ACTION_APPWIDGET_BIND) }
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


    private fun beginPendingBind(): Int {
        val ac = launchVisibleHost()
        val payload = PendingAppWidgetBindPayload(
            "board_audit", 888, "test.notes", "test.notes.Widget",
            "Notes", "Notes", WidgetGridSize.SIZE_4X2, true, true
        )
        TestHarness.latestController!!.beginBindSystemWidgetPayload(
            payload, false, Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 888)
        )
        ShadowLooper.idleMainLooper()
        val requestCode = Shadows.shadowOf(ac.get()).nextStartedActivityForResult.requestCode
        savedState = Bundle()
        ac.saveInstanceState(savedState).pause().stop().destroy()
        ShadowLooper.idleMainLooper()
        return requestCode
    }

    private lateinit var savedState: Bundle

    @Test
    fun completeBundleLoss() {
        val rc = beginPendingBind()
        val next = launchVisibleHost(null)
        val routed = next.get().activityResultRegistry.dispatchResult(
            rc, Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 888)
        )
        ShadowLooper.idleMainLooper()
        assertTrue("routed=$routed deleted=" + TestHarness.deletedWidgetIds + " notices=" + TestHarness.notices,
            routed && TestHarness.deletedWidgetIds == listOf(888) && TestHarness.notices.isNotEmpty())
    }

    @Test
    fun missingResultDataAfterComposeStateLoss() {
        val rc = beginPendingBind()
        stripComposeSavedStatePreservingActivityResultRegistry(savedState)
        val next = launchVisibleHost(savedState)
        val routed = next.get().activityResultRegistry.dispatchResult(rc, Activity.RESULT_CANCELED, null)
        ShadowLooper.idleMainLooper()
        assertTrue("routed=$routed deleted=" + TestHarness.deletedWidgetIds + " notices=" + TestHarness.notices,
            routed && TestHarness.deletedWidgetIds == listOf(888) && TestHarness.notices.isNotEmpty())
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
