package com.example

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.provider.Settings
import android.os.Process
import org.robolectric.shadows.ShadowRoleManager
import androidx.lifecycle.ViewModelProvider
import com.example.system.HomeLauncher
import com.example.viewmodel.LauncherViewModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LauncherHomeRoleTest {
    @Test
    fun roleRequestReturnsToCallerAndReadsActualHolder() {
        val host = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        try {
            val activity = host.get()
            val roles = shadowOf(activity.getSystemService(RoleManager::class.java))
            roles.addAvailableRole(RoleManager.ROLE_HOME)
            activity.openHomeSelection()
            val request = shadowOf(activity).nextStartedActivityForResult
            val expected = activity.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME)
            assertTrue(expected.filterEquals(request.intent))
            for (key in expected.extras!!.keySet()) {
                assertEquals(expected.getStringExtra(key), request.intent.getStringExtra(key))
            }
            assertTrue(request.requestCode >= 0)
            assertEquals(0, request.intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
            val vm = ViewModelProvider(activity)[LauncherViewModel::class.java]
            roles.addHeldRole(RoleManager.ROLE_HOME)
            shadowOf(activity).receiveResult(request.intent, Activity.RESULT_OK, null)
            assertTrue(vm.homeStatus.value.isDefault)

            // A delayed system-side change must take effect the next time the app resumes.
            host.pause()
            ShadowRoleManager.addRoleHolder(RoleManager.ROLE_HOME, "other.home", Process.myUserHandle())
            roles.removeHeldRole(RoleManager.ROLE_HOME)
            host.resume()
            assertEquals(false, vm.homeStatus.value.roleHeld)
            assertFalse(vm.homeStatus.value.isDefault)
        } finally {
            host.pause().stop().destroy()
        }
    }

    @Test
    fun unavailableRoleOpensSystemHomeSettings() {
        val host = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        try {
            val activity = host.get()
            val roles = shadowOf(activity.getSystemService(RoleManager::class.java))
            roles.addAvailableRole(RoleManager.ROLE_HOME)
            roles.removeAvailableRole(RoleManager.ROLE_HOME)
            activity.openHomeSelection()
            assertEquals(Settings.ACTION_HOME_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        } finally {
            host.pause().stop().destroy()
        }
    }

    @Test
    fun coldAndWarmHomeDeliveriesAreDistinguishedFromTheAppIcon() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val icon = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val host = Robolectric.buildActivity(MainActivity::class.java, home).create().start().resume()
        try {
            val activity = host.get()
            val vm = ViewModelProvider(activity)[LauncherViewModel::class.java]
            val cold = HomeLauncher.read(activity).lastHomeMillis
            assertTrue(cold > 0)
            val triggerBeforeIcon = vm.homeKeyTrigger.value
            host.newIntent(icon)
            assertEquals(cold, HomeLauncher.read(activity).lastHomeMillis)
            assertEquals(triggerBeforeIcon, vm.homeKeyTrigger.value)
            host.newIntent(home)
            assertTrue(vm.homeKeyTrigger.value > triggerBeforeIcon)
            val warm = HomeLauncher.read(activity).lastHomeMillis
            assertTrue(warm > 0)
            assertEquals("Home delivery did not refresh settings: ${vm.homeStatus.value}", warm, vm.homeStatus.value.lastHomeMillis)
        } finally {
            host.pause().stop().destroy()
        }
    }
}
