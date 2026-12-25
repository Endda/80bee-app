package com.eightbee.app

import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.CustomColors
import com.eightbee.app.features.FixedRotation
import com.eightbee.app.features.IgnoredAppDirections
import com.eightbee.app.features.PhoneSetting
import com.eightbee.app.features.ScreenRotation
import com.eightbee.app.features.SettingChange
import com.eightbee.app.features.SettingPageController
import com.eightbee.app.features.SettingPageState
import com.eightbee.app.features.StatusBarIcon
import com.eightbee.app.features.StatusBarIcons
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakError
import com.eightbee.app.features.TweakException
import com.eightbee.app.features.TweakStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Status Bar Icons, Force Rotation, and the parts all setting pages share. The rules are the site's: see
 * 80bee-web/scripts/test-small-tweaks.js. Custom Colors needs Android's JSON, so it's in SettingPagesDeviceTest.
 */
class SettingPagesTest {
    private val engine = TweakEngine(FakeTweakStore())
    private val blocked = Reply("java.lang.SecurityException: no", 255)

    private fun <T : Any> FakePhone.page(
        read: suspend (ConnectionManager) -> T,
        action: SettingPageController<T>.() -> Unit = {}
    ): SettingPageState<T> {
        lateinit var controller: SettingPageController<T>
        runJobs { scope, runner ->
            controller = SettingPageController(scope, { connection }, runner, engine, "the page", Dispatchers.Unconfined, read)
            controller.refresh()
            controller.action()
        }
        return controller.state.value
    }

    private fun FakePhone.icons() = checkNotNull(page(StatusBarIcons::read).content)

    private fun FakePhone.toggle(icon: StatusBarIcon, show: Boolean) =
        page(StatusBarIcons::read) { change(checkNotNull(state.value.content).step(icon, show)) }

    private fun FakePhone.turn(direction: Int?) =
        page(ScreenRotation::read) { change(checkNotNull(state.value.content).directionStep(direction)) }

    private fun FakePhone.turnEveryApp(turn: Boolean) =
        page(ScreenRotation::read) { change(checkNotNull(state.value.content).everyAppStep(turn)) }

    private fun FakePhone.rotation() = listOf(AUTO, DIRECTION, FixedRotation.id, IgnoredAppDirections.id).map { values[it] }

    @Test
    fun openingThePagesChangesNothing() {
        val phone = FakePhone(AUTO to "1")
        phone.page(StatusBarIcons::read)
        phone.page(ScreenRotation::read)
        assertEquals(emptyList<String>(), phone.writes)
    }

    @Test
    fun iconsThatAndroidHidesStayHidden() {
        // "null" is a setting that's there but empty, as on the Android 16 emulator
        for (unset in listOf(null, "null")) {
            val phone = FakePhone().apply { unset?.let { values[ICONS] = it } }
            assertEquals(setOf(StatusBarIcon.HEADSET, StatusBarIcon.ROTATE), StatusBarIcon.entries.filterNot(phone.icons()::isShown).toSet())
            val state = phone.toggle(StatusBarIcon.ALARM, show = false)
            assertEquals("rotate,headset,alarm_clock", phone.values[ICONS])
            assertEquals("Alarm icon: hidden.", state.status)
            assertFalse(checkNotNull(state.content).isShown(StatusBarIcon.ALARM))
            phone.undoAll(engine)
            assertEquals(unset, phone.values[ICONS])
        }
    }

    @Test
    fun unknownIconNamesStayOnTheList() {
        val phone = FakePhone(ICONS to "volte, wifi,volume,mute")
        phone.toggle(StatusBarIcon.NFC, show = false)
        assertEquals("volte,wifi,volume,mute,nfc", phone.values[ICONS])
        phone.toggle(StatusBarIcon.VOLUME, show = true)
        assertEquals("both of its names", "volte,wifi,nfc", phone.values[ICONS])
    }

    @Test
    fun showingTheLastHiddenIconLeavesAnEmptyList() {
        val phone = FakePhone(ICONS to "nfc")
        phone.toggle(StatusBarIcon.NFC, show = true)
        assertEquals("", phone.values[ICONS])
        assertTrue("not Android's default again", phone.icons().isShown(StatusBarIcon.HEADSET))
    }

    @Test
    fun android10IgnoresTheBatterySoItIsNotOffered() {
        val offered = listOf(26, 29, 36).map { version -> StatusBarIcon.BATTERY in FakePhone().apply { sdk = version }.icons().offered }
        assertEquals(listOf(true, false, true), offered)
    }

    @Test
    fun aFailedChangeShowsWhatThePhoneStillHas() {
        val phone = FakePhone().apply { intercept = { if (it.startsWith("settings put")) blocked else null } }
        val state = phone.toggle(StatusBarIcon.ALARM, show = false)
        assertTrue(checkNotNull(state.content).isShown(StatusBarIcon.ALARM))
        assertTrue(state.status, state.status.startsWith(TweakError.BLOCKED.text))
    }

    @Test
    fun aSettingThatCannotBeReadSaysSo() {
        val state = FakePhone().apply { intercept = { if (it.startsWith("settings get")) blocked else null } }.page(StatusBarIcons::read)
        assertNull(state.content)
        assertEquals("80bee couldn't read the page. ${TweakError.BLOCKED.text}", state.status)
    }

