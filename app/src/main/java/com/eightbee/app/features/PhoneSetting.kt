package com.eightbee.app.features

import com.eightbee.app.PackageDatabase
import com.eightbee.app.connection.ConnectionManager
import java.io.IOException

/** Why a setting couldn't be changed or put back. [text] can be shown to the user as it is. */
enum class TweakError(val text: String) {
    DISCONNECTED("The phone disconnected before this was finished."),
    UNSUPPORTED("This phone doesn't have this setting."),
    LOCKED("This Android version doesn't let 80bee change this setting."),
    BLOCKED(
        "The phone blocked this change. On Xiaomi, Redmi and POCO phones, turn on \"USB debugging (Security settings)\" in " +
            "Developer options. On OPPO, OnePlus and realme phones, turn on \"Disable permission monitoring\". " +
            "Then restart the phone and try again."
    ),
    INVALID("The phone doesn't accept that value."),
    REFUSED("The phone didn't make this change."),
    NOT_REQUESTED("This app doesn't ask for that permission."),
    NOT_ACCEPTED("The phone doesn't accept this app as the default."),
    NO_OLD_VALUE("80bee couldn't read the old value of this setting, so it can't put it back.")
}

class TweakException(val error: TweakError, message: String = error.text) : Exception(message)

/**
 * A setting that [TweakEngine] can change and put back. A value of null means "not set".
 * [id] names it in saved data; [fromId] turns that back into the setting.
 */
sealed class PhoneSetting(val id: String) {
    open fun accepts(value: String?): Boolean = true

    /** Prints the value in some form, for reading many settings at once. Only [read] gives the exact value. */
    abstract val readCommand: String

    abstract suspend fun read(conn: ConnectionManager): String?

    /** For showing the value. Some phones have settings that are there but empty, which Android lists as "null". */
    suspend fun readIfSet(conn: ConnectionManager): String? = read(conn).takeIf { it != "null" }

    /** The form in which [read] will report [value]. */
    open suspend fun normalize(value: String?, conn: ConnectionManager): String? = value

    abstract fun writeCommand(value: String?): String

    /** The app this setting belongs to. When the app is removed, the setting goes with it. */
    open val app: String? = null

    /** The app that has to be on the phone for this setting to go back to [old]. */
    open fun appNeededFor(old: String?): String? = app

    /** Whether the phone can take a moment to show a new value. */
    open val isSlow: Boolean = false

    companion object {
        fun global(key: String): PhoneSetting = KeyValueSetting("settings", "global", key)

        fun system(key: String): PhoneSetting = KeyValueSetting("settings", "system", key)

        fun secure(key: String): PhoneSetting = KeyValueSetting("settings", "secure", key)

        fun deviceConfig(namespace: String, key: String): PhoneSetting = KeyValueSetting("device_config", namespace, key)

        fun fromId(id: String): PhoneSetting? {
            listOf(ScreenDensity, ConfigSyncPause, DataSaver, FixedRotation, IgnoredAppDirections).find { it.id == id }?.let { return it }
            (AppAccess.fromId(id) ?: AppRole.fromId(id) ?: appSettingFromId(id))?.let { return it }
            val parts = id.split('/')
            return if (parts.size == 3 && KeyValueSetting.isSafe(parts[0], parts[1], parts[2])) {
                KeyValueSetting(parts[0], parts[1], parts[2])
            } else {
                null
            }
        }
    }
}

/** `settings` and `device_config` take the same get, put, delete and list commands. */
private data class KeyValueSetting(val tool: String, val namespace: String, val key: String) :
    PhoneSetting("$tool/$namespace/$key") {

    init {
        require(isSafe(tool, namespace, key)) { "Unsafe setting: $id" }
    }

    override val readCommand = "$tool get $namespace $key"

    override suspend fun read(conn: ConnectionManager): String? {
        val result = conn.runForTweak(readCommand)
        if (result.hasFailed) throw result.explain()
        if (result.output != "null") return result.output
        // "null" is printed for a key that was never set, and also for one that holds the word "null".
        val line = "$key=null"
        val listed = conn.runForTweak("$tool list $namespace | grep -Fx ${shellQuote(line)}")
        return if (listed.output == line) "null" else null
    }

    override fun writeCommand(value: String?): String {
        if (value != null) return "$tool put $namespace $key ${shellQuote(value)}"
        val empty = EMPTIED_FIRST[key]?.let { "${writeCommand(it)} && sleep 1 && " }.orEmpty()
        return "$empty$tool delete $namespace $key"
    }

    companion object {
        private val TOOLS = setOf("settings", "device_config")

        /** One UI 9 keeps the old colors on screen when this setting is only deleted, so it's emptied first. */
        private val EMPTIED_FIRST = mapOf("theme_customization_overlay_packages" to "{}")
        private val SAFE_NAME = Regex("[A-Za-z0-9._-]{1,128}")

        fun isSafe(tool: String, namespace: String, key: String): Boolean =
            tool in TOOLS && SAFE_NAME.matches(namespace) && SAFE_NAME.matches(key)
    }
}

