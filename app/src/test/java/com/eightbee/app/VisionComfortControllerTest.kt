package com.eightbee.app

import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.VisionComfortController
import com.eightbee.app.features.VisionControl
import com.eightbee.app.features.VisionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as the site's (80bee-web/scripts/test-vision-comfort.js). */
class VisionComfortControllerTest {
    private val engine = TweakEngine(FakeTweakStore())

    private fun phone(vararg values: Pair<String, String>, sdk: Int = 36, answers: Map<String, String> = emptyMap()): FakePhone {
        val all = mapOf(SERVICES to GOOGLE_SERVICES, DIM to HAS_EXTRA_DIM) + answers
        return FakePhone(*values).also { phone ->
            phone.sdk = sdk
            phone.intercept = { command -> all[command]?.let { Reply(it) } }
        }
    }

    /** Opens the page and runs [action]. Every question whether to keep a change gets the answer [keep]. */
    private fun FakePhone.open(keep: Boolean = true, action: VisionComfortController.() -> Unit = {}): Pair<Map<VisionControl, VisionState>, String> {
        lateinit var controller: VisionComfortController
        val output = runJobs { scope, runner ->
            val answers = scope.answerKeepQuestions(engine, keep) { questions++ }
            controller = VisionComfortController(scope, { connection }, runner, engine, Dispatchers.Unconfined)
            controller.refresh()
            controller.action()
            answers.cancel()
        }
        return controller.state.value to output
    }

    private var questions = 0

    private fun FakePhone.valueOf(control: VisionControl) = open().first.getValue(control).value

    private fun FakePhone.labels() = runBlocking { engine.list(connection).map { it.label }.distinct() }

    @Test
    fun openingThePageShowsWhatThePhoneHasAndChangesNothing() {
        val phone = phone(
            "settings/system/font_scale" to "1.30", "settings/secure/high_text_contrast_enabled" to "1",
            "settings/system/screen_off_timeout" to "45000", "settings/global/stay_on_while_plugged_in" to "3", FakePhone.DENSITY to "440"
        )
        val (state) = phone.open()
        assertEquals("1.3", state.getValue(VisionControl.FONT_SIZE).value)
        assertTrue(state.getValue(VisionControl.HIGH_CONTRAST).isOn)
        assertEquals(VisionControl.OFF, state.getValue(VisionControl.BOLD_TEXT).value)
        assertTrue("any charger counts", state.getValue(VisionControl.STAY_AWAKE).isOn)
        assertEquals("400", state.getValue(VisionControl.TOUCH_AND_HOLD).value)
        assertEquals("a value the list doesn't have", "45 seconds", state.getValue(VisionControl.SCREEN_TIMEOUT).valueLabel)
        assertEquals("440 DPI", state.getValue(VisionControl.DISPLAY_SIZE).valueLabel)
        assertEquals(emptyList<String>(), phone.writes)
    }

    @Test
    fun switchesTurnOnAndOffAndCanBeUndone() {
        val switches = mapOf(
            VisionControl.BOLD_TEXT to ("settings/secure/font_weight_adjustment" to "300"),
            VisionControl.HIGH_CONTRAST to ("settings/secure/high_text_contrast_enabled" to "1"),
            VisionControl.INVERT_COLORS to ("settings/secure/accessibility_display_inversion_enabled" to "1"),
            VisionControl.MAGNIFY to ("settings/secure/accessibility_display_magnification_enabled" to "1"),
            VisionControl.MONO_SOUND to ("settings/system/master_mono" to "1"),
            VisionControl.SCREEN_FLASH to ("settings/system/screen_flash_notification" to "1"),
            VisionControl.STAY_AWAKE to ("settings/global/stay_on_while_plugged_in" to "7")
        )
        for ((control, change) in switches) {
            val (key, on) = change
            val phone = phone()
            val (state, output) = phone.open { change(control, VisionControl.ON) }
            assertTrue("$control", state.getValue(control).isOn)
            assertEquals("$control", mapOf(key to on), phone.values)
            assertEquals("${control.label}: on.", output)
            phone.open { change(control, VisionControl.OFF) }
            assertEquals("$control", mapOf(key to "0"), phone.values)
            phone.undoAll(engine)
            assertEquals("$control", emptyMap<String, String>(), phone.values)
        }
        assertEquals("no countdown for these", 0, questions)
    }

