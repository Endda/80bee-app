package com.eightbee.app

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import com.eightbee.app.features.AppInternet
import com.eightbee.app.features.CheckResult
import com.eightbee.app.features.ClosingKind
import com.eightbee.app.features.CommandRunner
import com.eightbee.app.features.DEVELOPER_CHECKS
import com.eightbee.app.features.InternetBlockController
import com.eightbee.app.features.PhoneApp
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PrefsTweakStore
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.WhyAppsCloseController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Why Apps Close, Developer Settings Check and Internet Block, on a real Android. */
class CheckToolsDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("tweak_undo_test", Context.MODE_PRIVATE)
    private val connection = FakeConnectionManager(shellResponder = ::deviceShell)
    private val engine = TweakEngine(PrefsTweakStore(context, "tweak_undo_test"))
    private val testApp = PhoneApp("${BuildConfig.APPLICATION_ID}.test", "Test app")

    @Before
    fun forgetChanges() = prefs.edit(commit = true) { clear() }

    @After
    fun undoAll() = runBlocking {
        assertEquals(emptyList<Any>(), engine.undo(connection, engine.list(connection).map { it.setting }.toSet()).failed)
    }

    /** Runs [action] and waits for everything it starts. */
    private fun runJobs(action: suspend (CoroutineScope, CommandRunner) -> Unit) = runBlocking {
        coroutineScope { action(this, eagerRunner(this, connection)) }
    }

    @Test
    fun theRecordOfClosedAppsIsRead() {
        lateinit var controller: WhyAppsCloseController
        runJobs { scope, _ ->
            controller = WhyAppsCloseController(scope, { connection }, { emptyMap() }, Dispatchers.Unconfined)
            controller.refresh()
        }
        val state = controller.state.value
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            assertEquals("This needs Android 11 or newer.", state.problem)
            return
        }
        assertNull(state.problem)
        val closings = checkNotNull(state.record).values.flatten()
        assertTrue("$closings", closings.any { it.kind != ClosingKind.UNCLEAR })
    }

    @Test
    fun leftoverDeveloperSettingsAreFoundAndTurnedOff() {
        val key = "settings system show_touches"
        fun shell(verb: String, value: String = "") = deviceShell("settings $verb system show_touches $value")
        val before = shell("get")
        shell("put", "1")
        try {
            lateinit var controller: PhoneCheckController
            runJobs { _, runner ->
                controller = PhoneCheckController({ connection }, runner, engine, DEVELOPER_CHECKS)
                controller.start()
                val results = controller.state.value.findings
                assertTrue("${results.map { it.second }}", results.none { it.second.result == CheckResult.UNKNOWN })
                val (check, finding) = results.single { it.first.titleRes == R.string.developer_drawn_title }
                controller.perform(check, finding.actions.single { it.label == TextRes(R.string.developer_taps_off) })
            }
            assertEquals("$key: ${controller.state.value.status}", "0", shell("get"))
            undoAll()
            assertEquals("1", shell("get"))
        } finally {
            if (before == "null") shell("delete") else shell("put", before)
        }
    }

    @Test
    fun anAppIsBlockedAndUnblocked() {
        fun use(action: InternetBlockController.() -> Unit): InternetBlockController {
            lateinit var controller: InternetBlockController
            runJobs { scope, runner ->
                controller = InternetBlockController(scope, { connection }, runner, engine, { emptyMap() }, Dispatchers.Unconfined)
                controller.refresh()
                controller.action()
            }
            return controller
        }
        val picked = use { pick(testApp) }.question.value
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return assertNull(picked)
        val wasListOff = deviceShell("cmd connectivity get-chain3-enabled") == "chain:disabled"
        try {
            assertEquals(testApp, picked?.app)
            val page = use {
                pick(testApp)
                block()
            }
            val blocked = page.state.value.content.orEmpty().single()
            assertEquals(testApp.packageName to true, blocked.packageName to blocked.isOn)
            assertEquals(emptyList<Any>(), use { unblock(state.value.content.orEmpty()) }.state.value.content)
            assertEquals(AppInternet.ALLOWED, runBlocking { AppInternet(testApp.packageName).read(connection) })
        } finally {
            undoAll()
            if (wasListOff) deviceShell("cmd connectivity set-chain3-enabled false") // 80bee leaves it on, empty
        }
    }
}
