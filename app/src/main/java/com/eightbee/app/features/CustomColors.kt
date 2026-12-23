package com.eightbee.app.features

import android.os.Build
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager
import org.json.JSONException
import org.json.JSONObject

/** How Android mixes a color into a palette, by Android's own names. A version without a style uses the first one. */
enum class PaletteStyle(val label: String) {
    TONAL_SPOT("Standard"),
    SPRITZ("Muted"),
    VIBRANT("Vibrant"),
    EXPRESSIVE("Expressive"),
    RAINBOW("Rainbow"),
    FRUIT_SALAD("Fruit salad"),
    MONOCHROMATIC("Black and white")
}

/** Colors to pick by name. [hex] is red, green and blue, like every color here. */
enum class NamedColor(val label: String, val hex: String) {
    RED("Red", "EF4444"),
    ORANGE("Orange", "F97316"),
    YELLOW("Yellow", "EAB308"),
    GREEN("Green", "22C55E"),
    TEAL("Teal", "14B8A6"),
    BLUE("Blue", "3B82F6"),
    PURPLE("Purple", "8B5CF6"),
    PINK("Pink", "EC4899"),
    BROWN("Brown", "92400E")
}

/**
 * The colors of menus, buttons and themed icons, by the rules of the site (80bee-web/src/js/features/custom-colors.js).
 * Android keeps them in one JSON [setting] along with other looks, such as fonts, and those stay as they are.
 */
data class CustomColors(private val setting: String?) {
    private val theme = try {
        JSONObject(setting.orEmpty())
    } catch (_: JSONException) {
        JSONObject() // not set, or damaged: Android ignores it too
    }

    /** The color in use, or the last one Android took from the wallpaper. */
    val color: String? = SAVED_COLOR.matchEntire(theme.optString(COLOR))?.groupValues?.get(1)?.uppercase()

    /** False if the colors come from the wallpaper. */
    val isChosen: Boolean = color != null && theme.optString(SOURCE) == PRESET
    val style: PaletteStyle = PaletteStyle.entries.find { it.name == theme.optString(STYLE) } ?: PaletteStyle.TONAL_SPOT

    fun step(color: String, style: PaletteStyle) =
        stepOf("Colors: #$color", mapOf(COLOR to color, STYLE to style.name, SOURCE to PRESET))

    fun wallpaperStep() = stepOf("Colors: from the wallpaper", emptyMap())

    private fun stepOf(label: String, colors: Map<String, String>): TweakStep {
        val changed = JSONObject()
        theme.keys().asSequence().filter { it !in COLOR_KEYS }.forEach { changed.put(it, theme.get(it)) }
        colors.forEach { (key, value) -> changed.put(key, value) }
        return TweakStep(Tool.CUSTOM_COLORS, label, listOf(SettingChange(THEME, changed.toString())))
    }

    companion object {
        private val THEME = PhoneSetting.secure("theme_customization_overlay_packages")
        private const val PREFIX = "android.theme.customization."
        private const val COLOR = "${PREFIX}system_palette"
        private const val STYLE = "${PREFIX}theme_style"
        private const val SOURCE = "${PREFIX}color_source"
        private const val PRESET = "preset"

        /** What Android's own wallpaper and style page saves with a color it picked. */
        private val COLOR_KEYS = setOf(COLOR, STYLE, SOURCE, "${PREFIX}accent_color", "${PREFIX}color_index", "${PREFIX}color_both")
        private val SAVED_COLOR = Regex("#?(?:[\\da-fA-F]{2})?([\\da-fA-F]{6})")
        private val COLOR_CODE = Regex("[\\dA-F]{6}")

        fun isColor(code: String): Boolean = COLOR_CODE.matches(code)

        suspend fun read(conn: ConnectionManager): CustomColors {
            if (conn.sdkInt() < Build.VERSION_CODES.S) throw PageUnavailableException("Needs Android 12 or newer.")
            return CustomColors(THEME.readIfSet(conn))
        }
    }
}
