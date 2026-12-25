package com.eightbee.app

import com.eightbee.app.features.ClosingKind
import com.eightbee.app.features.ClosingKind.BY_ITSELF
import com.eightbee.app.features.ClosingKind.CLEARED
import com.eightbee.app.features.ClosingKind.CRASHED
import com.eightbee.app.features.ClosingKind.FROZE
import com.eightbee.app.features.ClosingKind.IN_BACKGROUND
import com.eightbee.app.features.ClosingKind.OUT_OF_MEMORY
import com.eightbee.app.features.ClosingKind.STOPPED
import com.eightbee.app.features.ClosingKind.UNCLEAR
import com.eightbee.app.features.ClosingKind.USED_TOO_MUCH
import com.eightbee.app.features.PhoneApp
import com.eightbee.app.features.WhyAppsCloseController
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** The rules are the site's: see 80bee-web/scripts/test-why-apps-close.js. */
class WhyAppsCloseTest {
    private companion object {
        const val APP = "org.example.music"
        const val SETTINGS = "com.android.settings"
        const val READ = "dumpsys activity exit-info"
    }

    private val music = PhoneApp(APP, "Music")
    private val once = TextRes(R.string.closings_once)

    /** One ending, as the phone's command prints it. */
    private fun ending(
        reason: Int, importance: Int = 400, time: String = "2026-12-20 08:00:00", uid: Int = 10100, realUid: Int = uid,
        user: Int = 0, subreason: Int? = 0, status: Int = 0
    ) = listOfNotNull(
        "timestamp=$time", "realUid=$realUid", "packageUid=$uid", "user=$user", "reason=$reason",
        subreason?.let { "subreason=$it" }, "status=$status", "importance=$importance"
    ).joinToString("\n")

    private fun record(vararg endings: String) =
        (listOf("ACTIVITY MANAGER PROCESS EXIT INFO", "  package: $APP") + endings + "end").joinToString("\n")

    /** A phone with this record, or the captured one. */
    private fun phone(output: String? = null) = FakePhone().apply {
        val capture = Capture("checks/exits-sdk36")
        intercept = { command ->
            when {
                command.startsWith(READ) -> output?.let { Reply(it) } ?: capture.reply(command)
                command.startsWith("pm list packages") ->
                    Reply(listOf(SETTINGS, "com.android.chrome", APP, "org.example.quiet").joinToString("\n") { "package:$it" })
                else -> null
            }
        }
    }

    private fun FakePhone.use(action: WhyAppsCloseController.() -> Unit = {}): WhyAppsCloseController {
        lateinit var controller: WhyAppsCloseController
        runJobs { scope, _ ->
            controller = WhyAppsCloseController(scope, { connection }, { emptyMap() }, Dispatchers.Unconfined)
            controller.refresh()
            controller.action()
        }
        return controller
    }

    private fun WhyAppsCloseController.listed() = picker.state.value.apps.orEmpty()

    /** What the page says about one app with these endings. */
    private fun explain(vararg endings: String): Map<ClosingKind, Int> =
        checkNotNull(phone(record(*endings)).use { open(music) }.state.value.closings).associate { it.kind to it.times }

    @Test
    fun aRealCrashIsFoundAndNothingIsChanged() {
        val phone = phone()
        val controller = phone.use { open(PhoneApp(SETTINGS, "Settings")) }
        val closings = checkNotNull(controller.state.value.closings)
        assertEquals(CRASHED, closings.first().kind)
        assertEquals(1, closings.first().times)
        assertEquals(LocalDateTime.of(2026, 12, 23, 10, 27, 40), closings.first().last)
        assertTrue(closings.any { it.kind == IN_BACKGROUND })
        // Apps with a note come first
        assertEquals(listOf("com.android.chrome", SETTINGS), controller.listed().filter { it.note != null }.map { it.packageName })
        assertEquals(listOf(true, true, false, false), controller.listed().map { it.note != null })
        assertEquals(emptyList<String>(), phone.writes)
    }

