package com.eightbee.app

import com.eightbee.app.features.AppOpKind
import com.eightbee.app.features.CommandRunner
import com.eightbee.app.features.DataSaver
import com.eightbee.app.features.FixedRotation
import com.eightbee.app.features.IgnoredAppDirections
import com.eightbee.app.features.PhoneSetting
import com.eightbee.app.features.SavedTweak
import com.eightbee.app.features.TweakEngine
import com.eightbee.app.features.TweakStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import java.io.IOException

internal data class Reply(val output: String = "", val exitCode: Int = 0)

/** Output captured on an emulator (a file in test/resources), written as "$ command", its output, then "[exit N]". */
internal class Capture(name: String) {
    private val text = checkNotNull(javaClass.getResource("/$name.txt")).readText().replace("\r\n", "\n")

    fun reply(command: String): Reply {
        val start = text.indexOf("$ $command\n")
        check(start >= 0) { "\"$command\" isn't in the capture" }
        val (output, exitCode) = checkNotNull(Regex("\\n(.*?)\\n\\[exit (\\d+)]", RegexOption.DOT_MATCHES_ALL).find(text, start)).destructured
        return Reply(output, exitCode.toInt())
    }
}

internal val android16 = Capture("tweaks/sdk36")
internal val android8 = Capture("tweaks/sdk26")
internal val android16Apps = Capture("apps/sdk36")
internal val android8Apps = Capture("apps/sdk26")

/**
 * A phone for tests that change settings. It keeps real state for `settings`, `device_config`, `wm density` and what
 * apps may do, by the ids of [PhoneSetting].
 */
internal class FakePhone(vararg values: Pair<String, String>) {
    val values = mutableMapOf(*values)
    val commands = mutableListOf<String>()
    val writes get() = commands.filter { Regex(" (put|delete) |^wm (\\w+|fixed\\S+|set-\\S+) .").containsMatchIn(it) }
    var serial = "SERIAL-A"
    var sdk = 36
    var syncPause = "none"
    var connected = true
    var size = "1080x2400"
    var sizeOverride: String? = null
    val missingApps = mutableSetOf<String>()

    /** Installed apps with their numbers, for what asks for those. */
    val uids = mutableMapOf<String, Int>()
    var blockListIsOn = false
    val blockedApps = mutableSetOf<String>()

    /** Android forgets which apps are blocked. */
    fun restart() {
        blockListIsOn = false
        blockedApps.clear()
    }

    /** The special permissions that apps ask for, without "android.permission.". */
    val requested = mutableMapOf<String, List<String>>()

    /** How often the old list of apps with access is still read after a change. */
    var slowReads = 0
    private var oldList: String? = null

    /** Returns a reply to replace the real one, or null. */
    var intercept: (String) -> Reply? = { null }

    val connection = FakeConnectionManager(shellResponder = ::respond)

    private fun respond(raw: String): String {
        if (!connected) throw IOException("Not connected")
        val command = raw.removeSurrounding("echo 80bee-start; { ", "; } 2>&1; echo \"80bee-exit:$?\"")
        commands += command
        val reply = intercept(command) ?: answer(command)
        if (!connected) throw IOException("The device was disconnected.")
        if (command == raw) return reply.output.trim()
        val lineBreak = if (reply.output.isEmpty()) "" else "\n"
        return "80bee-start\n${reply.output}${lineBreak}80bee-exit:${reply.exitCode}"
    }

    /** Runs [action], waits for the jobs it starts, and returns the console text they end with. */
    fun runJobs(action: suspend (CoroutineScope, CommandRunner) -> Unit): String = runBlocking {
        lateinit var runner: CommandRunner
        coroutineScope {
            runner = eagerRunner(this, connection)
            action(this, runner)
        }
        runner.output.value
    }

    fun undoAll(engine: TweakEngine) = runBlocking {
        assertEquals(emptyList<Any>(), engine.undo(connection, engine.list(connection).map { it.setting }.toSet()).failed)
    }