    @Test
    fun colorCorrectionAndGrayscaleTurnEachOtherOff() {
        val phone = phone(COLOR_MODE_ON to "1")
        assertEquals("Android's default mode", "12", phone.valueOf(VisionControl.COLOR_CORRECTION))
        val (gray) = phone.open { change(VisionControl.GRAYSCALE, VisionControl.ON) }
        assertEquals(mapOf(COLOR_MODE_ON to "1", COLOR_MODE to "0"), phone.values)
        assertEquals(VisionControl.OFF, gray.getValue(VisionControl.COLOR_CORRECTION).value)
        val (corrected) = phone.open { change(VisionControl.COLOR_CORRECTION, "13") }
        assertEquals(mapOf(COLOR_MODE_ON to "1", COLOR_MODE to "13"), phone.values)
        assertEquals(false, corrected.getValue(VisionControl.GRAYSCALE).isOn)
        phone.open { change(VisionControl.COLOR_CORRECTION, VisionControl.OFF) }
        assertEquals("0", phone.values[COLOR_MODE_ON])
        phone.undoAll(engine)
        assertEquals(mapOf(COLOR_MODE_ON to "1"), phone.values)
    }

    @Test
    fun theTalkbackShortcutKeepsOtherApps() {
        val other = "com.example/com.example.Reader"
        val phone = phone(SHORTCUT to other)
        assertEquals(VisionControl.OFF, phone.valueOf(VisionControl.TALKBACK_SHORTCUT))
        assertTrue(phone.open { change(VisionControl.TALKBACK_SHORTCUT, VisionControl.ON) }.first.getValue(VisionControl.TALKBACK_SHORTCUT).isOn)
        assertEquals("$other:$TALKBACK", phone.values[SHORTCUT])
        phone.open { change(VisionControl.TALKBACK_SHORTCUT, VisionControl.OFF) }
        assertEquals(mapOf(SHORTCUT to other), phone.values)
    }

    @Test
    fun theTalkbackShortcutKnowsShortNamesSamsungAndPhonesWithoutTalkback() {
        val shortName = phone(SHORTCUT to "com.google.android.marvin.talkback/.TalkBackService")
        assertEquals(VisionControl.ON, shortName.valueOf(VisionControl.TALKBACK_SHORTCUT))

        val samsungName = "com.samsung.android.accessibility.talkback/com.samsung.android.marvin.talkback.TalkBackService"
        val samsung = phone(answers = mapOf(SERVICES to samsungName))
        samsung.open { change(VisionControl.TALKBACK_SHORTCUT, VisionControl.ON) }
        assertEquals(mapOf(SHORTCUT to samsungName), samsung.values)

        val without = phone(answers = mapOf(SERVICES to "No services found")).open().first.getValue(VisionControl.TALKBACK_SHORTCUT)
        assertNull(without.value)
        assertEquals(R.string.vision_no_talkback, without.problem?.messageRes)
    }

    @Test
    fun android8HasOneShortcutAppWithItsOwnSwitch() {
        val shortcutOn = "settings/secure/accessibility_shortcut_enabled"
        val phone = phone(SHORTCUT to TALKBACK, shortcutOn to "0", sdk = 26)
        assertEquals(VisionControl.OFF, phone.valueOf(VisionControl.TALKBACK_SHORTCUT))
        phone.open { change(VisionControl.TALKBACK_SHORTCUT, VisionControl.ON) }
        assertEquals(mapOf(SHORTCUT to TALKBACK, shortcutOn to "1"), phone.values)
        phone.open { change(VisionControl.TALKBACK_SHORTCUT, VisionControl.OFF) }
        assertEquals("0", phone.values[shortcutOn])
    }

