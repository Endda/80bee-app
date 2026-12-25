package com.eightbee.app

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import com.eightbee.app.features.CustomColors
import com.eightbee.app.features.PaletteStyle
import com.eightbee.app.features.PageUnavailableException
import com.eightbee.app.features.PrefsTweakStore
import com.eightbee.app.features.ScreenRotation
import com.eightbee.app.features.StatusBarIcon
import com.eightbee.app.features.StatusBarIcons
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakStep
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Status Bar Icons, Custom Colors and Force Rotation, on a real Android. */
class SettingPagesDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("tweak_undo_test", Context.MODE_PRIVATE)
    private val connection = FakeConnectionManager(shellResponder = ::deviceShell)
    private val engine = TweakEngine(PrefsTweakStore(context, "tweak_undo_test"))

    @Before
    fun forgetChanges() = prefs.edit(commit = true) { clear() }

    @After
    fun undoAll() = runBlocking {
        assertEquals(emptyList<Any>(), engine.undo(connection, engine.list(connection).map { it.setting }.toSet()).failed)
    }

    private fun apply(step: TweakStep) = assertTrue(step.label, runBlocking { engine.apply(connection, step) })

    @Test
    fun iconsAreHiddenShownAndUndone() {
        fun icons() = runBlocking { StatusBarIcons.read(connection) }
        val before = icons()
        apply(before.step(StatusBarIcon.ALARM, show = false))
        assertEquals(before.hidden + "alarm_clock", icons().hidden)
        apply(icons().step(StatusBarIcon.HEADSET, show = true))
        assertTrue(icons().isShown(StatusBarIcon.HEADSET))
        assertFalse(icons().isShown(StatusBarIcon.ALARM))
        undoAll()
        assertEquals(before, icons())
    }

    @Test
    fun aColorIsUsedAndUndone() {
        fun colors() = runBlocking { CustomColors.read(connection) }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            assertTrue(runCatching { colors() }.exceptionOrNull() is PageUnavailableException)
            return
        }
        fun accent() = deviceShell("cmd overlay lookup android android:color/system_accent1_500").substringAfterLast(" ") // Samsung puts more before it
        fun layers() = deviceShell("cmd overlay list --user 0").lines().filter { it.startsWith("[x] com.android.systemui:") }
        fun waitFor(isDone: () -> Boolean) = repeat(50) { if (!isDone()) Thread.sleep(200) }
        val before = colors()
        val wallpaper = accent()
        val layersBefore = layers()
        try {
            apply(before.step("3B82F6", PaletteStyle.VIBRANT))
            waitFor { accent() == "#ff0072f2" }
            assertEquals("the same as on the site", "#ff0072f2", accent())
            assertTrue(colors().isChosen)
            assertEquals("3B82F6" to PaletteStyle.VIBRANT, colors().color to colors().style)
            apply(colors().wallpaperStep())
            // Not always the color from before: the owner may have picked another one of the wallpaper's
            waitFor { accent() != "#ff0072f2" }
            assertNotEquals("#ff0072f2", accent())
            assertFalse(colors().isChosen)
            undoAll()
            assertEquals(before, colors())
            waitFor { accent() == wallpaper }
            assertEquals(wallpaper, accent())
        } finally {
            undoAll()
            waitFor { accent() == wallpaper }
            // Android leaves its own color layers on, now with the old colors
            if (layersBefore.isEmpty()) layers().forEach { deviceShell("cmd overlay disable --user 0 ${it.removePrefix("[x] ")}") }
        }
    }

    /** Runs here because it needs Android's JSON. */
    @Test
    fun otherLooksAreKept() {
        val key = "android.theme.customization."
        fun look(vararg looks: Pair<String, String>) = JSONObject(looks.associate { (name, value) -> key + name to value })
        fun written(step: TweakStep) = JSONObject(checkNotNull(step.changes.single().value)).let { json -> json.keys().asSequence().associateWith(json::get) }
        val colors = CustomColors(
            look("font" to "com.font", "accent_color" to "AABBCC", "color_index" to "2", "system_palette" to "ffb1c5ff", "color_source" to "home_wallpaper")
                .toString()
        )
        assertFalse(colors.isChosen)
        assertEquals("B1C5FF" to PaletteStyle.TONAL_SPOT, colors.color to colors.style)
        assertEquals(
            mapOf("${key}font" to "com.font", "${key}system_palette" to "3B82F6", "${key}theme_style" to "RAINBOW", "${key}color_source" to "preset"),
            written(colors.step("3B82F6", PaletteStyle.RAINBOW))
        )
        assertEquals(mapOf("${key}font" to "com.font"), written(colors.wallpaperStep()))
        for (damaged in listOf(null, "", "{oops", "\"text\"", "null")) assertFalse("$damaged", CustomColors(damaged).isChosen)
    }

    @Test
    fun theDirectionIsLockedAndUndone() {
        fun rotation() = runBlocking { ScreenRotation.read(connection) }
        val before = rotation()
        assertNotEquals(2, before.direction)
        apply(before.directionStep(2))
        assertEquals(2, rotation().direction)
        if (before.turnsEveryApp != null) {
            apply(rotation().everyAppStep(true))
            assertEquals("enabled", deviceShell("wm fixed-to-user-rotation"))
            assertEquals(true, rotation().turnsEveryApp)
            apply(rotation().directionStep(null))
            assertEquals("default", deviceShell("wm fixed-to-user-rotation"))
        }
        assertEquals(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S, before.turnsEveryApp != null)
        undoAll()
        assertEquals(before, rotation())
    }
}
