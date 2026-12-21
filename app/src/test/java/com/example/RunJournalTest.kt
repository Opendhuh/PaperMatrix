package com.example

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.system.JournalFiles
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RunJournalTest {
    @Test fun rotatedTimelinePersistsInOrderAndCrashOmitsPrivateMessages() {
        val app = ApplicationProvider.getApplicationContext<PaperMatrixApplication>()
        val dir = File(app.cacheDir, "journal-test")
        val files = JournalFiles(dir, 20)
        repeat(5) { files.append("12345678$it") }
        val reopened = JournalFiles(dir, 20)
        assertEquals("123456782\n123456783\n123456784\n", reopened.timeline())
        reopened.recordCrash(Thread.currentThread(), IllegalStateException("private message", IllegalArgumentException("secret URI")))
        val crash = JournalFiles(dir).crashReport()
        assertTrue(crash.contains("IllegalStateException"))
        assertTrue(crash.contains("IllegalArgumentException"))
        assertTrue(crash.contains("RunJournalTest"))
        assertFalse(crash.contains("private message"))
        assertFalse(crash.contains("secret URI"))
    }

    @Test fun crashHandlerPreservesSystemDeliveryAndReportSurvivesNewJournal() {
        val app = ApplicationProvider.getApplicationContext<PaperMatrixApplication>()
        val old = Thread.getDefaultUncaughtExceptionHandler()
        val problem = IllegalArgumentException("private diagnostic payload")
        var received: Throwable? = null
        try {
            Thread.setDefaultUncaughtExceptionHandler { _, error -> received = error }
            app.journal.installCrashRecorder()
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), problem)
            assertSame(problem, received)
            val reopened = com.example.system.RunJournal(app)
            val report = runBlocking { reopened.report() }
            assertTrue(report.contains("IllegalArgumentException"))
            assertFalse(report.contains("private diagnostic payload"))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(old)
        }
    }

    @Test fun repeatedDeliveredHomeAndBackgroundAreExportedThroughTheDocumentPicker() {
        val icon = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val host = Robolectric.buildActivity(MainActivity::class.java, icon).create().start().resume()
        val activity = host.get()
        try {
            repeat(3) {
                host.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).putExtra("secret", "PRIVATE_SAMPLE"))
            }
            host.pause().stop().restart().start().resume()
            val report = runBlocking { activity.runJournal.report() }
            assertEquals(3, report.lines().count { it.contains("NEW_INTENT source=HOME") })
            assertTrue(report.contains("CREATE source=ICON"))
            assertTrue(report.contains("STOP finishing=false"))
            assertFalse(report.contains("PRIVATE_SAMPLE"))

            activity.saveLog()
            val picker = shadowOf(activity).nextStartedActivityForResult
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.intent.action)
            val destination = File(activity.cacheDir, "report.txt")
            shadowOf(activity).receiveResult(picker.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(destination)))
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while ((!destination.exists() || !destination.readText().contains("事件时间线")) && System.nanoTime() < deadline) {
                Thread.sleep(10)
            }
            val exported = destination.readText()
            assertEquals(3, exported.lines().count { it.contains("NEW_INTENT source=HOME") })
            assertTrue(exported.contains("系统进程退出记录"))
        } finally {
            host.pause().stop().destroy()
        }
    }
}
