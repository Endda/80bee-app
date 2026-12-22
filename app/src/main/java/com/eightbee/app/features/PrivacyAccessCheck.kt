package com.eightbee.app.features

import androidx.annotation.StringRes
import com.eightbee.app.R
import com.eightbee.app.TextRes
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager

/** Apps that can read the screen or notifications, with a button to turn that off. */
internal val PRIVACY_ACCESS_CHECKS = AccessCheck.entries.map { access ->
    PhoneCheck(access.titleRes) { conn, _ -> checkAccess(conn, access) }
}

private enum class AccessCheck(
    val kind: AccessKind,
    /** Used in the undo list. */
    val ability: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val noneRes: Int,
    @param:StringRes val noneAddedRes: Int,
    @param:StringRes val foundRes: Int,
    @param:StringRes val questionFormat: Int,
    @param:StringRes val warningRes: Int
) {
    SCREEN(
        AccessKind.SCREEN, "read the screen", R.string.privacy_screen_title, R.string.privacy_screen_none, R.string.privacy_screen_none_added,
        R.string.privacy_screen_found, R.string.privacy_screen_off_title_format, R.string.privacy_screen_off_warning
    ),
    NOTIFICATIONS(
        AccessKind.NOTIFICATIONS, "read notifications", R.string.privacy_notifications_title, R.string.privacy_notifications_none,
        R.string.privacy_notifications_none_added, R.string.privacy_notifications_found, R.string.privacy_notifications_off_title_format,
        R.string.privacy_notifications_off_warning
    )
}

/** The phone's main user, the only one whose changes the undo list covers. */
private const val MAIN_USER = "0"

/** The full names of the services with this access, by app. */
private suspend fun readServices(conn: ConnectionManager, kind: AccessKind, user: String): Map<String, List<String>> {
    val output = conn.read("settings --user $user get secure ${kind.setting}")
    if (output == "null") return emptyMap()
    val services = output.split(':').filter { it.isNotEmpty() }
    if (!services.all(AppAccess::isSafe)) throw UnusableAnswerException(R.string.privacy_access_unreadable)
    return services.map(AppAccess::fullName).distinct().groupBy { it.substringBefore('/') }
}

private suspend fun checkAccess(conn: ConnectionManager, access: AccessCheck): CheckFinding {
    val user = readCurrentUser(conn)
    val services = readServices(conn, access.kind, user)
    if (services.isEmpty()) return CheckFinding(CheckResult.GOOD, access.noneRes)
    val apps = readAddedApps(conn, user)
    val added = apps.filter { it.name in services }
    val others = (services.keys - added.map { it.name }.toSet()).map { named(R.string.privacy_access_other_format, it) }
    if (added.isEmpty()) return CheckFinding(CheckResult.GOOD, access.noneAddedRes, others)
    return CheckFinding(
        CheckResult.WARN, access.foundRes,
        added.map { TextRes(R.string.privacy_app_format, listOf(it.name, it.source)) } + others,
        if (user == MAIN_USER) added.map { turnOffAction(access, it.name, services.getValue(it.name)) } else emptyList()
    )
}

private fun turnOffAction(access: AccessCheck, app: String, services: List<String>) = CheckAction(
    label = named(R.string.privacy_access_off_format, app),
    question = CheckQuestion(named(access.questionFormat, app), named(R.string.privacy_access_off_message_format, TextRes(access.warningRes)))
) { conn, engine ->
    val label = "$app can't ${access.ability}"
    val changes = services.map { SettingChange(AppAccess(access.kind, it), AppAccess.OFF) }
    if (engine.apply(conn, TweakStep(Tool.PRIVACY_CHECK, label, changes))) "$label any more." else TweakEngine.NOT_CHANGED
}