    fun answer(command: String): Reply {
        if (" && sleep 1 && " in command) return command.split(" && sleep 1 && ").map(::answer).last()
        val queries = QUERY.findAll(command).map { it.destructured }.toList() // queryKeyValues
        if (queries.isNotEmpty()) return Reply(queries.joinToString("\n") { (marker, query) -> marker + answerQuery(query) })
        ACCESS_LIST.matchEntire(command)?.destructured?.let { (key) ->
            val outdated = oldList?.takeIf { slowReads > 0 }?.also { slowReads-- }
            return Reply(outdated ?: values["settings/secure/$key"] ?: "null")
        }
        ACCESS_CHANGE.find(command)?.destructured?.let { (key) -> return answerAccess(command, "settings/secure/$key") }
        LIST.matchEntire(command)?.destructured?.let { (tool, namespace, quoted) ->
            val (key, value) = unquote(quoted).split('=')
            return if (values["$tool/$namespace/$key"] == value) Reply("$key=$value") else Reply(exitCode = 1)
        }
        KEY_VALUE.matchEntire(command)?.destructured?.let { (tool, verb, namespace, key, value) ->
            val id = "$tool/$namespace/$key"
            when (verb) {
                "get" -> return Reply(values[id] ?: "null")
                "put" -> values[id] = unquote(value)
                "delete" -> values -= id
            }
            return Reply()
        }
        answerApps(command)?.let { return it }
        answerRotation(command)?.let { return it }
        answerNetwork(command)?.let { return it }
        return when (command) {
            "getprop ro.serialno" -> Reply(serial)
            "getprop ro.build.version.sdk" -> Reply(sdk.toString())
            "wm size" -> Reply("Physical size: $size" + sizeOverride?.let { "\nOverride size: $it" }.orEmpty())
            "wm density" -> Reply("Physical density: 420" + values[DENSITY]?.let { "\nOverride density: $it" }.orEmpty())
            "wm density reset", "wm density 420" -> Reply().also { values -= DENSITY }
            else -> when {
                command.startsWith("wm density ") -> Reply().also { values[DENSITY] = command.substringAfterLast(' ') }
                "_sync_disabled_for_tests" in command -> answerConfigSync(command.removePrefix("device_config "))
                else -> Reply()
            }
        }
    }

    private fun answerQuery(query: String): String {
        val command = query.removeSuffix(ON_ONE_LINE)
        val output = (intercept(command) ?: answer(command)).output
        return if (command == query) output else output.replace('\n', ' ')
    }

    /** Takes both spellings of a service off the list, and adds it back at the end if it's turned on. */
    private fun answerAccess(command: String, id: String): Reply {
        if (Regex("^pm path (\\S+) ").find(command)?.groupValues?.get(1) in missingApps) return Reply(exitCode = 1)
        val names = Regex(" -e '([^']+)'").findAll(command).map { it.groupValues[1] }.toSet()
        val added = Regex("; echo '([^']+)'; \\} \\| paste").find(command)?.groupValues?.get(1)
        val old = values[id] ?: "null"
        oldList = old
        values[id] = (old.split(':').filter { it != "null" && it.isNotEmpty() && it !in names } + listOfNotNull(added)).joinToString(":")
        return Reply()
    }

    /** What an app may do, in the words of the captures in test/resources/apps. */
    private fun answerApps(command: String): Reply? {
        APP_OP.matchEntire(command)?.destructured?.let { (verb, app, name, mode) ->
            val id = "app_op/$app/$name"
            val unset = AppOpKind.valueOf(name).unset
            if (app in missingApps) return Reply("Error: No UID for $app in user 0", 255)
            if (verb == "get") return Reply(values[id]?.let { "$name: $it" } ?: "No operations.\nDefault mode: $unset")
            if (mode == unset) values -= id else values[id] = mode
            return Reply()
        }
        EXEMPTION.matchEntire(command)?.destructured?.let { (sign, app) ->
            if (app in missingApps) return Reply("Unknown package: $app")
            if (sign == "+") values["battery_exempt/$app"] = "on" else values -= "battery_exempt/$app"
            return Reply("${if (sign == "+") "Added" else "Removed"}: $app")
        }
        PERMISSION_CHANGE.matchEntire(command)?.destructured?.let { (verb, app, permission) ->
            if (permission in requested[app].orEmpty()) {
                val id = "app_permission/$app/android.permission.$permission"
                if (verb == "grant") values[id] = "granted" else values -= id
            }
            return Reply() // Android 16 says nothing either way
        }
        ALLOWED_APPS.matchEntire(command)?.destructured?.let { (name) ->
            val apps = values.filter { (id, mode) -> id.startsWith("app_op/") && id.endsWith("/$name") && mode == "allow" }.keys
            return Reply((apps.map { it.split('/')[1] }.ifEmpty { listOf("No operations.") } + "done").joinToString("\n"))
        }
        if (command == "dumpsys deviceidle whitelist") {
            val apps = values.keys.filter { it.startsWith("battery_exempt/") }.map { "user,${it.substringAfter('/')},10123" }
            return Reply((listOf("system,com.android.shell,2000") + apps).joinToString("\n"))
        }
        Regex("pm path (\\S+)").matchEntire(command)?.groupValues?.get(1)?.let { app ->
            return if (app in missingApps) Reply(exitCode = 1) else Reply("package:/data/app/$app/base.apk")
        }
        Regex("dumpsys package (\\S+) \\| grep .*").matchEntire(command)?.groupValues?.get(1)?.let { app ->
            if (app in missingApps) return Reply(exitCode = 1)
            val names = requested[app].orEmpty().map { "android.permission.$it" }
            val granted = names.filter { "app_permission/$app/$it" in values }.map { "$it: granted=true" }
            return Reply((listOf("Package [$app] (1):", "requested permissions:") + names + "install permissions:" + granted).joinToString("\n"))
        }
        return null
    }

