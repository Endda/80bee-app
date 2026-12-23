package com.eightbee.app

import com.eightbee.app.features.CheckResult
import com.eightbee.app.features.CheckResult.BAD
import com.eightbee.app.features.CheckResult.GOOD
import com.eightbee.app.features.CheckResult.UNKNOWN
import com.eightbee.app.features.CheckResult.WARN
import com.eightbee.app.features.DEVELOPER_CHECKS
import com.eightbee.app.features.DataSaver
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PhoneCheckState
import com.eightbee.app.features.PhoneSetting
import com.eightbee.app.features.TweakEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules are the site's: see 80bee-web/scripts/test-developer-check.js. */
class DeveloperCheckTest {
    private companion object {
        const val APP = "org.example.gps"
        const val GLOBAL = "settings/global"
        const val SYSTEM = "settings/system"
    }

    private val engine = TweakEngine(FakeTweakStore())

    private fun phone(vararg values: Pair<String, String>, limit: Int? = null, props: Map<String, String> = emptyMap()) =
        FakePhone(*values).apply {
            intercept = { command ->
                when {
                    command.startsWith("dumpsys activity settings") -> Reply(
                        limit?.let { "  mOverrideMaxCachedProcesses=$it\n" }.orEmpty() + "  CUR_MAX_CACHED_PROCESSES=${limit ?: 32}"
                    )
                    command.startsWith("getprop debug.") -> Reply(props[command.removePrefix("getprop ")].orEmpty())
                    else -> null
                }
            }
        }

    private fun FakePhone.check() = runChecks(DEVELOPER_CHECKS)

    /** What wasn't good, by the title of its card. */
    private fun PhoneCheckState.found(): Map<Int, CheckResult> =
        findings.associate { (check, finding) -> check.titleRes to finding.result }.filterValues { it != GOOD }

    /** Presses the button with this [label] and returns what the page shows then. */
    private fun FakePhone.press(label: TextRes): PhoneCheckState {
        lateinit var controller: PhoneCheckController
        runJobs { _, runner ->
            controller = checkController(DEVELOPER_CHECKS, runner, engine).also { it.start() }
            val (check, finding) = controller.state.value.findings.single { (_, finding) -> finding.actions.any { it.label == label } }
            controller.perform(check, finding.actions.single { it.label == label })
        }
        return controller.state.value
    }

    @Test
    fun aPhoneWithNothingLeftOn() {
        val phone = phone()
        val state = phone.check()
        assertEquals(DEVELOPER_CHECKS.map { it.titleRes }, state.findings.map { it.first.titleRes })
        assertEquals(emptyMap<Int, CheckResult>(), state.found())
        assertEquals(emptyList<String>(), phone.writes)
    }

    @Test
    fun settingsThatAreThereButEmptyCountAsNotSet() {
        val empty = listOf("debug_app", "overlay_display_devices", "animator_duration_scale", "always_finish_activities", "stay_on_while_plugged_in")
        val values = empty.map { "$GLOBAL/$it" to "null" } + ("$GLOBAL/wait_for_debugger" to "1")
        assertEquals(emptyMap<Int, CheckResult>(), phone(*values.toTypedArray()).check().found())
    }

    @Test
    fun android10HasNoWirelessDebugging() {
        val state = phone().apply { sdk = 29 }.check()
        assertFalse(state.findings.any { it.first.titleRes == R.string.developer_wireless_title })
    }

    private class Case(val title: Int, val label: TextRes, val id: String, val on: String, val off: String?, val result: CheckResult = WARN)

    @Test
    fun eachSwitchIsFoundTurnedOffAndPutBack() {
        val drawn = R.string.developer_drawn_title
        for (case in listOf(
            Case(R.string.developer_activities_title, line(R.string.developer_activities_off), "$GLOBAL/always_finish_activities", "1", "0", BAD),
            Case(R.string.developer_awake_title, line(R.string.developer_awake_off), "$GLOBAL/stay_on_while_plugged_in", "7", "0"),
            Case(R.string.developer_wireless_title, line(R.string.developer_wireless_off), "$GLOBAL/adb_wifi_enabled", "1", "0"),
            Case(R.string.developer_data_saver_title, line(R.string.developer_data_saver_off), DataSaver.id, "on", "off"),
            Case(drawn, line(R.string.developer_taps_off), "$SYSTEM/show_touches", "1", "0"),
            Case(drawn, line(R.string.developer_pointer_off), "$SYSTEM/pointer_location", "1", "0"),
            Case(drawn, line(R.string.developer_displays_off), "$GLOBAL/overlay_display_devices", "1280x720/213", null),
            Case(drawn, line(R.string.developer_mirrored_off), "$GLOBAL/debug.force_rtl", "1", "0"),
            Case(R.string.developer_location_title, line(R.string.developer_location_off_format, APP), "app_op/$APP/MOCK_LOCATION", "allow", null)
        )) {
            val phone = phone(case.id to case.on)
            assertEquals(case.id, mapOf(case.title to case.result), phone.check().found())
            val state = phone.press(case.label)
            assertEquals(case.id, case.off, phone.values[case.id])
            assertEquals(case.id, emptyMap<Int, CheckResult>(), state.found())
            phone.undoAll(engine)
            assertEquals("${case.id} undone", case.on, phone.values[case.id])
        }
    }

