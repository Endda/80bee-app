package com.eightbee.app

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import com.eightbee.app.features.ConfigSyncPause
import com.eightbee.app.features.OptimizerTweak
import com.eightbee.app.features.PhoneSetting
import com.eightbee.app.features.PrefsTweakStore
import com.eightbee.app.features.SavedTweak
import com.eightbee.app.features.ScreenDensity
import com.eightbee.app.features.SettingChange
import com.eightbee.app.features.SettingValue
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakError
import com.eightbee.app.features.TweakException
import com.eightbee.app.features.TweakStep
import com.eightbee.app.features.Unconfirmed
import com.eightbee.app.features.VisionControl
import com.eightbee.app.features.VisionReading
import com.eightbee.app.features.queryKeyValues
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The engine against this device's own settings, with old values saved for real. */
class TweakEngineDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val connection = FakeConnectionManager(shellResponder = ::deviceShell)
    private val store = PrefsTweakStore(context, PREFS)
    private val engine = TweakEngine(store)
    private val probe = PhoneSetting.global("bee_probe")

    @Before
    @After
    fun clear() {
        deviceShell("settings delete global bee_probe")
        prefs.edit(commit = true) { clear() }
    }

    private fun change(setting: PhoneSetting, value: String?) =
        runBlocking { engine.apply(connection, TweakStep(Tool.UI_ADJUSTMENTS, "Test", listOf(SettingChange(setting, value)))) }

    private fun read(setting: PhoneSetting) = runBlocking { setting.read(connection) }

    private fun undoAll() = runBlocking {
        assertEquals(emptyList<Any>(), engine.undo(connection, engine.list(connection).map { it.setting }.toSet()).failed)
        assertEquals(emptyList<SavedTweak>(), engine.list(connection))
    }

    private fun failure(block: () -> Unit) = (runCatching(block).exceptionOrNull() as? TweakException)?.error

    private fun changesAndGoesBack(setting: PhoneSetting, value: String) {
        val old = read(setting)
        assertTrue(change(setting, value))
        assertEquals(value, read(setting))
        undoAll()
        assertEquals(old, read(setting))
    }

    @Test
    fun oldValuesComeBackExactly() {
        for (old in listOf(null, "null", "", "1", "  it's \"a\"  \$HOME `id` \\ ; & | *\n café 🐝  ")) {
            if (old == null) deviceShell("settings delete global bee_probe") else change(probe, old)
            prefs.edit(commit = true) { clear() }
            assertEquals(old, read(probe))
            changesAndGoesBack(probe, "changed")
        }
    }

    @Test
    fun displayDensityChangesAndGoesBack() = changesAndGoesBack(ScreenDensity, "400")

    @Test
    fun deviceConfigChangesAndGoesBack() {
        val limit = PhoneSetting.deviceConfig("activity_manager", "max_phantom_processes")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            changesAndGoesBack(limit, "2147483647")
        } else {
            assertEquals(TweakError.UNSUPPORTED, failure { change(limit, "64") })
        }
    }

    @Test
    fun configUpdatesPauseAndResume() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        changesAndGoesBack(ConfigSyncPause, "until_reboot")
    }

    @Test
    fun batterySwitchesChangeAndGoBackUnlessAndroidLocksThem() {
        for (tweak in OptimizerTweak.entries) {
            val settings = tweak.turnOn().changes.map { it.setting }
            fun values() = settings.map { runCatching { read(it) }.getOrNull() } // Android 8 has no device_config to read
            val old = values()
            val error = failure { runBlocking { engine.apply(connection, tweak.turnOn()) } }
            if (settings.any { it.id.startsWith("device_config/") }) {
                val locked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) TweakError.LOCKED else TweakError.UNSUPPORTED
                assertEquals("$tweak", locked, error)
            } else {
                assertEquals("$tweak", null, error)
                assertEquals("$tweak", tweak.turnOn().changes.map { it.value }, values())
                undoAll()
            }
            assertEquals("$tweak", old, values())
        }
    }

    @Test
    fun visionControlsChangeAndGoBack() {
        fun read() = runBlocking { VisionReading(connection.queryKeyValues(VisionControl.QUERIES)) }
        var reading = read() // a full read is slow, so each one is also the start of the next change
        fun state(control: VisionControl) = control.stateOn(reading)
        val usable = VisionControl.entries.filter { it.state != ToolState.UNTESTED && state(it).value != null }
        // The Android 8 emulator has no TalkBack; the rest are too new for it.
        val tooNew = setOf(VisionControl.BOLD_TEXT, VisionControl.SOUND_BALANCE, VisionControl.SCREEN_FLASH).filter { Build.VERSION.SDK_INT < 34 }
        val expected = VisionControl.entries.filter { it.state != ToolState.UNTESTED } - tooNew.toSet() -
            setOfNotNull(
                VisionControl.TALKBACK_SHORTCUT.takeIf { reading.talkback == null },
                VisionControl.EXTRA_DIM.takeIf { Build.VERSION.SDK_INT < 31 || !reading.hasExtraDim } // no emulator has it
            )
        assertEquals(expected, usable)
        for (control in usable) {
            val old = state(control)
            val values = old.options?.map { it.value } ?: listOf(VisionControl.ON, VisionControl.OFF)
            for (value in values.filter { it != old.value }) {
                assertTrue(runBlocking { engine.apply(connection, control.step(value, reading).copy(askToKeep = false)) })
                reading = read()
                assertEquals("$control", value, state(control).value)
            }
            undoAll()
            reading = read()
            assertEquals("$control", old, state(control))
        }
    }

    @Test
    fun aValueThePhoneRefusesChangesNothing() {
        val fontScale = checkNotNull(PhoneSetting.fromId("settings/system/font_scale"))
        val old = read(fontScale)
        assertEquals(TweakError.INVALID, failure { change(fontScale, "abc") })
        assertEquals(old, read(fontScale))
        assertEquals(emptyList<SavedTweak>(), runBlocking { engine.list(connection) })
    }

    @Test
    fun savedChangesSurviveARestartOfTheApp() {
        val reset = SavedTweak(ScreenDensity, SettingValue("450"), null, pending = true, Tool.UI_ADJUSTMENTS, "Reset", 2)
        val tweaks = listOf(
            SavedTweak(probe, SettingValue(null), "1", pending = false, Tool.PRIVATE_DNS, "Never set", 1),
            reset,
            SavedTweak(ConfigSyncPause, null, "persistent", pending = false, null, "Unknown old value", 3),
            reset.copy(time = 4, unconfirmed = Unconfirmed(SettingValue(null), earlier = reset)),
            reset.copy(time = 5, unconfirmed = Unconfirmed(SettingValue("440"), earlier = null))
        )
        assertTrue(store.save("phone", tweaks))
        assertEquals(tweaks, PrefsTweakStore(context, PREFS).load("phone"))
        assertEquals(emptyList<SavedTweak>(), store.load("other phone"))
        store.save("phone", emptyList())
        assertFalse(prefs.contains("phone"))
    }

    @Test
    fun damagedSavedDataNeverReachesThePhone() {
        fun entry(id: String, old: String) = """{"id":"$id","old":$old,"value":"1","pending":false,"label":"x","time":1}"""
        fun load(text: String): List<SavedTweak> {
            prefs.edit(commit = true) { putString("phone", text) }
            return store.load("phone")
        }
        val good = entry("settings/global/x", "null")
        val bad = listOf(entry("settings/global/x; reboot", "\"1\""), entry("wm/density", "\"1; reboot\""), entry("wm/size", "null"), """{"id":"settings/global/y"}""", "1")
        assertEquals(listOf("settings/global/x"), load("[$good,${bad.joinToString()}]").map { it.setting.id })
        for (text in listOf("not json", "{}", "[1]")) assertEquals(text, emptyList<SavedTweak>(), load(text))
    }

    private companion object {
        const val PREFS = "tweak_undo_test"
    }
}
