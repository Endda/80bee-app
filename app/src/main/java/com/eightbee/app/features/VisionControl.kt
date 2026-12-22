package com.eightbee.app.features

import com.eightbee.app.R
import com.eightbee.app.Tool
import com.eightbee.app.ToolState
import com.eightbee.app.UnavailableReason
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

data class VisionOption(val value: String, val label: String)

/**
 * What the phone has for a [VisionControl]: a [value] with its name, or the [problem] that keeps it from being used.
 * [options] is null for a switch, whose value is "1" or "0".
 */
data class VisionState(
    val value: String? = null,
    val valueLabel: String = "",
    val options: List<VisionOption>? = null,
    val problem: UnavailableReason? = null
) {
    val isOn: Boolean get() = value == VisionControl.ON
}

/** What the phone answered to [VisionControl.QUERIES]. Empty if it didn't answer. */
class VisionReading(private val answers: Map<String, String>) {
    val sdk: Int get() = answers[SDK]?.toIntOrNull() ?: 0

    /** The TalkBack service, or null. Samsung ships its own copy under another name. */
    val talkback: String?
        get() = answer(SERVICES).split(' ').firstOrNull(TALKBACK::matches)?.let(::fullServiceName)

    val hasExtraDim: Boolean get() = !NO_EXTRA_DIM.containsMatchIn(answer(COLOR_DISPLAY))
    val hasCameraLight: Boolean get() = answer(CAMERA_LIGHT).isNotEmpty()
    internal val density: ScreenValue? get() = ScreenValue.parse(answer(DENSITY))
    internal val size: ScreenValue? get() = ScreenValue.parse(answer(SIZE))

    /** A setting's value, or "" if it was never set. */
    fun text(setting: PhoneSetting): String = answer(setting.id).takeIf { it != "null" }.orEmpty()

    /** A number as Android may write it ("1.0") in the form the options use ("1"). */
    fun number(setting: PhoneSetting, default: String): String =
        text(setting).toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString() ?: default

    private fun answer(name: String) = answers[name].orEmpty()

    companion object {
        private const val SDK = "sdk"
        private const val SERVICES = "services"
        private const val COLOR_DISPLAY = "color_display"
        private const val CAMERA_LIGHT = "camera_light"
        private const val DENSITY = "density"
        private const val SIZE = "size"
        private const val ON_ONE_LINE = " | tr '\\n' ' '" // queryKeyValues keeps only the first line

        private val TALKBACK = Regex("[\\w.]+/[\\w.$]*\\.TalkBackService")
        private val NO_EXTRA_DIM = Regex("Reduce bright colors:\\s+Not available")

        /** Everything that isn't a setting. */
        internal val QUERIES = mapOf(
            SDK to "getprop ro.build.version.sdk",
            SERVICES to "cmd package query-services --components -a android.accessibilityservice.AccessibilityService$ON_ONE_LINE",
            COLOR_DISPLAY to "dumpsys color_display$ON_ONE_LINE",
            CAMERA_LIGHT to "pm list features | grep -Fx feature:android.hardware.camera.flash",
            DENSITY to "wm density$ON_ONE_LINE",
            SIZE to "wm size$ON_ONE_LINE"
        )
    }
}

/** How a control reads and changes the phone. [read] returns null if the value can't be worked out. */
private class Spec(
    val settings: List<PhoneSetting>,
    val read: (VisionReading) -> String?,
    val changes: (value: String, reading: VisionReading) -> List<SettingChange>,
    val options: ((VisionReading) -> List<VisionOption>)? = null,
    /** Names a value that isn't one of the [options]. */
    val custom: (String) -> String = { it }
)

/** A switch for one setting that is a number: anything above 0 is on. */
private fun switch(setting: PhoneSetting, on: String = VisionControl.ON) = Spec(
    listOf(setting),
    read = { if (it.number(setting, "0").toDouble() > 0) VisionControl.ON else VisionControl.OFF },
    changes = { value, _ -> listOf(SettingChange(setting, if (value == VisionControl.ON) on else "0")) }
)

/** A list of values for one setting that is a number. */
private fun choice(
    setting: PhoneSetting,
    default: String,
    options: (VisionReading) -> List<VisionOption>,
    custom: (String) -> String
) = Spec(
    listOf(setting),
    read = { it.number(setting, default) },
    changes = { value, _ -> listOf(SettingChange(setting, value)) },
    options = options,
    custom = custom
)

