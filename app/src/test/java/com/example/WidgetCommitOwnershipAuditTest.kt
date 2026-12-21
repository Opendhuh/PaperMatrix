package com.example

import android.appwidget.AppWidgetHost
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.test.core.app.ApplicationProvider
import com.example.system.WidgetCommitSnapshot
import com.example.data.model.WidgetGridSize
import com.example.system.BoundWidgetProviderIdentity
import com.example.system.PendingAppWidgetBindPayload
import com.example.system.PendingWidgetBindStore
import com.example.system.SystemAppWidgetManager
import com.example.ui.screens.PaperMatrixExternalResultController
import com.example.ui.screens.rememberPaperMatrixExternalResultController
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [WidgetCommitOwnershipAuditTest.HostShadow::class])
class WidgetCommitOwnershipAuditTest {
    companion object {
        lateinit var controller: PaperMatrixExternalResultController
        var outstandingCommit: Int? = null
        var deletionFails = false
        val attempted = mutableListOf<Int>()
        val notices = mutableListOf<String>()
    }

    @Implements(AppWidgetHost::class)
    class HostShadow {
        @Implementation
        fun deleteAppWidgetId(id: Int) {
            attempted += id
            if (deletionFails) throw IllegalStateException("temporary host failure")
        }
    }

    class TestHost : ComponentActivity() {
        override fun onCreate(state: Bundle?) {
            super.onCreate(state)
            val systemWidgets = SystemAppWidgetManager(this)
            setContent {
                controller = rememberPaperMatrixExternalResultController(
                    onImportPolaroidPhoto = { _, _ -> }, onImportMusicCover = {},
                    onCheckWidgetBinding = { BoundWidgetProviderIdentity("example.notes", "example.notes.Provider") },
                    onVerifyTargetBoardExists = { _, reply -> reply(true) },
                    onCreateConfigureIntent = { null }, onIsConfigurationRequired = { false },
                    onCommitSystemWidget = { outstandingCommit = it.appWidgetId },
                    onDeleteAppWidgetId = systemWidgets::deleteAppWidgetId,
                    onScheduleJumpPage = {}, onNotifyUser = { notices += it },
                    onAllocateAppWidgetId = { 765 }, onBindIfAllowed = { _, _ -> true },
                    onCreateBindIntent = { _, _ -> android.content.Intent() },
                    onGetWidgetCommitSnapshot = { reply ->
                        reply(WidgetCommitSnapshot(emptySet(), setOfNotNull(outstandingCommit)))
                    }
                )
            }
        }
    }

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private fun start(saved: Bundle? = null) =
        Robolectric.buildActivity(TestHost::class.java).create(saved).start().resume().visible()
            .also { ShadowLooper.idleMainLooper() }

    @Before fun reset() {
        attempted.clear()
        notices.clear()
        outstandingCommit = null
        deletionFails = false
        context.getSharedPreferences(PendingWidgetBindStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }


    private fun beginCommitAndSaveHost(): Bundle {
        val first = start()
        val item = PendingAppWidgetBindPayload("board_test", 765, "example.notes", "example.notes.Provider",
            "Notes", "Notes", WidgetGridSize.SIZE_4X2, true, true)
        controller.beginBindSystemWidgetPayload(item, true, null)
        assertEquals(765, outstandingCommit)
        val saved = Bundle()
        first.saveInstanceState(saved).pause().stop().destroy()
        ShadowLooper.idleMainLooper()
        return saved
    }

    @Test fun liveCommitKeepsDurableRecoveryRecordUntilSaveCompletes() {
        val saved = beginCommitAndSaveHost()
        start(saved)
        val pending = PendingWidgetBindStore(context).getPendingWidgetIds()
        assertTrue("live=$outstandingCommit pending=$pending deleteAttempts=$attempted",
            765 in pending && attempted.isEmpty())
    }

    @Test fun restoredUiFlagCannotKeepAnAbandonedCommitAlive() {
        val saved = beginCommitAndSaveHost()
        // Model a new process. The saved Bundle and preferences survived, but the old commit did not.
        outstandingCommit = null
        start(saved)
        val pending = PendingWidgetBindStore(context).getPendingWidgetIds()
        assertTrue("live=$outstandingCommit pending=$pending deleteAttempts=$attempted",
            attempted == listOf(765) && 765 !in pending)
    }
}
