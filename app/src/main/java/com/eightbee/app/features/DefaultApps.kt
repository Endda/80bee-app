package com.eightbee.app.features

import com.eightbee.app.BloatInfo
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager

/** A role's [current] app, if it has one, and the [apps] that could have it, by name. */
data class RoleState(val role: DefaultRole, val current: PhoneApp?, val apps: List<PhoneApp>) {
    /** What the user can choose; null is "none". */
    val choices: List<PhoneApp?> get() = if (role.canBeNone || current == null) listOf(null) + apps else apps

    /** Gives the role to [app], or to none if it's null. */
    fun step(app: PhoneApp?) =
        TweakStep(Tool.DEFAULT_APPS, "${role.label}: ${app?.name ?: "none"}", listOf(SettingChange(AppRole(role), app?.packageName)))
}

private const val NO_ROLES = "This phone doesn't say which apps are its defaults. Android 10 or newer is needed."

/** Stands in for the home screen while the phone starts. */
private const val FALLBACK_HOME = "com.android.settings"
private val COMPONENT = Regex("^([\\w.]+)/[\\w.$]+\\s*$", RegexOption.MULTILINE)

/** The roles this phone has, with the apps Android uses for links, texts, calls and so on. */
internal suspend fun readDefaultApps(conn: ConnectionManager, database: Map<String, BloatInfo>): List<RoleState> =
    AppRole.readAll(conn).map { (role, holder) ->
        val found = role.findCommands.flatMap { command -> COMPONENT.findAll(conn.read(command)).map { it.groupValues[1] } }
        val apps = (listOfNotNull(holder) + found.filter { it != FALLBACK_HOME }).distinct()
            .map { PhoneApp(it, appName(conn, it, database[it])) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        RoleState(role, apps.find { it.packageName == holder }, apps)
    }.ifEmpty { throw PageUnavailableException(NO_ROLES) }