    @Test
    fun undoEmptiesColorsBeforeDeletingThem() {
        val phone = FakePhone()
        val theme = PhoneSetting.secure("theme_customization_overlay_packages")
        runBlocking { engine.apply(phone.connection, TweakStep(Tool.CUSTOM_COLORS, "Colors", listOf(SettingChange(theme, "{\"a\":1}")))) }
        phone.undoAll(engine)
        val key = "secure theme_customization_overlay_packages"
        assertEquals("One UI ignores a delete alone", "settings put $key '{}' && sleep 1 && settings delete $key", phone.writes.last())
        assertNull(phone.values[theme.id])
    }

    @Test
    fun colorsNeedAndroid12() {
        val state = FakePhone().apply { sdk = 30 }.page(CustomColors::read)
        assertNull(state.content)
        assertEquals("Needs Android 12 or newer.", state.status)
    }

    @Test
    fun theDirectionIsLockedAndUndone() {
        val phone = FakePhone(AUTO to "1")
        assertNull(checkNotNull(phone.page(ScreenRotation::read).content).direction)
        val state = phone.turn(1)
        assertEquals(listOf("0", "1", null, null), phone.rotation())
        assertEquals("Screen direction: landscape.", state.status)
        assertEquals(1, checkNotNull(state.content).direction)
        phone.undoAll(engine)
        assertEquals(listOf("1", null, null, null), phone.rotation())
    }

    @Test
    fun everyAppTurnsLockedOrNot() {
        val phone = FakePhone(AUTO to "1")
        phone.turnEveryApp(true)
        assertEquals("`fixed` would stop the screen from turning by itself", listOf("1", null, null, "true"), phone.rotation())
        phone.turn(3)
        assertEquals(listOf("0", "3", "enabled", "true"), phone.rotation())
        phone.turn(null)
        assertEquals(listOf("1", "3", "default", "true"), phone.rotation())
        phone.turn(1)
        phone.turnEveryApp(false)
        assertEquals(listOf("0", "1", "default", "false"), phone.rotation())
        phone.undoAll(engine)
        assertEquals(listOf("1", null, "default", "false"), phone.rotation())
    }

    @Test
    fun turningEveryAppBringsBackADirectionThatAndroidChanged() {
        val phone = FakePhone(AUTO to "0", DIRECTION to "1")
        phone.page(ScreenRotation::read) {
            phone.values[DIRECTION] = "0"
            change(checkNotNull(state.value.content).everyAppStep(true))
        }
        assertEquals(listOf("0", "1", "enabled", "true"), phone.rotation())
    }

    /** Seen on a Galaxy S26: Android set a direction from an earlier lock when the last command ran. */
    @Test
    fun anOldDirectionThatAndroidBringsBackIsReplaced() {
        val phone = FakePhone(AUTO to "0", DIRECTION to "1")
        phone.intercept = { command ->
            if (command == "wm fixed-to-user-rotation enabled") phone.values[DIRECTION] = "2"
            null
        }
        val state = phone.turnEveryApp(true)
        assertEquals(listOf("0", "1", "enabled", "true"), phone.rotation())
        assertEquals("Turn every app: on.", state.status)
        assertEquals(1, checkNotNull(state.content).direction)
        phone.undoAll(engine)
        assertEquals(listOf("0", "1", "default", "false"), phone.rotation())
    }

    @Test
    fun aTabletHeldSidewaysHasItsOwnNames() {
        fun names(ownSize: String) = checkNotNull(FakePhone().apply { size = ownSize }.page(ScreenRotation::read).content).directionNames.take(2)
        assertEquals(listOf("Portrait", "Landscape"), names("1080x2400"))
        assertEquals(listOf("Landscape", "Portrait"), names("2560x1600"))
    }

    @Test
    fun beforeAndroid12OnlyTheLockWorks() {
        val phone = FakePhone(AUTO to "1").apply { sdk = 26 }
        assertNull(checkNotNull(phone.turn(1).content).turnsEveryApp)
        assertEquals(listOf("0", "1", null, null), phone.rotation())
        assertTrue(phone.commands.none { "user-rotation" in it || "orientation-request" in it })
    }

    @Test
    fun rotationSettingsAreReadFromRealOutput() {
        fun read(capture: String, setting: PhoneSetting) =
            runCatching { runBlocking { setting.read(FakePhone().apply { intercept = Capture(capture)::reply }.connection) } }
        assertEquals("default", read("tweaks/rotation-sdk36", FixedRotation).getOrThrow())
        assertEquals("false", read("tweaks/rotation-sdk36", IgnoredAppDirections).getOrThrow())
        for (setting in listOf(FixedRotation, IgnoredAppDirections)) {
            assertEquals(TweakError.UNSUPPORTED, (read("tweaks/rotation-sdk29", setting).exceptionOrNull() as TweakException).error)
            assertEquals(setting, PhoneSetting.fromId(setting.id))
        }
    }

    private companion object {
        const val ICONS = "settings/secure/icon_blacklist"
        const val AUTO = "settings/system/accelerometer_rotation"
        const val DIRECTION = "settings/system/user_rotation"
    }
}
