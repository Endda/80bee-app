package com.eightbee.app.features

import com.eightbee.app.BloatInfo
import com.eightbee.app.PackageDatabase
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/*
 * Internet Block: cuts single apps off from the internet, without a VPN. The rules match the site's
 * (80bee-web/src/js/features/internet-block.js).
 *
 * Android forgets the block when it restarts. The undo list still has it then, so that list is also the list of apps
 * to block again.
 */

/** Whether one app is cut off from the internet, [BLOCKED] or [ALLOWED]. Android 13 and newer, until a restart. */
data class AppInternet(override val app: String) : PhoneSetting("$PREFIX/$app") {
    init {
        require(PackageDatabase.isValidPackageName(app)) { "Unsafe app: $app" }
    }

    override val readCommand = "cmd connectivity get-chain3-enabled && cmd connectivity get-package-networking-enabled $app"

    override fun accepts(value: String?): Boolean = value == BLOCKED || value == ALLOWED

    override suspend fun read(conn: ConnectionManager): String {
        val result = conn.runForTweak(readCommand)
        val (list, rule) = ANSWER.matchEntire(result.output.trim())?.destructured ?: throw result.explain()
        return if (list == "enabled" && rule == "deny") BLOCKED else ALLOWED
    }

    // The list stays on after the last app: empty, it blocks nothing.
    override fun writeCommand(value: String?): String =
        if (value == BLOCKED) "cmd connectivity set-package-networking-enabled false $app && cmd connectivity set-chain3-enabled true"
        else "cmd connectivity set-package-networking-enabled true $app"

    companion object {
        const val PREFIX = "app_internet"
        const val BLOCKED = "blocked"
        const val ALLOWED = "allowed"
        private val ANSWER = Regex("chain:(enabled|disabled)\\n\\S+:(allow|deny)")
    }
}

/** An app that 80bee blocked. [isOn] is false once the phone has forgotten the block. */
data class BlockedApp(val packageName: String, val name: String, val isOn: Boolean)

/** Asked before [app] is blocked. Android blocks numbers, not apps, so the apps [sharing] its number go too. */
data class BlockQuestion(val app: PhoneApp, val sharing: List<String>)

/** Below this are parts of Android itself, which share their number with others. */
private const val FIRST_APP_UID = 10000
private val APP_UID = Regex("^package:(\\S+) uid:(\\d+)", RegexOption.MULTILINE)

class InternetBlockController(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    private val engine: TweakEngine,
    private val loadDatabase: () -> Map<String, BloatInfo>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    val picker = AppPicker(scope, connectionProvider, loadDatabase, dispatcher = dispatcher)

    private val page =
        SettingPageController(scope, connectionProvider, runner, engine, "the blocked apps", dispatcher, ::readBlocks)
    val state: StateFlow<SettingPageState<List<BlockedApp>>> = page.state

    private val _question = MutableStateFlow<BlockQuestion?>(null)
    val question: StateFlow<BlockQuestion?> = _question.asStateFlow()
    private var pickJob: Job? = null

    /** Drops everything, which may be another phone's, and looks for blocks that a restart has ended. */
    fun onConnectionChanged() {
        dismissQuestion()
        picker.clear()
        page.onConnectionChanged()
        page.refresh()
    }

    /** Reads the blocked apps again. */
    fun refresh() = page.refresh()

    /** Finds out what blocking [app] would do, then asks. */
    fun pick(app: PhoneApp) {
        val conn = connectionProvider()?.takeIf { it.isShellReady } ?: return
        dismissQuestion()
        pickJob = scope.launch(dispatcher) {
            val uids = try {
                if (AppInternet(app.packageName).read(conn) == AppInternet.BLOCKED) return@launch runner.report("${app.name} is already blocked.")
                APP_UID.findAll(conn.read("pm list packages --user 0 -U")).associate { it.groupValues[1] to it.groupValues[2].toInt() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch runner.report(e.message.orEmpty())
            }
            ensureActive()
            val uid = uids[app.packageName]
            when {
                uid == null -> runner.report("${app.name} isn't on the phone any more.")
                uid < FIRST_APP_UID -> runner.report(
                    "${app.name} is part of Android itself. Blocking it would cut off much more than one app, so 80bee doesn't."
                )
                else -> _question.value = BlockQuestion(app, uids.filterValues { it == uid }.keys.minus(app.packageName).sorted())
            }
        }
    }

    fun dismissQuestion() {
        pickJob?.cancel()
        _question.value = null
    }

    /** Yes to the [question]. */
    fun block() {
        val app = _question.value?.app ?: return
        dismissQuestion()
        page.change(blockStep(app.packageName, app.name))
    }

    /** Also for a block that has ended: undoing it then only takes it off the list. */
    fun unblock(apps: List<BlockedApp>) = page.perform { conn ->
        val failed = engine.undo(conn, apps.map { AppInternet(it.packageName) }.toSet()).failed
        if (failed.isEmpty()) {
            "${names(apps)} can use the internet."
        } else {
            "Couldn't unblock ${failed.joinToString { (tweak) -> tweak.setting.app.orEmpty() }}. ${failed.first().second.message}"
        }
    }

    /** One step per app, so that each can be undone by itself. */
    fun blockAgain() = page.perform { conn ->
        // Read again: the undo list may have changed since.
        val done = mutableListOf<BlockedApp>()
        val failed = mutableListOf<String>()
        for (app in readBlocks(conn).filter { !it.isOn }) {
            try {
                if (engine.apply(conn, blockStep(app.packageName, app.name))) done += app
            } catch (e: TweakException) {
                if (e.error == TweakError.DISCONNECTED) throw e
                failed += "Couldn't block ${app.name}. ${e.message}"
            }
        }
        val blocked = if (done.isEmpty()) emptyList() else listOf("Blocked again: ${names(done)}.")
        (blocked + failed).ifEmpty { listOf(TweakEngine.NOT_CHANGED) }.joinToString(" ")
    }

    private fun blockStep(app: String, name: String) =
        TweakStep(Tool.INTERNET_BLOCK, "$name: internet blocked", listOf(SettingChange(AppInternet(app), AppInternet.BLOCKED)))

    private fun names(apps: List<BlockedApp>) = apps.joinToString { it.name }

    private suspend fun readBlocks(conn: ConnectionManager): List<BlockedApp> {
        val blocked = engine.list(conn).filter { it.value == AppInternet.BLOCKED }.map { it.setting }.filterIsInstance<AppInternet>()
        if (blocked.isEmpty()) return emptyList()
        val database = loadDatabase()
        return blocked.mapNotNull { setting ->
            try {
                BlockedApp(setting.app, appName(conn, setting.app, database[setting.app]), setting.read(conn) == AppInternet.BLOCKED)
            } catch (e: TweakException) {
                if (e.error == TweakError.DISCONNECTED) throw e
                null // the app has been removed
            }
        }
    }
}
