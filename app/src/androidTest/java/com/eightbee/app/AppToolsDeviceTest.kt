package com.eightbee.app

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import com.eightbee.app.features.CheckResult
import com.eightbee.app.features.ClearCachesController
import com.eightbee.app.features.CommandRunner
import com.eightbee.app.features.DefaultRole
import com.eightbee.app.features.DocumentDestination
import com.eightbee.app.features.PLAY_REPAIR_CHECKS
import com.eightbee.app.features.PhoneApp
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PrefsTweakStore
import com.eightbee.app.features.RoleState
import com.eightbee.app.features.SaveAppController
import com.eightbee.app.features.SettingPageController
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.readDefaultApps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Default Apps, Play Store Repair, Clear Caches and Save an App, on a real Android. */
class AppToolsDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("tweak_undo_test", Context.MODE_PRIVATE)
    private val connection = FakeConnectionManager(shellResponder = ::deviceShell).apply { files = { File(it).readBytes() } }
    private val engine = TweakEngine(PrefsTweakStore(context, "tweak_undo_test"))
    private val testApp = "${BuildConfig.APPLICATION_ID}.test"
    private val store = "com.android.vending"

    @Before
    fun forgetChanges() = prefs.edit(commit = true) { clear() }

    @After
    fun undoAll() {
        runBlocking { engine.undo(connection, engine.list(connection).map { it.setting }.toSet()) }
        deviceShell("pm enable --user 0 $store")
    }

    /** Runs [action] and waits for everything it starts. */
    private fun runJobs(action: suspend (CoroutineScope, CommandRunner) -> Unit) = runBlocking {
        coroutineScope { action(this, eagerRunner(this, connection)) }
    }

    @Test
    fun theCallerIdAppIsChosenAndUndone() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        lateinit var controller: SettingPageController<List<RoleState>>
        fun use(action: SettingPageController<List<RoleState>>.() -> Unit) = runJobs { scope, runner ->
            controller = SettingPageController(scope, { connection }, runner, engine, "the default apps", Dispatchers.Unconfined) {
                readDefaultApps(it, emptyMap())
            }
            controller.refresh()
            controller.action()
        }
        fun shown() = controller.state.value.content.orEmpty().single { it.role == DefaultRole.CALL_SCREENING }
        use {}
        val roles = controller.state.value.content.orEmpty()
        assertTrue("$roles", roles.map { it.role }.containsAll(listOf(DefaultRole.HOME, DefaultRole.BROWSER, DefaultRole.SMS)))
        val before = shown().current
        val app = shown().apps.single { it.packageName == testApp }

        use { change(shown().step(app)) }
        assertEquals(controller.state.value.status, app, shown().current)
        undoAll()
        use {}
        assertEquals(before, shown().current)
    }

    @Test
    fun aDisabledPlayStoreIsTurnedBackOn() {
        fun isOff() = "package:$store" in deviceShell("pm list packages -d --user 0").lines()
        lateinit var controller: PhoneCheckController
        deviceShell("pm disable-user --user 0 $store")
        assertTrue(isOff())
        runJobs { _, runner ->
            controller = PhoneCheckController({ connection }, runner, engine, PLAY_REPAIR_CHECKS)
            controller.start()
            val (check, finding) = controller.state.value.findings.single()
            assertEquals(CheckResult.BAD, finding.result)
            controller.perform(check, finding.actions.single())
        }
        assertFalse(controller.state.value.status, isOff())
        assertEquals(CheckResult.GOOD, controller.state.value.findings.single().second.result)
    }

    @Test
    fun cachedFilesAreGone() {
        val junk = File(context.cacheDir, "junk").apply { writeBytes(ByteArray(50_000_000) { it.toByte() }) }
        lateinit var controller: ClearCachesController
        runJobs { scope, runner ->
            controller = ClearCachesController(scope, { connection }, runner, Dispatchers.Unconfined)
            controller.clear()
        }
        val state = controller.state.value
        assertFalse(state.status, junk.exists())
        assertTrue(state.status, state.status.startsWith("Done"))
        assertTrue("$state", checkNotNull(state.space).run { free in 1 until total })
    }

    @Test
    fun anInstalledAppIsSavedExactly() {
        val saved = File(context.filesDir, "saved.apk")
        lateinit var controller: SaveAppController
        try {
            runJobs { scope, runner ->
                controller = SaveAppController(scope, { connection }, runner, { emptyMap() }, Dispatchers.Unconfined)
                controller.open(PhoneApp(context.packageName, "80bee"))
                assertEquals(BuildConfig.VERSION_NAME, checkNotNull(controller.state.value.files).version)
                controller.save(DocumentDestination(context.contentResolver, Uri.fromFile(saved)))
            }
            assertEquals("80bee is saved.", controller.state.value.status)
            assertNull(controller.state.value.percent)
            assertArrayEquals(File(context.packageCodePath).readBytes(), saved.readBytes())
        } finally {
            saved.delete()
        }
    }
}
