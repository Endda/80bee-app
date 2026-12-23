package com.eightbee.app

import com.eightbee.app.features.CheckResult
import com.eightbee.app.features.PLAY_REPAIR_CHECKS
import com.eightbee.app.features.PhoneCheckController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules are the site's: see 80bee-web/scripts/test-play-repair.js. */
class PlayRepairTest {
    private companion object {
        const val STORE = "com.android.vending"
        const val READ = "for p in "
    }

    private val broken = mapOf(26 to Capture("apps/repair-broken-sdk26"), 36 to Capture("apps/repair-broken-sdk36"))
    private val healthy = mapOf(26 to Capture("apps/repair-sdk26"), 36 to Capture("apps/repair-sdk36"))

    private fun isPhoneQuery(command: String) = command.startsWith("echo ") || command.startsWith("getprop ")

    /** A phone that answers from [capture]. Commands in [replies] get that reply instead. */
    private fun phone(capture: Capture, vararg replies: Pair<String, Reply>) = FakePhone().apply {
        intercept = { command ->
            replies.firstOrNull { (start) -> command.startsWith(start) }?.second
                ?: if (isPhoneQuery(command)) null else capture.reply(command)
        }
    }

    private fun FakePhone.fixes() = commands.filterNot { it.startsWith(READ) || isPhoneQuery(it) }

    private fun states(capture: Capture, change: (String) -> String): Reply {
        val command = checkNotNull(phone(capture).apply { runChecks(PLAY_REPAIR_CHECKS) }.commands.find { it.startsWith(READ) })
        return Reply(capture.reply(command).output.lines().joinToString("\n", transform = change))
    }

    /** Presses the only button of the only result, after [change], and returns the status it ends with. */
    private fun FakePhone.press(change: () -> Unit = {}): String {
        lateinit var controller: PhoneCheckController
        runJobs { _, runner ->
            controller = checkController(PLAY_REPAIR_CHECKS, runner).also { it.start() }
            val (check, finding) = controller.state.value.findings.single()
            change()
            controller.perform(check, finding.actions.single())
        }
        return controller.state.value.status
    }

    @Test
    fun healthyPhonesNeedNothing() {
        for (capture in healthy.values) {
            val finding = phone(capture).runChecks(PLAY_REPAIR_CHECKS).finding(R.string.play_repair_apps_title)
            assertEquals(CheckResult.GOOD, finding.result)
            assertEquals(listOf(TextRes(R.string.play_repair_clear)), finding.actions.map { it.label })
        }
    }

    @Test
    fun removedTurnedOffAndPausedAppsAreFound() {
        fun found(sdk: Int) = phone(broken.getValue(sdk)).runChecks(PLAY_REPAIR_CHECKS).finding(R.string.play_repair_apps_title)
        val onBoth = listOf(
            line(R.string.play_repair_removed_format, "Download Manager (com.android.providers.downloads)"),
            line(R.string.play_repair_disabled_format, "Media Storage (com.android.providers.media)")
        )
        val store = line(R.string.play_repair_disabled_format, "Google Play Store ($STORE)")
        assertEquals(onBoth + store, found(26).details)
        val paused = line(R.string.play_repair_paused_format, "Google Services Framework (com.google.android.gsf)")
        assertEquals(onBoth + paused + store, found(36).details)
        assertEquals("the store's data can wait", listOf(TextRes(R.string.play_repair_turn_on)), found(36).actions.map { it.label })
    }

    @Test
    fun theyArePutBackWithThePlayStoreLast() {
        val phone = phone(broken.getValue(36))
        val works = states(healthy.getValue(36)) { it }
        val status = phone.press {
            val answer = phone.intercept
            phone.intercept = { command -> if (command.startsWith(READ)) works else answer(command) }
        }
        assertEquals(
            listOf(
                "cmd package install-existing --user 0 com.android.providers.downloads",
                "pm enable --user 0 com.android.providers.media",
                "pm unsuspend --user 0 com.google.android.gsf",
                "pm enable --user 0 $STORE"
            ),
            phone.fixes()
        )
        assertTrue(status, status.startsWith("Everything is back on."))
    }

    @Test
    fun itSaysWhatStaysOff() {
        val status = phone(broken.getValue(36)).press()
        assertTrue(status, status.startsWith("The phone didn't turn on: Download Manager, Media Storage, Google Services Framework, Google Play Store."))
    }

    @Test
    fun aPhoneThatNeverHadThePlayStoreIsNotPromisedOne() {
        val without = states(healthy.getValue(36)) { if (it.startsWith(STORE)) "$STORE " else it }
        val finding = phone(healthy.getValue(36), READ to without).runChecks(PLAY_REPAIR_CHECKS).finding(R.string.play_repair_apps_title)
        assertEquals(CheckResult.WARN, finding.result)
        assertEquals(line(R.string.play_repair_missing_format, "Google Play Store"), finding.summary)
        assertEquals(emptyList<Any>(), finding.actions)
    }

    @Test
    fun anUnreadableListIsNotGood() {
        for (output in listOf("", "Can't find service: package")) {
            val state = phone(healthy.getValue(36), READ to Reply(output)).runChecks(PLAY_REPAIR_CHECKS)
            assertEquals(listOf(CheckResult.UNKNOWN), state.results())
        }
    }

    @Test
    fun clearingThePlayStoreSaysHowItWent() {
        val phone = phone(healthy.getValue(36))
        assertTrue(phone.press().startsWith("Cleared."))
        assertEquals(listOf("pm clear --user 0 $STORE"), phone.fixes())
        val refused = phone(healthy.getValue(36), "pm clear" to Reply("Failed")).press()
        assertEquals("The phone didn't clear the Play Store's data.", refused)
    }
}