    @Test
    fun everyReasonGetsTheRightExplanation() {
        val inUse = 125
        val expected = mapOf(
            CRASHED to listOf(ending(4), ending(5), ending(7)),
            FROZE to listOf(ending(6)),
            USED_TOO_MUCH to listOf(ending(9)),
            OUT_OF_MEMORY to listOf(ending(3, inUse), ending(2, inUse, status = 9)),
            STOPPED to listOf(ending(10), ending(10, subreason = 21), ending(11)),
            CLEARED to listOf(ending(10, subreason = 24)),
            IN_BACKGROUND to listOf(ending(3), ending(2, status = 9), ending(13), ending(14)),
            BY_ITSELF to listOf(ending(1), ending(8), ending(12), ending(15), ending(16)),
            UNCLEAR to listOf(ending(0), ending(13, inUse), ending(2, inUse, status = 11), ending(99))
        )
        assertEquals(ClosingKind.entries, expected.keys.toList())
        for ((kind, endings) in expected) assertEquals(mapOf(kind to endings.size), explain(*endings.toTypedArray()))
    }

    @Test
    fun android11HasNoSecondReason() = assertEquals(mapOf(CRASHED to 1), explain(ending(4, subreason = null)))

    @Test
    fun helpersAndOtherUsersAppsDoNotCount() {
        val others = arrayOf(ending(4, realUid = 90009), ending(4, user = 10, uid = 1010100), ending(13, subreason = 17))
        assertEquals(mapOf(CRASHED to 1), explain(ending(4), *others))
        assertEquals(emptyMap<ClosingKind, Int>(), explain(*others))
    }

    @Test
    fun aDescriptionCannotChangeTheReason() = assertEquals(mapOf(CRASHED to 1), explain(ending(4) + "\nreason=6\nuser=10"))

    @Test
    fun theLastTimeIsTheNewestOne() {
        val controller = phone(record(ending(4, time = "2026-11-02 23:15:00"), ending(4, time = "2026-12-01 07:05:00"))).use { open(music) }
        assertEquals(LocalDateTime.of(2026, 12, 1, 7, 5), controller.state.value.closings?.single()?.last)
    }

    @Test
    fun theListSaysWhatIsWorthALook() {
        fun note(vararg endings: String) = phone(record(*endings)).use().listed().single { it.packageName == APP }.note
        val crashed = line(R.string.closings_note_format, TextRes(R.string.closings_crashed_note), once)
        assertEquals(crashed, note(ending(4), ending(3)))
        val froze = line(R.string.closings_note_format, TextRes(R.string.closings_froze_note), line(R.string.closings_times_format, 2))
        assertEquals(line(R.string.closings_notes_format, crashed, froze), note(ending(6), ending(4), ending(6)))
        assertNull("normal endings", note(ending(3), ending(16), ending(10, subreason = 24)))
    }

    @Test
    fun showingSystemAppsKeepsTheNotes() {
        val controller = phone(record(ending(4))).use { picker.includeSystem(true) }
        assertEquals(APP, controller.listed().first().packageName)
        assertTrue(controller.listed().first().note != null)
    }

    @Test
    fun anAppWithoutARecordHasNoEndings() {
        val state = phone().use { open(PhoneApp("org.example.quiet", "Quiet")) }.state.value
        assertEquals(emptyList<Any>(), state.closings)
    }

    @Test
    fun aRecordThatWasCutOffIsNotShown() {
        for (output in listOf(record(ending(4)).removeSuffix("\nend"), "end", "Can't find service: activity\nend")) {
            val state = phone(output).use { open(music) }.state.value
            assertNull(state.closings)
            assertEquals("The phone didn't give its whole record. Try again.", state.problem)
        }
    }

    @Test
    fun android10SaysWhatItNeeds() {
        val controller = phone("end").apply { sdk = 29 }.use()
        assertEquals("This needs Android 11 or newer.", controller.state.value.problem)
    }

    @Test
    fun readingAgainKeepsTheChosenApp() {
        val phone = phone(record(ending(4)))
        val controller = phone.use {
            open(music)
            phone.intercept = phone(record(ending(6), ending(4))).intercept
            refresh()
        }
        assertEquals(music, controller.state.value.app)
        assertEquals(listOf(CRASHED, FROZE), controller.state.value.closings?.map { it.kind })
    }

    @Test
    fun disconnectingClearsThePage() {
        val controller = phone().use {
            open(music)
            onConnectionChanged()
        }
        assertNull(controller.state.value.app)
        assertNull(controller.state.value.record)
        assertNull(controller.picker.state.value.apps)
    }
}