    @Test
    fun controlsSayWhichAndroidVersionTheyNeed() {
        val (state) = phone(sdk = 26).open()
        val needs = state.mapNotNull { (control, state) -> state.problem?.args?.singleOrNull()?.let { control to it } }.toMap()
        val expected = mapOf(
            VisionControl.BOLD_TEXT to "12", VisionControl.EXTRA_DIM to "12", VisionControl.SOUND_BALANCE to "10",
            VisionControl.SCREEN_FLASH to "14", VisionControl.CAMERA_LIGHT_FLASH to "14"
        )
        assertEquals(expected, needs)
        assertEquals("150%", state.getValue(VisionControl.FONT_SIZE).options?.last()?.label)
        assertEquals("200%", phone(sdk = 34).open().first.getValue(VisionControl.FONT_SIZE).options?.last()?.label)
    }

    @Test
    fun soundBalanceExtraDimAndCameraLight() {
        fun VisionState?.label() = checkNotNull(this).valueLabel
        assertEquals("More on the left", phone("settings/system/master_balance" to "-0.5").open().first[VisionControl.SOUND_BALANCE].label())
        assertEquals("30% to the right", phone("settings/system/master_balance" to "0.3").open().first[VisionControl.SOUND_BALANCE].label())

        val dim = phone()
        dim.open { change(VisionControl.EXTRA_DIM, "50") }
        val level = "settings/secure/reduce_bright_colors_level"
        val dimOn = "settings/secure/reduce_bright_colors_activated"
        assertEquals(mapOf(level to "50", dimOn to "1"), dim.values)
        dim.open { change(VisionControl.EXTRA_DIM, VisionControl.OFF) }
        assertEquals(mapOf(level to "50", dimOn to "0"), dim.values)
        assertEquals("On", phone(dimOn to "1").open().first[VisionControl.EXTRA_DIM].label())
        val noDim = phone(answers = mapOf(DIM to NO_EXTRA_DIM)).open().first.getValue(VisionControl.EXTRA_DIM)
        assertEquals(R.string.vision_no_extra_dim, noDim.problem?.messageRes)

        assertEquals(R.string.vision_no_camera_light, phone().open().first.getValue(VisionControl.CAMERA_LIGHT_FLASH).problem?.messageRes)
        val light = "feature:android.hardware.camera.flash"
        assertEquals(VisionControl.OFF, phone(answers = mapOf("pm list features | grep -Fx $light" to light)).valueOf(VisionControl.CAMERA_LIGHT_FLASH))
    }

    @Test
    fun displaySizesFollowTheScreenAndGoBackUnlessKept() {
        val phone = phone()
        fun sizes() = phone.open().first.getValue(VisionControl.DISPLAY_SIZE).options?.map { it.value to it.label }
        assertEquals(listOf("357" to "Small", "420" to "Default", "462" to "Large", "504" to "Larger", "540" to "Largest"), sizes())

        phone.open(keep = false) { change(VisionControl.DISPLAY_SIZE, "462") }.let { (state, output) ->
            assertEquals("420", state.getValue(VisionControl.DISPLAY_SIZE).value)
            assertEquals(TweakEngine.NOT_CHANGED, output)
        }
        assertEquals(listOf("wm density 462", "wm density reset"), phone.writes)
        assertEquals(emptyList<String>(), phone.labels())

        phone.open(keep = true) { change(VisionControl.DISPLAY_SIZE, "462") }
        assertEquals(mapOf(FakePhone.DENSITY to "462"), phone.values)
        assertEquals(listOf("Display size: large"), phone.labels())
        phone.undoAll(engine)

        phone.sizeOverride = "720x1600" // a lower resolution, as on Samsung
        assertEquals("280" to "Default", sizes()?.get(1))
        phone.sizeOverride = null
        phone.size = "840x2000" // 420 is already as large as Android allows
        assertEquals(listOf("357" to "Small", "420" to "Default"), sizes())
    }

