package com.eightbee.app

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.eightbee.app.features.SideloadController
import com.eightbee.app.ui.IgnoreCoveredTaps
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** "Open with 80bee", with this app's own APK as the file, and the Quick Settings tile's entry in the manifest. */
class OpenApkDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val application = instrumentation.targetContext.applicationContext as Application
    private val phone = FakeConnectionManager(shellResponder = { "34" })
    private val apk = Uri.fromFile(File(application.packageCodePath))
    private val viewModel by lazy { MainViewModel(application) }
    private val sideload: SideloadController get() = viewModel.sideloadController

    @After
    fun removeFiles() = instrumentation.runOnMainSync { viewModel.setActiveConnection(null) }

    private fun <T> onMain(action: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(action) }
        return result!!.getOrThrow()
    }

    private fun waitUntilLoaded(): SideloadState.ConfigReady {
        compose.waitUntil(10_000) { sideload.state.value is SideloadState.ConfigReady }
        return sideload.state.value as SideloadState.ConfigReady
    }

    @Test
    fun theFileWaitsForAPhoneAndIsOnlyLoaded() {
        assertTrue(onMain { viewModel.openApk(apk) })
        assertEquals(apk, viewModel.waitingApk.value)
        assertEquals(SideloadState.Idle, sideload.state.value)
        assertFalse("another app can't swap it", onMain { viewModel.openApk(Uri.parse("content://other/file.apk")) })
        assertEquals(apk, viewModel.waitingApk.value)

        onMain { viewModel.setActiveConnection(phone) }
        val loaded = waitUntilLoaded()
        assertEquals(null, viewModel.waitingApk.value)
        assertEquals(application.packageName, loaded.packageName)
        assertTrue(loaded.isFromOtherApp)
        assertEquals(emptyList<String>(), phone.executedShellCommands.filter { "package" in it })
        assertEquals(0, phone.executedShellInputCommands.size)
    }

    @Test
    fun anotherFileDoesNotReplaceTheOneOnTheScreen() {
        onMain { viewModel.setActiveConnection(phone) }
        assertTrue(onMain { viewModel.openApk(apk) })
        val loaded = waitUntilLoaded()
        assertFalse(onMain { viewModel.openApk(Uri.parse("content://other/file.apk")) })
        assertEquals(loaded, sideload.state.value)

        onMain { viewModel.setActiveConnection(null) }
        assertEquals("the next phone doesn't get it", SideloadState.Idle, sideload.state.value)
        assertFalse(loaded.apkFiles.any { it.exists() })
    }

    @Test
    fun tapsThroughAnotherAppsWindowDoNotCount() {
        lateinit var window: View
        var taps = 0
        compose.setContent {
            IgnoreCoveredTaps()
            window = LocalView.current.rootView
            Button(onClick = { taps++ }) { Text("Install") }
        }
        val button = compose.onNodeWithText("Install").fetchSemanticsNode().boundsInWindow.center
        fun tap(flags: Int) {
            onMain {
                val time = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val pointer = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
                    val at = MotionEvent.PointerCoords().apply { x = button.x; y = button.y; pressure = 1f; size = 1f }
                    val event = MotionEvent.obtain(
                        time, time, action, 1, arrayOf(pointer), arrayOf(at), 0, 0, 1f, 1f, 0, 0,
                        InputDevice.SOURCE_TOUCHSCREEN, flags
                    )
                    window.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            compose.waitForIdle()
        }
        tap(MotionEvent.FLAG_WINDOW_IS_OBSCURED)
        assertEquals(0, taps)
        tap(flags = 0)
        assertEquals(1, taps)
    }

    @Test
    fun androidOffers80beeForApksAndTheTileFromAndroid9() {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://any/file"), "application/vnd.android.package-archive")
        val packages = application.packageManager
        assertTrue(packages.queryIntentActivities(view.setPackage(application.packageName), 0).isNotEmpty())

        val tile = ComponentName(application, PrivateDnsTileService::class.java)
        val isOffered = runCatching { packages.getServiceInfo(tile, 0) }.isSuccess // disabled ones aren't found
        assertEquals(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P, isOffered)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, packages.getComponentEnabledSetting(tile))
    }
}