/** A screen's [own] density or size, and the [override] in use instead, as `wm density` and `wm size` print them. */
internal data class ScreenValue(val own: String, val override: String?) {
    val current get() = override ?: own

    companion object {
        private val OWN = Regex("Physical \\w+: (\\S+)")
        private val OVERRIDE = Regex("Override \\w+: (\\S+)")

        fun parse(output: String): ScreenValue? =
            OWN.find(output)?.let { ScreenValue(it.groupValues[1], OVERRIDE.find(output)?.groupValues?.get(1)) }
    }
}

data object ScreenDensity : PhoneSetting("wm/density") {
    private val VALUE = Regex("\\d{2,4}")

    override val readCommand = "wm density"

    override fun accepts(value: String?): Boolean = value == null || VALUE.matches(value)

    override suspend fun read(conn: ConnectionManager): String? {
        val result = conn.runForTweak(readCommand)
        return (ScreenValue.parse(result.output) ?: throw result.explain()).override
    }

    /** The screen's own density counts as "not set": `wm` doesn't list it as an override. */
    override suspend fun normalize(value: String?, conn: ConnectionManager): String? =
        value.takeIf { it != ScreenValue.parse(conn.runForTweak(readCommand).output)?.own }

    override fun writeCommand(value: String?): String = "wm density ${value ?: "reset"}"
}

/** Whether Google's servers are kept from overwriting device_config values: one of [MODES]. */
data object ConfigSyncPause : PhoneSetting("config_sync/config_sync_pause") {
    private val MODES = setOf("none", "persistent", "until_reboot")

    override val readCommand = "device_config get_sync_disabled_for_tests"

    override fun accepts(value: String?): Boolean = value in MODES

    override suspend fun read(conn: ConnectionManager): String? {
        val mode = conn.runForTweak(readCommand).output
        if (mode in MODES) return mode
        // Android 12 only says whether it's paused. It keeps a lasting pause in a setting.
        val paused = conn.runForTweak("device_config is_sync_disabled_for_tests")
        return when (paused.output) {
            "false" -> "none"
            "true" -> {
                val lasting = conn.runForTweak("settings get global device_config_sync_disabled").output == "1"
                if (lasting) "persistent" else "until_reboot"
            }
            else -> throw paused.explain()
        }
    }

    override fun writeCommand(value: String?): String = "device_config set_sync_disabled_for_tests $value"
}

/** Whether most apps are kept from using mobile data in the background, [ON] or [OFF]. */
data object DataSaver : PhoneSetting("data_saver/data_saver") {
    const val ON = "on"
    const val OFF = "off"
    private val STATE = Regex("Restrict background status: (enabled|disabled)")

    override val readCommand = "cmd netpolicy get restrict-background"

    override fun accepts(value: String?): Boolean = value == ON || value == OFF

    override suspend fun read(conn: ConnectionManager): String {
        val result = conn.runForTweak(readCommand)
        val (state) = STATE.matchEntire(result.output.trim())?.destructured ?: throw result.explain()
        return if (state == "enabled") ON else OFF
    }

    override fun writeCommand(value: String?): String = "cmd netpolicy set restrict-background ${value == ON}"
}

/** What an app was allowed to do, and the setting that lists the services with this access. */
enum class AccessKind(val id: String, val setting: String) {
    SCREEN("accessibility", "enabled_accessibility_services"),
    NOTIFICATIONS("notifications", "enabled_notification_listeners")
}

/** Whether one app service ("com.example/com.example.Service") has this access, [ON] or [OFF]. Only for the phone's main user. */
data class AppAccess(val kind: AccessKind, val service: String) : PhoneSetting("$PREFIX/${kind.id}/$service") {
    override val app = service.substringBefore('/')

