package com.eightbee.app.features

import com.eightbee.app.PackageDatabase
import com.eightbee.app.connection.ConnectionManager

/*
 * What Android lets a single app do, as settings that TweakEngine can change and put back. All of it is for the
 * phone's main user. The commands and rules match the site's (80bee-web/src/js/tweak-engine.js).
 */

/** Finds the setting of one app that an id names, or null if it isn't one or isn't safe to put in a shell command. */
internal fun appSettingFromId(id: String): PhoneSetting? {
    val parts = id.split('/')
    val app = parts.getOrNull(1)?.takeIf(PackageDatabase::isValidPackageName) ?: return null
    return when {
        parts[0] == AppInternet.PREFIX && parts.size == 2 -> AppInternet(app)
        parts[0] == BatteryExemption.PREFIX && parts.size == 2 -> BatteryExemption(app)
        parts[0] == AppPermission.PREFIX && parts.size == 3 && AppPermission.isSafe(parts[2]) -> AppPermission(app, parts[2])
        parts[0] == AppOp.PREFIX && parts.size == 3 -> AppOpKind.entries.find { it.name == parts[2] }?.let { AppOp(app, it) }
        else -> null
    }
}

/** Android's own [permission]s that only adb can give, [GRANTED] or [DENIED]. */
data class AppPermission(override val app: String, val permission: String) : PhoneSetting("$PREFIX/$app/$permission") {
    init {
        require(PackageDatabase.isValidPackageName(app) && isSafe(permission)) { "Unsafe permission: $id" }
    }

    override val readCommand = AppPermissions.command(app)

    override fun accepts(value: String?): Boolean = value == GRANTED || value == DENIED

    override suspend fun read(conn: ConnectionManager): String =
        if (permission in AppPermissions.read(conn, app).granted) GRANTED else DENIED

    // Android 16 says nothing if the app doesn't ask for the permission: reading it back finds out.
    override fun writeCommand(value: String?): String = "pm ${if (value == GRANTED) "grant" else "revoke"} --user 0 $app $permission"

    companion object {
        const val PREFIX = "app_permission"
        const val GRANTED = "granted"
        const val DENIED = "denied"
        private val PERMISSION = Regex("android\\.permission\\.\\w+")

        fun isSafe(permission: String): Boolean = PERMISSION.matches(permission)
    }
}

/**
 * Things an app may do that Android keeps apart from its permissions. [unset] is what each counts as while the phone
 * lists nothing for the app. Writing "default" instead isn't the same for [RUN_ANY_IN_BACKGROUND]: Android then stores
 * "default" and limits the app.
 */
enum class AppOpKind(val unset: String) {
    SYSTEM_ALERT_WINDOW(AppOp.DEFAULT),
    GET_USAGE_STATS(AppOp.DEFAULT),

    /** Android 9 and newer. */
    RUN_ANY_IN_BACKGROUND(AppOp.ALLOW),

    /** Android 11 and newer. */
    AUTO_REVOKE_PERMISSIONS_IF_UNUSED(AppOp.DEFAULT),
    MOCK_LOCATION(AppOp.DENY)
}

data class AppOp(override val app: String, val kind: AppOpKind) : PhoneSetting("$PREFIX/$app/${kind.name}") {
    init {
        require(PackageDatabase.isValidPackageName(app)) { "Unsafe app: $app" }
    }

    override val readCommand = "appops get --user 0 $app ${kind.name}"

    override fun accepts(value: String?): Boolean = value in MODES

    override suspend fun read(conn: ConnectionManager): String {
        val result = conn.runForTweak(readCommand)
        if (result.hasFailed) throw result.explain()
        // A mode for everything the app's owner runs comes first, and wins.
        val mode = Regex("^(?:Uid mode: )?${kind.name}: (\\w+)", RegexOption.MULTILINE).find(result.output)
        return mode?.groupValues?.get(1) ?: kind.unset
    }

    override fun writeCommand(value: String?): String = "appops set --user 0 $app ${kind.name} $value"

    companion object {
        const val PREFIX = "app_op"
        const val ALLOW = "allow"
        const val IGNORE = "ignore"
        const val DENY = "deny"
        const val DEFAULT = "default"
        private val MODES = setOf(ALLOW, IGNORE, DENY, DEFAULT, "foreground")
    }
}

/** Whether an app is on the list of apps that battery saving leaves alone, [ON] or [OFF]. */
data class BatteryExemption(override val app: String) : PhoneSetting("$PREFIX/$app") {
    init {
        require(PackageDatabase.isValidPackageName(app)) { "Unsafe app: $app" }
    }

    override val readCommand = "dumpsys deviceidle whitelist"

    override fun accepts(value: String?): Boolean = value == ON || value == OFF

    override suspend fun read(conn: ConnectionManager): String {
        val result = conn.runForTweak(readCommand)
        val apps = LISTED.findAll(result.output).map { it.groupValues[1] }.toSet()
        if (apps.isEmpty()) throw result.explain() // Android itself always has some
        return if (app in apps) ON else OFF
    }

    override fun writeCommand(value: String?): String = "dumpsys deviceidle whitelist ${if (value == ON) "+" else "-"}$app"

    companion object {
        const val PREFIX = "battery_exempt"
        const val ON = "on"
        const val OFF = "off"
        private val LISTED = Regex("^(?:system|user),([\\w.]+),\\d+$", RegexOption.MULTILINE)
    }
}

/** Android's own permissions: the ones an app asks for, and the ones it has for the phone's main user. */
internal class AppPermissions(val requested: Set<String>, val granted: Set<String>) {
    companion object {
        private const val MAIN_USER = "0"
        private const val HIDDEN = "Hidden"
        private val HEADING = Regex("^ *(Package|SharedUser|$HIDDEN)\\b")
        private val USER = Regex("^ *User (\\d+):")
        private val PERMISSION = Regex("^ *(android\\.permission\\.\\w+)(?::.*\\bgranted=(true|false))?")

        /** Only the lines that [parse] needs, since the full output can be thousands of lines. */
        fun command(app: String): String = "dumpsys package $app | grep -E " +
            "'^ *(Hidden system packages:|(Package|SharedUser) \\[|User [0-9]+:|[a-z]+ permissions:|android\\.permission\\.)'"

        suspend fun read(conn: ConnectionManager, app: String): AppPermissions =
            parse(conn.runForTweak(command(app)).output)
                ?: throw TweakException(TweakError.UNSUPPORTED, "This app isn't on the phone any more, or its permissions couldn't be read.")

        /** Returns null if the app isn't there. */
        fun parse(output: String): AppPermissions? {
            val requested = mutableSetOf<String>()
            val granted = mutableSetOf<String>()
            var part = "" // HIDDEN is the older version of an updated app
            var isInstalled = false
            var section = ""
            var user = MAIN_USER
            for (line in output.lineSequence()) {
                val heading = HEADING.find(line)?.groupValues?.get(1)
                if (heading != null) {
                    if (part != HIDDEN || heading == "SharedUser") part = heading
                    if (part == "Package") isInstalled = true
                    user = MAIN_USER
                    continue
                }
                if (part == HIDDEN) continue
                val permission = PERMISSION.find(line)?.groupValues
                when {
                    permission == null -> USER.find(line)?.let { user = it.groupValues[1] } ?: run { section = line.trim() }
                    permission[2] == "true" && user == MAIN_USER -> granted += permission[1]
                    section == "requested permissions:" -> requested += permission[1]
                }
            }
            return if (isInstalled) AppPermissions(requested, granted) else null
        }
    }
}
