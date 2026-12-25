package com.eightbee.app.features

import android.os.Build
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager

/** What Android does with apps that ask for a direction of their own. Android 12 and newer. */
sealed class RotationSetting(
    id: String,
    override val readCommand: String,
    private val setCommand: String,
    private val output: Regex,
    private vararg val values: String
) : PhoneSetting("wm_rotation/$id") {
    override fun accepts(value: String?): Boolean = value in values

    override suspend fun read(conn: ConnectionManager): String {
        val result = conn.runForTweak(readCommand)
        return output.find(result.output.trim())?.groupValues?.get(1)?.takeIf { it in values } ?: throw result.explain()
    }

    override fun writeCommand(value: String?): String = "$setCommand $value"
}

/** [ENABLED] keeps the screen in its locked direction, whatever apps ask for. */
data object FixedRotation : RotationSetting(
    "fixed", "wm fixed-to-user-rotation", "wm fixed-to-user-rotation", Regex("^(\\w+)$"),
    "default", "enabled", "disabled", "enabled_if_no_auto_rotation"
) {
    const val DEFAULT = "default"
    const val ENABLED = "enabled"
}

/** "true" lets the screen turn even if an app asks to stay upright. */
data object IgnoredAppDirections : RotationSetting(
    "ignore_apps", "wm get-ignore-orientation-request", "wm set-ignore-orientation-request",
    Regex("^ignoreOrientationRequest (true|false)\\b"), "true", "false"
)

/**
 * The screen's direction, by the rules of the site (80bee-web/src/js/features/force-rotation.js).
 *
 * Android has two settings for apps that only want to be upright: [IgnoredAppDirections] works while the screen turns by
 * itself, [FixedRotation] while its direction is locked. With [FixedRotation] on, the screen doesn't turn by itself, so
 * it's only on while locked. Without it, Android turns a landscape lock into a portrait one as soon as something
 * upright is on the screen.
 *
 * While [IgnoredAppDirections] is on, Android (DisplayRotationReversionController) remembers the locked direction when an
 * app that wants no turning is in front, like many home screens, and sets it again later. If the setting was turned off
 * in between, that's as soon as it's back on, so each step checks its direction again at the end.
 */
data class ScreenRotation(
    /** Android's `user_rotation`, 0 to 3, or null while the screen turns by itself. */
    val direction: Int?,
    /** Whether the device is held sideways normally, like many tablets. */
    private val isSideways: Boolean,
    /** Null if this Android version can't turn every app. */
    val turnsEveryApp: Boolean?,
    private val fixed: String? = null
) {
    /** Counted from how the device is held normally. */
    val directionNames: List<String> get() = if (isSideways) SIDEWAYS_NAMES else UPRIGHT_NAMES

    fun directionStep(wanted: Int?) = stepOf(
        "Screen direction: ${wanted?.let { directionNames[it].lowercase() } ?: "turns by itself"}",
        directionChanges(wanted) + fixedChanges(wanted, turnsEveryApp == true)
    )

    /** Sets the direction again too: Android may have changed it since. */
    fun everyAppStep(turn: Boolean) = stepOf(
        "Turn every app: ${if (turn) "on" else "off"}",
        directionChanges(direction) + SettingChange(IgnoredAppDirections, turn.toString()) + fixedChanges(direction, turn)
    )

    private fun directionChanges(wanted: Int?) = listOfNotNull(
        SettingChange(AUTO, if (wanted == null) "1" else "0"),
        wanted?.let { SettingChange(DIRECTION, it.toString()) }
    )

    /** [FixedRotation] is left alone unless it's needed, or would get in the way. */
    private fun fixedChanges(wanted: Int?, everyApp: Boolean): List<SettingChange> = when {
        turnsEveryApp == null -> emptyList()
        everyApp && wanted != null -> listOf(SettingChange(FixedRotation, FixedRotation.ENABLED))
        fixed == FixedRotation.ENABLED -> listOf(SettingChange(FixedRotation, FixedRotation.DEFAULT))
        else -> emptyList()
    }

    companion object {
        private val AUTO = PhoneSetting.system("accelerometer_rotation")
        private val DIRECTION = PhoneSetting.system("user_rotation")
        private val UPRIGHT_NAMES = listOf("Portrait", "Landscape", "Portrait, upside down", "Landscape, other way around")
        private val SIDEWAYS_NAMES = listOf("Landscape", "Portrait", "Landscape, other way around", "Portrait, upside down")

        private fun stepOf(label: String, changes: List<SettingChange>) = TweakStep(Tool.FORCE_ROTATION, label, changes, checkAgain = true)

        suspend fun read(conn: ConnectionManager): ScreenRotation {
            val size = ScreenValue.parse(conn.read("wm size"))?.own.orEmpty().split('x').mapNotNull { it.toIntOrNull() }
            val isAuto = AUTO.readIfSet(conn) == "1"
            val direction = DIRECTION.readIfSet(conn)?.toIntOrNull()?.takeIf { it in UPRIGHT_NAMES.indices } ?: 0
            val canTurnEveryApp = conn.sdkInt() >= Build.VERSION_CODES.S
            return ScreenRotation(
                direction = direction.takeIf { !isAuto },
                isSideways = size.size == 2 && size[0] > size[1],
                turnsEveryApp = if (canTurnEveryApp) IgnoredAppDirections.read(conn) == "true" else null,
                fixed = if (canTurnEveryApp) FixedRotation.read(conn) else null
            )
        }
    }
}