    /** Both ways Android writes the name: "a.b/a.b.Service" and "a.b/.Service". */
    private val names = listOf(service) +
        listOfNotNull(service.substringAfter('/').takeIf { it.startsWith("$app.") }?.let { "$app/${it.removePrefix(app)}" })

    init {
        require(isSafe(service)) { "Unsafe service: $service" }
    }

    override val isSlow = true

    override val readCommand = "settings --user 0 get secure ${kind.setting}"

    override fun accepts(value: String?): Boolean = value == ON || value == OFF

    override suspend fun read(conn: ConnectionManager): String? {
        val result = conn.runForTweak(readCommand)
        if (result.hasFailed) throw result.explain()
        return if (result.output.trim().split(':').any(names::contains)) ON else OFF
    }

    override fun writeCommand(value: String?): String {
        val turnOn = value == ON
        val quoted = shellQuote(service)
        val others = "$readCommand | tr ':' '\\n' | grep -vxF -e null " + names.joinToString(" ") { "-e ${shellQuote(it)}" }
        val list = if (turnOn) "$others; echo $quoted" else others
        val edit = "settings --user 0 put secure ${kind.setting} \"\$({ $list; } | paste -sd: -)\""
        // An app that's gone must not get its access back if it's ever installed again.
        val guard = if (turnOn) "pm path $app >/dev/null && " else ""
        if (kind == AccessKind.SCREEN) return guard + edit
        // Android 8.0 has no command for this and follows the setting. Newer versions only follow the command.
        val verb = if (turnOn) "allow" else "disallow"
        return "$guard{ out=\$(cmd notification ${verb}_listener $quoted 0 2>&1); " +
            "case \"\$out\" in *\"No shell command\"*) $edit;; *) echo \"\$out\";; esac; }"
    }

    companion object {
        const val ON = "on"
        const val OFF = "off"
        private const val PREFIX = "app_access"
        private val SERVICE = Regex("[\\w.]+/[\\w.$]+")

        /** The full form of a service name that may be written as "a.b/.Service". */
        fun fullName(service: String): String = service.replace("/.", "/${service.substringBefore('/')}.")

        fun isSafe(service: String): Boolean =
            SERVICE.matches(service) && PackageDatabase.isValidPackageName(service.substringBefore('/'))

        fun fromId(id: String): AppAccess? {
            val parts = id.split('/', limit = 3)
            val kind = AccessKind.entries.find { it.id == parts.getOrNull(1) }
            return if (parts[0] == PREFIX && kind != null && parts.size == 3 && isSafe(parts[2])) AppAccess(kind, parts[2]) else null
        }
    }
}

/** [runShellExact], with a lost connection reported as a [TweakException]. */
internal suspend fun ConnectionManager.runForTweak(command: String): ShellResult =
    try {
        runShellExact(command)
    } catch (_: IOException) {
        throw TweakException(TweakError.DISCONNECTED)
    }

// Exit codes alone aren't enough: on Android 8 `wm density abc` prints an error and exits with 0.
private val LOOKS_FAILED =
    Regex("^\\s*(Exception occurred|Error:|Security exception|java\\.lang\\.|Invalid namespace|usage:)", RegexOption.IGNORE_CASE)

internal val ShellResult.hasFailed: Boolean get() = exitCode != 0 || LOOKS_FAILED.containsMatchIn(output)

private val EXPLANATIONS = listOf(
    "not found|(unknown|invalid) command|no shell command|can't find service|unknown operation string" to TweakError.UNSUPPORTED,
    "allowlist|WRITE_DEVICE_CONFIG" to TweakError.LOCKED,
    "has not requested permission" to TweakError.NOT_REQUESTED,
    "ExecutionException: java\\.lang\\.RuntimeException: Failed" to TweakError.NOT_ACCEPTED,
    "SecurityException|permission denia" to TweakError.BLOCKED,
    "IllegalArgumentException|NumberFormatException|invalid value" to TweakError.INVALID
).map { (pattern, error) -> Regex(pattern, RegexOption.IGNORE_CASE) to error }

/** Turns a failed command's output into an error with a plain message. */
internal fun ShellResult.explain(): TweakException =
    TweakException(EXPLANATIONS.firstOrNull { (pattern, _) -> pattern.containsMatchIn(output) }?.second ?: TweakError.REFUSED)