private fun optionsOf(vararg options: Pair<String, String>) = options.map { (value, label) -> VisionOption(value, label) }

// Color correction and grayscale are modes of the same setting
private val COLOR_MODE = PhoneSetting.secure("accessibility_display_daltonizer")
private val COLOR_MODE_ON = PhoneSetting.secure("accessibility_display_daltonizer_enabled")
private const val GRAYSCALE_MODE = "0"
private const val DEFAULT_COLOR_MODE = "12" // Android's own

/** The color mode in use, or null if it's off. */
private fun colorMode(reading: VisionReading): String? =
    if (reading.text(COLOR_MODE_ON) == "1") reading.text(COLOR_MODE).ifEmpty { DEFAULT_COLOR_MODE } else null

private fun colorModeChanges(mode: String?) = listOfNotNull(
    mode?.let { SettingChange(COLOR_MODE, it) },
    SettingChange(COLOR_MODE_ON, if (mode == null) "0" else "1")
)

private val DIM_LEVEL = PhoneSetting.secure("reduce_bright_colors_level")
private val DIM_ON = PhoneSetting.secure("reduce_bright_colors_activated")
private const val DIM_UNKNOWN_LEVEL = "on"

private val SHORTCUT_APPS = PhoneSetting.secure("accessibility_shortcut_target_service")
private val SHORTCUT_ON = PhoneSetting.secure("accessibility_shortcut_enabled")

/** Up to Android 10 the volume key shortcut starts only one app, and has a switch of its own. */
private val VisionReading.hasSingleShortcut get() = sdk < 30

/** "app/.Service" in full, as Android's settings write it: "app/app.Service". */
private fun fullServiceName(service: String) = service.replace("/.", "/${service.substringBefore('/')}.")

private fun shortcutApps(reading: VisionReading) =
    reading.text(SHORTCUT_APPS).split(':').filter { it.isNotEmpty() }.map(::fullServiceName)

private fun talkbackShortcutChanges(value: String, reading: VisionReading): List<SettingChange> {
    val added = listOfNotNull(reading.talkback.takeIf { value == VisionControl.ON })
    if (reading.hasSingleShortcut) return added.map { SettingChange(SHORTCUT_APPS, it) } + SettingChange(SHORTCUT_ON, value)
    val apps = shortcutApps(reading) - setOfNotNull(reading.talkback) + added
    return listOf(SettingChange(SHORTCUT_APPS, apps.joinToString(":")))
}

private const val LARGE_DISPLAY = "Large"
private val DISPLAY_SIZES = listOf("Small" to 0.85, "Default" to 1.0, LARGE_DISPLAY to 1.1, "Larger" to 1.2, "Largest" to 1.3)
private const val SMALLEST_WIDTH_DP = 320 // Android's own limit: apps aren't made for less

/** The densities to offer, worked out like Android's own Display size setting. */
private fun displaySizes(reading: VisionReading): List<VisionOption> {
    fun width(size: String?): Int? = size?.split('x')?.mapNotNull { it.toIntOrNull() }?.minOrNull()
    val ownDensity = reading.density?.own?.toIntOrNull() ?: return emptyList()
    val ownWidth = width(reading.size?.own) ?: return emptyList()
    val currentWidth = width(reading.size?.current) ?: return emptyList()
    // A phone set to a lower resolution than its screen (common on Samsung) has a lower normal density too
    val normal = (ownDensity.toDouble() * currentWidth / ownWidth).roundToInt()
    val most = maxOf(normal, floor(currentWidth * 160.0 / SMALLEST_WIDTH_DP).toInt())
    return DISPLAY_SIZES.map { (label, scale) -> VisionOption(minOf((normal * scale).roundToInt(), most).toString(), label) }
        .distinctBy { it.value }
}

private fun describeTime(ms: String): String {
    val seconds = (ms.toDouble() / 1000).roundToInt()
    return if (seconds % 60 == 0) "${seconds / 60} minutes" else "$seconds seconds"
}

/**
 * The controls of Vision and Comfort, the same as on the site (80bee-web/src/js/features/vision-comfort.js).
 * [label] names one in the undo list. [state] is [ToolState.UNTESTED] for a control to hide in release builds.
 */
