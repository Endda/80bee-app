package com.eightbee.app.features

import com.eightbee.app.PackageDatabase
import com.eightbee.app.R
import com.eightbee.app.TextRes
import com.eightbee.app.connection.ConnectionManager

/**
 * Apps without an icon, apps that didn't come from an app store, apps behind pop-up ads, and apps that can appear on top.
 * Who can read the screen, notifications and traffic is in PrivacyAccessCheck.kt and PrivacyNetworkCheck.kt.
 * The checks only read; turning something off is a button on the card.
 * They cover the phone user on screen, not a work profile or Secure Folder.
 * The commands, rules and wording match the site's (80bee-web/src/js/features/privacy-check.js).
 */
val PRIVACY_CHECKS = listOf(
    PhoneCheck(R.string.privacy_hidden_title) { conn, _ -> checkHidden(conn) },
    PhoneCheck(R.string.privacy_sideloaded_title) { conn, _ -> checkSideloaded(conn) },
    PhoneCheck(R.string.privacy_popups_title) { conn, _ -> checkPopups(conn) },
    PhoneCheck(R.string.privacy_overlays_title) { conn, _ -> checkOverlays(conn) }
) + PRIVACY_ACCESS_CHECKS + PRIVACY_NETWORK_CHECKS

private val STORES = mapOf(
    "com.android.vending" to "Google Play",
    "com.sec.android.app.samsungapps" to "Galaxy Store",
    "com.amazon.venezia" to "Amazon Appstore",
    "com.huawei.appmarket" to "Huawei AppGallery",
    "com.xiaomi.mipicks" to "Xiaomi GetApps",
    "com.xiaomi.market" to "Xiaomi GetApps",
    "com.heytap.market" to "Oppo App Market",
    "com.oppo.market" to "Oppo App Market",
    "com.vivo.appstore" to "vivo App Store",
    "org.fdroid.fdroid" to "F-Droid",
    "com.aurora.store" to "Aurora Store"
)

private val OTHER_SOURCES = mapOf(
    "com.google.android.packageinstaller" to R.string.privacy_source_file,
    "com.android.packageinstaller" to R.string.privacy_source_file,
    "com.sec.android.easyMover" to R.string.privacy_source_smart_switch,
    "null" to R.string.privacy_source_unknown
)

/** The start of the screen names that ad companies use for full-screen ads. */
private val AD_SCREENS = listOf(
    "com.google.android.gms.ads.", "com.applovin.", "com.unity3d.ads.", "com.unity3d.services.ads.", "com.facebook.ads.",
    "com.vungle.", "com.ironsource.", "com.mbridge.msdk.", "com.bytedance.sdk.openadsdk.", "com.inmobi.ads.",
    "com.chartboost.sdk.", "com.fyber.inneractive.", "com.startapp.sdk.", "com.adcolony.sdk.", "com.tapjoy.",
    "com.mopub.", "com.smaato.sdk.", "com.yandex.mobile.ads.", "com.my.target.", "com.amazon.device.ads.", "sg.bigo.ads."
)

private const val RECENT_APPS = 5

/** Printed after a list that was read to its end, to tell "none" from "no answer". */
private const val DONE = "done"

private const val LIST_INSTALL_TIMES =
    """dumpsys package packages | grep -E '^  Package \[|^    User [0-9]+: ceDataInode|firstInstallTime='"""
private const val LIST_OPENED_SCREENS =
    "dumpsys usagestats | grep -E '^ *user=|type=(ACTIVITY_RESUMED|MOVE_TO_FOREGROUND) '"

private val USER_ID = Regex("\\d+")
private val APP_LINE = Regex("package:(\\S+)\\s+installer=(\\S+)")
private val ICON_LINE = Regex("([\\w.]+)/\\S+")
private val PACKAGE_HEADING = Regex("^Package \\[(\\S+)]")
private val USER_HEADING = Regex("^User (\\d+):")
private val INSTALL_TIME = Regex("^firstInstallTime=(\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d)")
private val USAGE_HEADING = Regex("^\\s*user=", RegexOption.MULTILINE)
private val OPENED_SCREEN = Regex("time=\"([^\"]*)\" type=\\w+ package=(\\S+) class=(\\S+)")

internal class AddedApp(val name: String, val installer: String) {
    val isFromStore get() = installer in STORES

    val source: TextRes
        get() = STORES[installer]?.let { named(R.string.privacy_source_store_format, it) }
            ?: OTHER_SOURCES[installer]?.let { TextRes(it) }
            ?: named(R.string.privacy_source_other_format, installer)
}

private class OpenedScreen(val time: String, val app: String, val screen: String) {
    val isAd get() = AD_SCREENS.any(screen::startsWith)
}

internal suspend fun ConnectionManager.readLines(command: String) = read(command).lines().map { it.trim() }

internal suspend fun readCurrentUser(conn: ConnectionManager): String =
    conn.read("am get-current-user").takeIf(USER_ID::matches) ?: throw UnusableAnswerException(R.string.check_no_current_user)

/** Apps that didn't come with the phone and aren't disabled. */
internal suspend fun readAddedApps(conn: ConnectionManager, user: String): List<AddedApp> {
    val lines = conn.readLines("pm list packages -3 -e -i --user $user && echo $DONE")
    if (DONE !in lines) throw UnusableAnswerException(R.string.check_no_app_list)
    return lines.mapNotNull { line -> APP_LINE.matchEntire(line)?.destructured?.let { (name, installer) -> AddedApp(name, installer) } }
}

