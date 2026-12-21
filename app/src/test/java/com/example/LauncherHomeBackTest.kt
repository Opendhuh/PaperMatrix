package com.example

import android.os.Looper
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModelProvider
import com.example.system.BoardWorkspaceLoadState
import com.example.viewmodel.LauncherViewModel
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LauncherHomeBackTest {
    @Test
    fun repeatedBackAtHomeStaysInTheLauncher() {
        val host = Robolectric.buildActivity(MainActivity::class.java)
        val activity = host.get()
        var unhandledBacks = 0
        activity.onBackPressedDispatcher.addCallback(object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { unhandledBacks++ }
        })
        host.create().start().resume().visible()
        try {
            val vm = ViewModelProvider(activity)[LauncherViewModel::class.java]
            val main = shadowOf(Looper.getMainLooper())
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (vm.boardWorkspaceLoadState.value !is BoardWorkspaceLoadState.Ready &&
                System.nanoTime() < deadline) {
                main.idleFor(32, TimeUnit.MILLISECONDS)
                Thread.sleep(10)
            }
            assertTrue(vm.boardWorkspaceLoadState.value is BoardWorkspaceLoadState.Ready)
            main.idleFor(64, TimeUnit.MILLISECONDS)
            repeat(10) {
                activity.onBackPressedDispatcher.onBackPressed()
                main.idleFor(16, TimeUnit.MILLISECONDS)
            }
            assertEquals(0, unhandledBacks)
            assertFalse(activity.isFinishing)
        } finally {
            host.pause().stop().destroy()
        }
    }
}