enum class VisionControl(
    val label: String,
    private val spec: Spec,
    /** The value for the large-text setup. */
    private val large: ((List<VisionOption>) -> String)? = null,
    private val minSdk: Int = 0,
    private val minAndroid: String = "",
    val state: ToolState = ToolState.BETA,
    /** Why this phone can't do it, as a string resource, or null. */
    private val missing: (VisionReading) -> Int? = { null }
) {
    FONT_SIZE(
        "Font size",
        choice(
            PhoneSetting.system("font_scale"), "1",
            // Android 14 made text above 130% fit better, and added the last two sizes
            options = { reading ->
                optionsOf("0.85" to "Small", "1" to "Default", "1.15" to "Large", "1.3" to "Larger", "1.5" to "150%") +
                    if (reading.sdk >= 34) optionsOf("1.8" to "180%", "2" to "200%") else emptyList()
            },
            custom = { "${(it.toDouble() * 100).roundToInt()}%" }
        ),
        large = { "1.3" }
    ),
    BOLD_TEXT(
        "Bold text", switch(PhoneSetting.secure("font_weight_adjustment"), on = "300"),
        large = { ON }, minSdk = 31, minAndroid = "12"
    ),
    HIGH_CONTRAST("High contrast text", switch(PhoneSetting.secure("high_text_contrast_enabled")), large = { ON }),
    DISPLAY_SIZE(
        "Display size",
        Spec(
            emptyList(),
            read = { reading -> reading.density?.current.takeIf { displaySizes(reading).isNotEmpty() } },
            changes = { value, _ -> listOf(SettingChange(ScreenDensity, value)) },
            options = ::displaySizes,
            custom = { "$it DPI" }
        ),
        large = { options -> (options.find { it.label == LARGE_DISPLAY } ?: options.last()).value }
    ),
    TOUCH_AND_HOLD(
        "Touch and hold delay",
        choice(
            PhoneSetting.secure("long_press_timeout"), "400",
            options = { optionsOf("400" to "Short", "1000" to "Medium", "1500" to "Long") },
            custom = { "$it ms" }
        ),
        large = { "1000" }
    ),
    TALKBACK_SHORTCUT(
        "TalkBack shortcut",
        Spec(
            listOf(SHORTCUT_APPS, SHORTCUT_ON),
            read = {
                val isOn = it.talkback in shortcutApps(it) && !(it.hasSingleShortcut && it.text(SHORTCUT_ON) == "0")
                if (isOn) ON else OFF
            },
            changes = ::talkbackShortcutChanges
        ),
        missing = { if (it.talkback == null) R.string.vision_no_talkback else null }
    ),
    MAGNIFY("Triple-tap to zoom", switch(PhoneSetting.secure("accessibility_display_magnification_enabled"))),
    GRAYSCALE(
        "Grayscale",
        Spec(
            listOf(COLOR_MODE, COLOR_MODE_ON),
            read = { if (colorMode(it) == GRAYSCALE_MODE) ON else OFF },
            changes = { value, _ -> colorModeChanges(GRAYSCALE_MODE.takeIf { value == ON }) }
        )
    ),
    COLOR_CORRECTION(
        "Color correction",
        Spec(
            listOf(COLOR_MODE, COLOR_MODE_ON),
            read = { reading -> colorMode(reading).takeIf { it != GRAYSCALE_MODE } ?: OFF },
            changes = { value, _ -> colorModeChanges(value.takeIf { it != OFF }) },
            options = {
                optionsOf(OFF to "Off", "12" to "Red-green, green is weak", "11" to "Red-green, red is weak", "13" to "Blue-yellow")
            },
            custom = { "Mode $it" }
        )
    ),
    INVERT_COLORS("Invert colors", switch(PhoneSetting.secure("accessibility_display_inversion_enabled"))),

    /** Untested because no emulator has it. */
    EXTRA_DIM(
        "Extra dim",
        Spec(
            listOf(DIM_LEVEL, DIM_ON),
            read = { if (it.text(DIM_ON) == "1") it.number(DIM_LEVEL, DIM_UNKNOWN_LEVEL) else OFF },
            changes = { value, _ ->
                listOfNotNull(
                    SettingChange(DIM_LEVEL, value).takeIf { value != OFF },
                    SettingChange(DIM_ON, if (value == OFF) "0" else "1")
                )
            },
            options = { optionsOf(OFF to "Off", "25" to "A little", "50" to "Medium", "75" to "A lot") },
            custom = { if (it == DIM_UNKNOWN_LEVEL) "On" else "$it%" }
        ),
        minSdk = 31, minAndroid = "12", state = ToolState.UNTESTED,
        missing = { if (it.hasExtraDim) null else R.string.vision_no_extra_dim }
    ),
    MONO_SOUND("Mono sound", switch(PhoneSetting.system("master_mono"))),
    SOUND_BALANCE(
        "Sound balance",
        choice(
            PhoneSetting.system("master_balance"), "0",
            options = {
                optionsOf(
                    "-1" to "Left only", "-0.5" to "More on the left", "0" to "Even", "0.5" to "More on the right", "1" to "Right only"
                )
            },
            custom = { "${(abs(it.toDouble()) * 100).roundToInt()}% to the ${if (it.toDouble() < 0) "left" else "right"}" }
        ),
        minSdk = 29, minAndroid = "10"
    ),
    SCREEN_FLASH("Screen flash", switch(PhoneSetting.system("screen_flash_notification")), minSdk = 34, minAndroid = "14"),

    /** Untested because the emulator reports a light, but it can't be switched on. */
    CAMERA_LIGHT_FLASH(
        "Camera light flash", switch(PhoneSetting.system("camera_flash_notification")),
        minSdk = 34, minAndroid = "14", state = ToolState.UNTESTED,
        missing = { if (it.hasCameraLight) null else R.string.vision_no_camera_light }
    ),
    SCREEN_TIMEOUT(
        "Screen timeout",
        choice(
            PhoneSetting.system("screen_off_timeout"), "60000",
            options = {
                optionsOf(
                    "15000" to "15 seconds", "30000" to "30 seconds", "60000" to "1 minute", "120000" to "2 minutes",
                    "300000" to "5 minutes", "600000" to "10 minutes", "1800000" to "30 minutes", "2147483647" to "Never"
                )
            },
            custom = ::describeTime
        )
    ),

    /** The value covers chargers, USB and wireless. */
    STAY_AWAKE("Stay awake while charging", switch(PhoneSetting.global("stay_on_while_plugged_in"), on = "7"));

    val isSwitch: Boolean get() = spec.options == null

    fun stateOn(reading: VisionReading): VisionState {
        if (reading.sdk == 0) return UNREADABLE
        if (reading.sdk < minSdk) return VisionState(problem = UnavailableReason(R.string.reason_android, listOf(minAndroid)))
        missing(reading)?.let { return VisionState(problem = UnavailableReason(it)) }
        val value = spec.read(reading) ?: return UNREADABLE
        val options = spec.options?.invoke(reading)
        return VisionState(value, describe(value, options), options)
    }

    fun step(value: String, reading: VisionReading): TweakStep =
        stepOf("$label: ${describe(value, spec.options?.invoke(reading)).lowercase()}", spec.changes(value, reading))

    private fun describe(value: String, options: List<VisionOption>?): String = when {
        options == null -> if (value == ON) "On" else "Off"
        else -> options.find { it.value == value }?.label ?: spec.custom(value)
    }

    /** What the large-text setup changes here: nothing if this phone can't do it, or already has it this large or larger. */
    private fun largeChanges(reading: VisionReading): List<SettingChange> {
        val state = stateOn(reading)
        val now = state.value?.toDoubleOrNull() ?: return emptyList()
        val wanted = large?.invoke(state.options.orEmpty()) ?: return emptyList()
        return if (wanted.toDouble() > now) spec.changes(wanted, reading) else emptyList()
    }

    companion object {
        const val ON = "1"
        const val OFF = "0"
        private val UNREADABLE = VisionState(problem = UnavailableReason(R.string.vision_unreadable))

        internal val QUERIES: Map<String, String> =
            VisionReading.QUERIES + entries.flatMap { it.spec.settings }.associate { it.id to it.readCommand }

        /** Null if there's nothing to make larger. */
        fun largeTextStep(reading: VisionReading): TweakStep? =
            entries.flatMap { it.largeChanges(reading) }.takeIf { it.isNotEmpty() }?.let { stepOf("Large-text setup", it) }

        private fun stepOf(label: String, changes: List<SettingChange>) =
            TweakStep(Tool.VISION_COMFORT, label, changes, askToKeep = changes.any { it.setting == ScreenDensity })
    }
}
