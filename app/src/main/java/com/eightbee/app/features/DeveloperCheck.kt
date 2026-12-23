package com.eightbee.app.features

import android.os.Build
import androidx.annotation.StringRes
import com.eightbee.app.R
import com.eightbee.app.TextRes
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager

/*
 * Developer Settings Check: finds developer settings that were left on and make a phone act strangely, each with a
 * button to turn it off. The rules match the site's (80bee-web/src/js/features/developer-check.js).
 */

/** The phone's main user, the only one whose changes the undo list covers. */
private const val MAIN_USER = "0"

/** Turns something off as one undo step. [done] says what that did, also in the undo list. */
private fun turnOff(label: TextRes, done: String, changes: List<SettingChange>, needsRestart: Boolean = false) =
    CheckAction(label) { conn, engine ->
        when {
            !engine.apply(conn, TweakStep(Tool.DEVELOPER_CHECK, done, changes)) -> TweakEngine.NOT_CHANGED
            needsRestart -> "$done. Restart the phone to finish."
            else -> "$done."
        }
    }

/** One switch that's normally off. [needsRestart]: Android only looks at it while it starts. */
private class LeftOnSetting(
    val setting: PhoneSetting,
    @param:StringRes val labelRes: Int,
    val done: String,
    val offValue: String? = "0",
    val needsRestart: Boolean = false,
    val isLeftOn: (String?) -> Boolean = { it == "1" }
) {
    suspend fun isOn(conn: ConnectionManager): Boolean = isLeftOn(setting.readIfSet(conn))

    fun turnOff() = turnOff(TextRes(labelRes), done, listOf(SettingChange(setting, offValue)), needsRestart)
}

private fun switchCheck(
    @StringRes titleRes: Int,
    @StringRes goodRes: Int,
    @StringRes foundRes: Int,
    switch: LeftOnSetting,
    result: CheckResult = CheckResult.WARN
) = PhoneCheck(titleRes) { conn, _ ->
    if (switch.isOn(conn)) CheckFinding(result, foundRes, actions = listOf(switch.turnOff())) else CheckFinding(CheckResult.GOOD, goodRes)
}

private val KEEP_ACTIVITIES = LeftOnSetting(
    PhoneSetting.global("always_finish_activities"), R.string.developer_activities_off, "Apps will stay where you left them", needsRestart = true
)
private val STAY_AWAKE = LeftOnSetting(
    PhoneSetting.global("stay_on_while_plugged_in"), R.string.developer_awake_off, "The screen can turn off while charging"
) { value -> (value?.toIntOrNull() ?: 0) > 0 }
private val DATA_SAVER = LeftOnSetting(
    DataSaver, R.string.developer_data_saver_off, "Data Saver is off", offValue = DataSaver.OFF
) { it == DataSaver.ON }
private val WIRELESS_DEBUGGING = LeftOnSetting(
    PhoneSetting.global("adb_wifi_enabled"), R.string.developer_wireless_off, "Wireless debugging is off"
)

/** Local and Wireless mode may be running on wireless debugging, so there it's only turned off on the phone itself. */
private suspend fun checkWirelessDebugging(conn: ConnectionManager): CheckFinding = when {
    !WIRELESS_DEBUGGING.isOn(conn) -> CheckFinding(CheckResult.GOOD, R.string.developer_wireless_good)
    conn.supportsFastboot -> CheckFinding(CheckResult.WARN, R.string.developer_wireless_found, actions = listOf(WIRELESS_DEBUGGING.turnOff()))
    else -> CheckFinding(CheckResult.WARN, R.string.developer_wireless_found, listOf(TextRes(R.string.developer_wireless_in_use)))
}

/** Android's own setting for this can't be written over adb, and it's gone after a restart. */
private suspend fun checkProcessLimit(conn: ConnectionManager): CheckFinding {
    val output = conn.read("dumpsys activity settings | grep -E '^ *(mOverrideMaxCachedProcesses|CUR_MAX_CACHED_PROCESSES)='")
    if ("CUR_MAX_CACHED_PROCESSES=" !in output) throw UnusableAnswerException(R.string.developer_limit_unreadable)
    val limit = Regex("mOverrideMaxCachedProcesses=(\\d+)").find(output)?.groupValues?.get(1)
        ?: return CheckFinding(CheckResult.GOOD, R.string.developer_limit_good)
    val detail = if (limit == "0") TextRes(R.string.developer_limit_none) else named(R.string.developer_limit_format, limit)
    return CheckFinding(CheckResult.BAD, R.string.developer_limit_found, listOf(detail))
}

private suspend fun checkDebugger(conn: ConnectionManager): CheckFinding {
    val waiting = LeftOnSetting(
        PhoneSetting.global("wait_for_debugger"), R.string.developer_debugger_off, "No app waits for a debugger", needsRestart = true
    )
    val app = if (waiting.isOn(conn)) PhoneSetting.global("debug_app").readIfSet(conn) else null
    if (app.isNullOrEmpty()) return CheckFinding(CheckResult.GOOD, R.string.developer_debugger_good)
    return CheckFinding(
        CheckResult.BAD, R.string.developer_debugger_found, listOf(named(R.string.check_name_only, app)), listOf(waiting.turnOff())
    )
}