    /** As captured in test/resources/tweaks/internet-* and data-saver-*. */
    private fun answerNetwork(command: String): Reply? {
        if (command == "pm list packages --user 0 -U") return Reply(uids.map { (app, uid) -> "package:$app uid:$uid" }.joinToString("\n"))
        if (command == DataSaver.readCommand) {
            return Reply("Restrict background status: ${if (values[DataSaver.id] == DataSaver.ON) "enabled" else "disabled"}")
        }
        if (command.startsWith("cmd netpolicy set restrict-background ")) {
            values[DataSaver.id] = if (command.endsWith("true")) DataSaver.ON else DataSaver.OFF
            return Reply()
        }
        val (verb, value, app) = INTERNET.find(command)?.destructured ?: return null
        val action = "$verb $value".trim()
        if (sdk < 33) return Reply("No shell command implementation.\nNo shell command implementation.")
        val list = if (action == "get") "chain:${if (blockListIsOn) "enabled" else "disabled"}\n" else ""
        val uid = uids[app] ?: return Reply("${list}android.content.pm.PackageManager\$NameNotFoundException: $app", 255)
        when (action) {
            "get" -> return Reply("$list$app:${if (app in blockedApps) "deny" else "allow"}")
            "set false" -> {
                blockedApps += app
                blockListIsOn = true
            }
            else -> blockedApps -= app
        }
        return Reply("${if (action == "set false") "Disabled" else "Enabled"} networking for $app, appId $uid")
    }

    /** As captured in test/resources/tweaks/rotation-*. */
    private fun answerRotation(command: String): Reply? {
        val (name, value) = ROTATION.matchEntire(command)?.destructured ?: return null
        if (sdk < 31) return Reply("Unknown command: $name", 255)
        val setting = if (name.startsWith("fixed")) FixedRotation else IgnoredAppDirections
        if (value.isNotEmpty()) return Reply().also { values[setting.id] = value }
        return Reply(if (setting == FixedRotation) values[setting.id] ?: "default" else "ignoreOrientationRequest ${values[setting.id] ?: false} for displayId=0")
    }

    /** Android 12 has `is_`, newer ones have `get_`, older ones have none of these (from its source: no emulator here runs it). */
    private fun answerConfigSync(command: String): Reply {
        val verb = command.substringBefore('_')
        if (sdk < 31 || (verb == "get" && sdk < 33) || (verb == "is" && sdk >= 33)) return Reply("Invalid command: $command", 255)
        when (verb) {
            "get" -> return Reply(syncPause)
            "is" -> return Reply((syncPause != "none").toString())
        }
        syncPause = command.substringAfter(' ')
        values["settings/global/device_config_sync_disabled"] = if (syncPause == "persistent") "1" else "0"
        return Reply()
    }

    private fun unquote(text: String) = text.removeSurrounding("'").replace("'\\''", "'")

    companion object {
        const val DENSITY = "wm/density"
        private const val ON_ONE_LINE = " | tr '\\n' ' '"
        private val QUERY = Regex("echo \"(__K_\\S+?__=)\\$\\((.+?) 2>/dev/null\\)\"")
        private val APP_OP = Regex("appops (get|set) --user 0 (\\S+) (\\S+)(?: (\\S+))?")
        private val EXEMPTION = Regex("dumpsys deviceidle whitelist ([+-])(\\S+)")
        private val PERMISSION_CHANGE = Regex("pm (grant|revoke) --user 0 (\\S+) android\\.permission\\.(\\S+)")
        private val INTERNET = Regex("cmd connectivity (get|set)-package-networking-enabled (?:(true|false) )?(\\S+)")
        private val ALLOWED_APPS = Regex("appops query-op --user 0 (\\S+) allow && echo done")
        private val ROTATION = Regex("wm (fixed-to-user-rotation|[gs]et-ignore-orientation-request)(?: (\\S+))?")
        private val ACCESS_LIST = Regex("settings --user 0 get secure (enabled_\\w+)")
        private val ACCESS_CHANGE = Regex("settings --user 0 put secure (enabled_\\w+)")
        private val LIST = Regex("(settings|device_config) list (\\S+) \\| grep -Fx (.+)", RegexOption.DOT_MATCHES_ALL)
        private val KEY_VALUE =
            Regex("(settings|device_config) (get|put|delete) (\\S+) (\\S+)(?: (.+))?", RegexOption.DOT_MATCHES_ALL)
    }
}

/** Gives [keep] as the answer each time [engine] asks whether to keep a change, until the returned job is cancelled. */
internal fun CoroutineScope.answerKeepQuestions(engine: TweakEngine, keep: Boolean, onQuestion: () -> Unit = {}): Job =
    launch(Dispatchers.Unconfined) {
        engine.keepQuestion.filterNotNull().collect {
            onQuestion()
            it.answer(keep)
        }
    }

internal class FakeTweakStore : TweakStore {
    val saved = mutableMapOf<String, List<SavedTweak>>()
    var canSave = true // if false, saves fail but stay in memory, like SharedPreferences

    override fun load(phoneKey: String) = saved[phoneKey].orEmpty()

    override fun save(phoneKey: String, tweaks: List<SavedTweak>): Boolean {
        if (tweaks.isEmpty()) saved -= phoneKey else saved[phoneKey] = tweaks
        return canSave
    }
}