    @Test
    fun largeTextSetupIsOneStepWithOneCountdown() {
        val phone = phone("settings/system/font_scale" to "1.0")
        phone.open { setUpLargeText() }
        val large = mapOf(
            "settings/system/font_scale" to "1.3", "settings/secure/font_weight_adjustment" to "300",
            "settings/secure/high_text_contrast_enabled" to "1", "settings/secure/long_press_timeout" to "1000", FakePhone.DENSITY to "462"
        )
        assertEquals(large, phone.values)
        assertEquals(1, questions)
        assertEquals(listOf("Large-text setup"), phone.labels())
        assertEquals("The text and screen on this phone are already this large or larger.", phone.open { setUpLargeText() }.second)
        phone.undoAll(engine)
        assertEquals(mapOf("settings/system/font_scale" to "1.0"), phone.values)

        phone.open(keep = false) { setUpLargeText() }
        assertEquals(mapOf("settings/system/font_scale" to "1.0"), phone.values)
    }

    @Test
    fun largeTextSetupNeverMakesAnythingSmaller() {
        val larger = mapOf("settings/system/font_scale" to "2.0", "settings/secure/long_press_timeout" to "1500", FakePhone.DENSITY to "500")
        val phone = phone(*larger.toList().toTypedArray(), sdk = 26)
        phone.open { setUpLargeText() }
        assertEquals("Android 8 has no bold text", larger + ("settings/secure/high_text_contrast_enabled" to "1"), phone.values)
        assertEquals("the screen didn't change", 0, questions)
    }

    @Test
    fun aRefusedChangeSaysWhyAndShowsTheRealValue() {
        val phone = phone()
        val read = checkNotNull(phone.intercept)
        phone.intercept = { if (it.startsWith("settings put")) Reply("java.lang.SecurityException: Permission denial", 255) else read(it) }
        val (state, output) = phone.open { change(VisionControl.MONO_SOUND, VisionControl.ON) }
        assertTrue(output, output.startsWith("Error: The phone blocked this change."))
        assertEquals(VisionControl.OFF, state.getValue(VisionControl.MONO_SOUND).value)
    }

    @Test
    fun whatCantBeReadCantBeChanged() {
        val noDensity = phone(answers = mapOf("wm density" to "Error")).open().first
        assertEquals(R.string.vision_unreadable, noDensity.getValue(VisionControl.DISPLAY_SIZE).problem?.messageRes)
        assertEquals("1", noDensity.getValue(VisionControl.FONT_SIZE).value)

        val lost = phone().apply { connected = false }.open().first
        assertEquals(setOf(R.string.vision_unreadable), lost.values.map { it.problem?.messageRes }.toSet())
        assertEquals(VisionControl.entries.toSet(), lost.keys)
    }

    private companion object {
        const val SHORTCUT = "settings/secure/accessibility_shortcut_target_service"
        const val COLOR_MODE = "settings/secure/accessibility_display_daltonizer"
        const val COLOR_MODE_ON = "settings/secure/accessibility_display_daltonizer_enabled"
        const val DIM = "dumpsys color_display"
        const val SERVICES = "cmd package query-services --components -a android.accessibilityservice.AccessibilityService"
        const val TALKBACK = "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"

        // The Android 16 emulator's own answer
        val GOOGLE_SERVICES = """
            com.android.systemui.accessibility.accessibilitymenu/.AccessibilityMenuService
            com.google.android.accessibility.switchaccess/com.android.switchaccess.SwitchAccessService
            com.google.android.apps.accessibility.voiceaccess/.JustSpeakService
            com.google.android.marvin.talkback/.TalkBackService
            com.google.android.marvin.talkback/com.google.android.accessibility.selecttospeak.SelectToSpeakService
        """.trimIndent()

        // The emulator's own answer, and the start of the one from a phone that has it (from Android's source)
        const val NO_EXTRA_DIM = "Night display:\n    Not available\nReduce bright colors:\n    Not available\nColor mode: -1"
        const val HAS_EXTRA_DIM = "Night display:\n    Not available\nReduce bright colors:\n    Activated: false\nColor mode: 0"
    }
}