    @Test
    fun itSaysWhenARestartIsNeeded() {
        val phone = phone("$GLOBAL/always_finish_activities" to "1", "$SYSTEM/show_touches" to "1")
        assertEquals("Touches are no longer shown.", phone.press(line(R.string.developer_taps_off)).status)
        val status = phone.press(line(R.string.developer_activities_off)).status
        assertEquals("Apps will stay where you left them. Restart the phone to finish.", status)
    }

    @Test
    fun aBackgroundLimitHasNoButton() {
        fun detail(limit: Int): TextRes {
            val state = phone(limit = limit).check()
            assertEquals(mapOf(R.string.developer_limit_title to BAD), state.found())
            return state.finding(R.string.developer_limit_title).also { assertEquals(emptyList<Any>(), it.actions) }.details.single()
        }
        assertEquals(line(R.string.developer_limit_format, "2"), detail(2))
        assertEquals(line(R.string.developer_limit_none), detail(0))
    }

    @Test
    fun anAppThatWaitsForADebuggerIsNamed() {
        val app = "$GLOBAL/debug_app" to APP
        assertEquals("only the debug app", emptyMap<Int, CheckResult>(), phone(app).check().found())
        val phone = phone(app, "$GLOBAL/wait_for_debugger" to "1")
        val finding = phone.check().finding(R.string.developer_debugger_title)
        assertEquals(BAD to listOf(line(R.string.check_name_only, APP)), finding.result to finding.details)
        phone.press(line(R.string.developer_debugger_off))
        assertEquals("0" to APP, phone.values["$GLOBAL/wait_for_debugger"] to phone.values["$GLOBAL/debug_app"])
    }

    @Test
    fun drawingOptionsThatEndWithARestart() {
        val props = mapOf("debug.layout" to "true", "debug.hwui.overdraw" to "false", "debug.hwui.profile" to "visual_bars")
        val finding = phone(props = props).check().finding(R.string.developer_drawn_title)
        val expected = listOf(R.string.developer_layout, R.string.developer_profile).map { line(R.string.developer_until_restart_format, TextRes(it)) }
        assertEquals(expected, finding.details)
        assertEquals(emptyList<Any>(), finding.actions)
    }

    @Test
    fun onlyChangedAnimationSpeedsAreReset() {
        val keys = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale").map { "$GLOBAL/$it" }
        val phone = phone(keys[0] to "1.0", keys[1] to "0.0", keys[2] to "10")
        assertEquals(mapOf(R.string.developer_speed_title to WARN), phone.check().found())
        phone.press(line(R.string.developer_speed_reset))
        assertEquals(listOf("1.0", "1", "1"), keys.map { phone.values[it] })
    }

    /** Local mode needs Shizuku, which wireless debugging may have started, and Wireless mode is wireless debugging. */
    @Test
    fun wirelessDebuggingIsNotTurnedOffFromUnder80bee() {
        val phone = phone("$GLOBAL/adb_wifi_enabled" to "1")
        val overWifi = FakeConnectionManager(shellResponder = { phone.connection.shellResponder(it) }, supportsFastboot = false)
        lateinit var controller: PhoneCheckController
        phone.runJobs { scope, _ ->
            controller = PhoneCheckController({ overWifi }, eagerRunner(scope, overWifi), engine, DEVELOPER_CHECKS, showUntested = false).also { it.start() }
        }
        val finding = controller.state.value.finding(R.string.developer_wireless_title)
        assertEquals(WARN to listOf(line(R.string.developer_wireless_in_use)), finding.result to finding.details)
        assertEquals(emptyList<Any>(), finding.actions)
    }

    @Test
    fun noAnswerIsNotGood() {
        val phone = phone()
        val answer = phone.intercept
        phone.intercept = { command ->
            if (listOf("dumpsys activity settings", "cmd netpolicy", "appops query-op").any(command::startsWith)) Reply("Can't find service") else answer(command)
        }
        val unknown = listOf(R.string.developer_limit_title, R.string.developer_data_saver_title, R.string.developer_location_title)
        assertEquals(unknown.associateWith { UNKNOWN }, phone.check().found())
    }

    @Test
    fun theFakePhoneAnswersAboutDataSaverLikeTheEmulatorsDo() {
        for (sdk in listOf(26, 36)) {
            val real = Capture("tweaks/data-saver-sdk$sdk")
            val phone = FakePhone()
            for (command in listOf(DataSaver.readCommand, DataSaver.writeCommand("on"), DataSaver.writeCommand("off"))) {
                assertEquals(command, real.reply(command), phone.answer(command))
            }
            assertEquals("off", runBlocking { DataSaver.read(phone.connection) })
        }
        assertEquals(DataSaver, PhoneSetting.fromId(DataSaver.id))
        assertTrue(DataSaver.accepts("on") && !DataSaver.accepts(null))
    }
}
