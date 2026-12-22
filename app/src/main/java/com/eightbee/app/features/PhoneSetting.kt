package com.eightbee.app.features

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

    /** The form in which [read] will report [value]. */
    open suspend fun normalize(value: String?, conn: ConnectionManager): String? = value

    abstract fun writeCommand(value: String?): String

    companion object {
        fun global(key: String): PhoneSetting = KeyValueSetting("settings", "global", key)

        fun system(key: String): PhoneSetting = KeyValueSetting("settings", "system", key)

        fun secure(key: String): PhoneSetting = KeyValueSetting("settings", "secure", key)

        fun deviceConfig(namespace: String, key: String): PhoneSetting = KeyValueSetting("device_config", namespace, key)

        fun fromId(id: String): PhoneSetting? {
            if (id == ScreenDensity.id) return ScreenDensity
            if (id == ConfigSyncPause.id) return ConfigSyncPause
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

    override fun writeCommand(value: String?): String =
        if (value == null) "$tool delete $namespace $key" else "$tool put $namespace $key ${shellQuote(value)}"

    companion object {
        private val TOOLS = setOf("settings", "device_config")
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
    "not found|(unknown|invalid) command|no shell command|can't find service" to TweakError.UNSUPPORTED,
    "allowlist|WRITE_DEVICE_CONFIG" to TweakError.LOCKED,
    "SecurityException|permission denia" to TweakError.BLOCKED,
    "IllegalArgumentException|NumberFormatException|invalid value" to TweakError.INVALID
).map { (pattern, error) -> Regex(pattern, RegexOption.IGNORE_CASE) to error }

/** Turns a failed command's output into an error with a plain message. */
internal fun ShellResult.explain(): TweakException =
    TweakException(EXPLANATIONS.firstOrNull { (pattern, _) -> pattern.containsMatchIn(output) }?.second ?: TweakError.REFUSED)