private suspend fun checkHidden(conn: ConnectionManager): CheckFinding {
    val user = readCurrentUser(conn)
    val apps = readAddedApps(conn, user)
    val withIcon = conn.readLines(
        "cmd package query-activities --brief --user $user -a android.intent.action.MAIN -c android.intent.category.LAUNCHER"
    ).mapNotNull { ICON_LINE.matchEntire(it)?.groupValues?.get(1) }.toSet()
    if (withIcon.isEmpty()) throw UnusableAnswerException(R.string.privacy_hidden_unreadable)

    val hidden = apps.filter { it.name !in withIcon }.sortedBy { it.isFromStore }
    if (hidden.isEmpty()) return CheckFinding(CheckResult.GOOD, R.string.privacy_hidden_none)
    return CheckFinding(
        CheckResult.WARN, R.string.privacy_hidden_found,
        hidden.map { TextRes(R.string.privacy_app_format, listOf(it.name, it.source)) }
    )
}

/** When each app was first installed for this user, as the phone writes it: "2026-12-22 15:21". */
private suspend fun readInstallTimes(conn: ConnectionManager, user: String): Map<String, String> {
    val times = mutableMapOf<String, String>()
    var name = ""
    var owner = user // Android 8 has one time per app, before any user
    for (line in conn.readLines(LIST_INSTALL_TIMES)) {
        PACKAGE_HEADING.find(line)?.let {
            name = it.groupValues[1]
            owner = user
        }
        USER_HEADING.find(line)?.let { owner = it.groupValues[1] }
        INSTALL_TIME.find(line)?.let { if (owner == user) times.putIfAbsent(name, it.groupValues[1]) }
    }
    return times
}

private suspend fun checkSideloaded(conn: ConnectionManager): CheckFinding {
    val user = readCurrentUser(conn)
    val sideloaded = readAddedApps(conn, user).filterNot { it.isFromStore }
    if (sideloaded.isEmpty()) return CheckFinding(CheckResult.GOOD, R.string.privacy_sideloaded_none)
    val times = readInstallTimes(conn, user)
    return CheckFinding(
        CheckResult.WARN, R.string.privacy_sideloaded_found,
        sideloaded.sortedByDescending { times[it.name].orEmpty() }.map {
            val time = times[it.name] ?: TextRes(R.string.privacy_date_unknown)
            TextRes(R.string.privacy_dated_app_format, listOf(time, it.name, it.source))
        }
    )
}

/** Screens that came to the front in about the last day, oldest first. */
private suspend fun readOpenedScreens(conn: ConnectionManager, user: String): List<OpenedScreen> {
    val block = conn.read(LIST_OPENED_SCREENS).split(USAGE_HEADING).drop(1).find { USER_ID.matchAt(it, 0)?.value == user }
        ?: throw UnusableAnswerException(R.string.privacy_popups_unreadable)
    return OPENED_SCREEN.findAll(block).map { it.destructured }
        .map { (time, app, screen) -> OpenedScreen(time, app, screen) }
        .toList()
}

private suspend fun checkPopups(conn: ConnectionManager): CheckFinding {
    val opened = readOpenedScreens(conn, readCurrentUser(conn))
    if (opened.isEmpty()) return CheckFinding(CheckResult.UNKNOWN, R.string.privacy_popups_not_recorded)

    val latest = mutableMapOf<String, OpenedScreen>()
    val adsInside = mutableSetOf<String>()
    val popups = mutableMapOf<String, OpenedScreen>()
    var previous: OpenedScreen? = null
    for (current in opened) {
        if (current.isAd) {
            // Coming back to an ad, such as from the store page it opened, isn't a pop-up
            val poppedUp = previous?.app != current.app && latest[current.app]?.screen != current.screen
            if (poppedUp) popups.putLast(current) else adsInside += current.app
        }
        latest.putLast(current)
        previous = current
    }

    if (popups.isNotEmpty()) {
        return CheckFinding(
            CheckResult.WARN, R.string.privacy_popups_found,
            popups.values.reversed().map { TextRes(R.string.privacy_popup_format, listOf(it.app, it.time)) }
        )
    }
    val recent = latest.values.filterNot { it.app.contains("launcher", ignoreCase = true) }.takeLast(RECENT_APPS).reversed()
    return CheckFinding(
        CheckResult.GOOD,
        if (adsInside.isEmpty()) R.string.privacy_popups_none else R.string.privacy_popups_inside,
        recent.map {
            TextRes(if (it.app in adsInside) R.string.privacy_app_with_ad_format else R.string.privacy_app_format, listOf(it.app, it.time))
        }
    )
}

/** Replaces the app's entry and moves it to the end, so the map stays in the order the apps were last seen. */
private fun MutableMap<String, OpenedScreen>.putLast(opened: OpenedScreen) {
    remove(opened.app)
    put(opened.app, opened)
}

/** The apps of [user] that are allowed to do this. */
internal suspend fun readAppsAllowed(conn: ConnectionManager, op: AppOpKind, user: String): List<String> {
    val lines = conn.readLines("appops query-op --user $user ${op.name} allow && echo $DONE")
    if (DONE !in lines) throw UnusableAnswerException(R.string.check_no_app_list)
    return lines.filter { it != DONE && PackageDatabase.isValidPackageName(it) } // "No operations." if there are none
}

private suspend fun checkOverlays(conn: ConnectionManager): CheckFinding {
    val user = readCurrentUser(conn)
    val added = readAddedApps(conn, user).map { it.name }
    val allowed = readAppsAllowed(conn, AppOpKind.SYSTEM_ALERT_WINDOW, user).filter { it in added }
    if (allowed.isEmpty()) return CheckFinding(CheckResult.GOOD, R.string.privacy_overlays_none)
    return CheckFinding(CheckResult.WARN, R.string.privacy_overlays_found, allowed.map { named(R.string.check_name_only, it) })
}