/** Things drawn on the screen, by what they look like. */
private val DRAWN = mapOf(
    R.string.developer_taps to
        LeftOnSetting(PhoneSetting.system("show_touches"), R.string.developer_taps_off, "Touches are no longer shown"),
    R.string.developer_pointer to
        LeftOnSetting(PhoneSetting.system("pointer_location"), R.string.developer_pointer_off, "Pointer location is off"),
    R.string.developer_displays to LeftOnSetting(
        PhoneSetting.global("overlay_display_devices"), R.string.developer_displays_off, "The second screen is off", offValue = null
    ) { !it.isNullOrEmpty() },
    R.string.developer_mirrored to
        LeftOnSetting(PhoneSetting.global("debug.force_rtl"), R.string.developer_mirrored_off, "Mirroring is off", needsRestart = true)
)

/** These can only be on since the last restart. */
private val DRAWN_UNTIL_RESTART = mapOf(
    "debug.layout" to R.string.developer_layout,
    "debug.hwui.overdraw" to R.string.developer_overdraw,
    "debug.hwui.profile" to R.string.developer_profile,
    "debug.hwui.show_dirty_regions" to R.string.developer_updates,
    "debug.egl.force_msaa" to R.string.developer_msaa
)
private val OFF_VALUES = setOf("", "false", "0")

private suspend fun checkDrawn(conn: ConnectionManager): CheckFinding {
    val found = DRAWN.filterValues { it.isOn(conn) }
    val props = conn.queryKeyValues(DRAWN_UNTIL_RESTART.keys.associateWith { "getprop $it" })
    if (!props.keys.containsAll(DRAWN_UNTIL_RESTART.keys)) throw UnusableAnswerException(R.string.developer_drawn_unreadable)
    val untilRestart = DRAWN_UNTIL_RESTART.filterKeys { props[it] !in OFF_VALUES }.values
    if (found.isEmpty() && untilRestart.isEmpty()) return CheckFinding(CheckResult.GOOD, R.string.developer_drawn_good)
    return CheckFinding(
        CheckResult.WARN, R.string.developer_drawn_found,
        found.keys.map { TextRes(it) } + untilRestart.map { named(R.string.developer_until_restart_format, TextRes(it)) },
        found.values.map { it.turnOff() }
    )
}

private val SPEEDS = mapOf(
    "window_animation_scale" to R.string.developer_speed_windows,
    "transition_animation_scale" to R.string.developer_speed_apps,
    "animator_duration_scale" to R.string.developer_speed_inside
)

private suspend fun checkAnimations(conn: ConnectionManager): CheckFinding {
    val changed = SPEEDS.keys.associateWith { PhoneSetting.global(it).readIfSet(conn) }.filterValues { it != null && it.toFloatOrNull() != 1f }
    if (changed.isEmpty()) return CheckFinding(CheckResult.GOOD, R.string.developer_speed_good)
    val normal = changed.keys.map { SettingChange(PhoneSetting.global(it), "1") }
    return CheckFinding(
        CheckResult.WARN, R.string.developer_speed_found,
        changed.map { (key, speed) -> TextRes(R.string.check_named_format, listOf(TextRes(SPEEDS.getValue(key)), speed.orEmpty())) },
        listOf(turnOff(TextRes(R.string.developer_speed_reset), "Animations run at normal speed", normal))
    )
}

private suspend fun checkFakeLocation(conn: ConnectionManager): CheckFinding {
    val apps = readAppsAllowed(conn, AppOpKind.MOCK_LOCATION, MAIN_USER)
    if (apps.isEmpty()) return CheckFinding(CheckResult.GOOD, R.string.developer_location_good)
    return CheckFinding(
        CheckResult.WARN, R.string.developer_location_found,
        apps.map { named(R.string.check_name_only, it) },
        apps.map { app ->
            val change = SettingChange(AppOp(app, AppOpKind.MOCK_LOCATION), AppOp.DENY)
            turnOff(named(R.string.developer_location_off_format, app), "$app can't fake the location", listOf(change))
        }
    )
}

val DEVELOPER_CHECKS = listOf(
    switchCheck(
        R.string.developer_activities_title, R.string.developer_activities_good, R.string.developer_activities_found, KEEP_ACTIVITIES, CheckResult.BAD
    ),
    PhoneCheck(R.string.developer_limit_title) { conn, _ -> checkProcessLimit(conn) },
    PhoneCheck(R.string.developer_debugger_title) { conn, _ -> checkDebugger(conn) },
    PhoneCheck(R.string.developer_drawn_title) { conn, _ -> checkDrawn(conn) },
    PhoneCheck(R.string.developer_speed_title) { conn, _ -> checkAnimations(conn) },
    switchCheck(R.string.developer_awake_title, R.string.developer_awake_good, R.string.developer_awake_found, STAY_AWAKE),
    switchCheck(R.string.developer_data_saver_title, R.string.developer_data_saver_good, R.string.developer_data_saver_found, DATA_SAVER),
    PhoneCheck(R.string.developer_wireless_title, minSdk = Build.VERSION_CODES.R) { conn, _ -> checkWirelessDebugging(conn) },
    PhoneCheck(R.string.developer_location_title) { conn, _ -> checkFakeLocation(conn) }
)
