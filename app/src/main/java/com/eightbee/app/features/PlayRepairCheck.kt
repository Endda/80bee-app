package com.eightbee.app.features

import androidx.annotation.StringRes
import com.eightbee.app.R
import com.eightbee.app.TextRes
import com.eightbee.app.connection.ConnectionManager

/*
 * Play Store Repair: finds the apps the Play Store needs that were removed, turned off or paused, and puts them back.
 * The rules match the site's (80bee-web/src/js/features/play-repair.js).
 */

private const val STORE = "com.android.vending"
private const val PLAY_SERVICES = "com.google.android.gms"

/**
 * In the order they're put back: the Play Store last, once the rest is there. Media Storage has three names, depending
 * on the Android version, and a phone has one or two of them.
 */
private val NEEDED = mapOf(
    "com.android.providers.downloads" to "Download Manager",
    "com.android.providers.media" to "Media Storage",
    "com.google.android.providers.media.module" to "Media Storage",
    "com.android.providers.media.module" to "Media Storage",
    "com.google.android.gsf" to "Google Services Framework",
    PLAY_SERVICES to "Google Play services",
    STORE to "Google Play Store"
)

private val READ_STATES = "for p in ${NEEDED.keys.joinToString(" ")}; do " +
    "echo \"\$p \$(dumpsys package \$p 2>/dev/null | grep -E '^ +User 0: .*installed=' | head -1)\"; done"

/** What can be wrong with an app, in the order it has to be fixed. */
private enum class AppProblem(@param:StringRes val lineRes: Int, private val sign: Regex, val fix: String) {
    REMOVED(R.string.play_repair_removed_format, Regex("\\binstalled=false\\b"), "cmd package install-existing --user 0"),
    TURNED_OFF(R.string.play_repair_disabled_format, Regex("\\benabled=[234]\\b"), "pm enable --user 0"),
    PAUSED(R.string.play_repair_paused_format, Regex("\\bsuspended=true\\b"), "pm unsuspend --user 0");

    fun isIn(state: String) = sign.containsMatchIn(state)
}

/** The needed apps this phone has, each with what's wrong with it. */
private suspend fun readNeededApps(conn: ConnectionManager): Map<String, List<AppProblem>> {
    val states = conn.read(READ_STATES).lines().associate { it.substringBefore(' ') to it.substringAfter(' ', "").trim() }
    if (!states.keys.containsAll(NEEDED.keys)) throw UnusableAnswerException(R.string.check_no_app_list)
    return NEEDED.keys.filter { states.getValue(it).isNotEmpty() }
        .associateWith { app -> AppProblem.entries.filter { it.isIn(states.getValue(app)) } }
}

private fun Map<String, List<AppProblem>>.broken() = filterValues { it.isNotEmpty() }

private fun names(apps: Collection<String>) = apps.map(NEEDED::getValue).distinct().joinToString()

private fun turnOnAction(broken: Map<String, List<AppProblem>>) = CheckAction(
    TextRes(R.string.play_repair_turn_on),
    CheckQuestion(
        TextRes(R.string.play_repair_turn_on_title),
        named(R.string.play_repair_turn_on_message_format, names(broken.keys)),
        R.string.play_repair_turn_on_confirm
    )
) { conn, _ ->
    for ((app, problems) in broken) problems.forEach { conn.runShellExact("${it.fix} $app") }
    val left = readNeededApps(conn).broken()
    if (left.isEmpty()) {
        "Everything is back on. Restart the phone, then try the Play Store."
    } else {
        "The phone didn't turn on: ${names(left.keys)}. If a school, company or another app manages this phone, it may be keeping them off."
    }
}

private val CLEAR_STORE = CheckAction(
    TextRes(R.string.play_repair_clear),
    CheckQuestion(
        TextRes(R.string.play_repair_clear_title),
        TextRes(R.string.play_repair_clear_message),
        R.string.play_repair_clear_confirm
    )
) { conn, _ ->
    if (conn.read("pm clear --user 0 $STORE") == "Success") "Cleared. Open the Play Store on the phone and check its settings."
    else "The phone didn't clear the Play Store's data."
}

val PLAY_REPAIR_CHECKS = listOf(
    PhoneCheck(R.string.play_repair_apps_title) { conn, _ ->
        val apps = readNeededApps(conn)
        val broken = apps.broken()
        val missing = listOf(PLAY_SERVICES, STORE) - apps.keys
        when {
            broken.isNotEmpty() -> CheckFinding(
                CheckResult.BAD,
                R.string.play_repair_broken,
                broken.flatMap { (app, problems) -> problems.map { named(it.lineRes, "${NEEDED[app]} ($app)") } },
                listOf(turnOnAction(broken))
            )
            missing.isNotEmpty() -> CheckFinding(CheckResult.WARN, named(R.string.play_repair_missing_format, names(missing)))
            // Only offered now: clearing it can't help while something it needs is off.
            else -> CheckFinding(CheckResult.GOOD, R.string.play_repair_good, actions = listOf(CLEAR_STORE))
        }
    }
)
