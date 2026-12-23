package com.eightbee.app.features

import com.eightbee.app.BloatInfo
import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** A role's [current] app, if it has one, and the [apps] that could have it, by name. */
data class RoleState(val role: DefaultRole, val current: PhoneApp?, val apps: List<PhoneApp>) {
    /** What the user can choose; null is "none". */
    val choices: List<PhoneApp?> get() = if (role.canBeNone || current == null) listOf(null) + apps else apps
}

data class DefaultAppsState(
    /** The roles this phone has, or null until they've been read. */
    val roles: List<RoleState>? = null,
    /** What it's doing, how the last change went, or why there's nothing to choose. */
    val status: String = ""
)

/** Shows which app Android uses for links, texts, calls and so on, and changes it. */
class DefaultAppsController(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    private val engine: TweakEngine,
    private val loadDatabase: () -> Map<String, BloatInfo>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _state = MutableStateFlow(DefaultAppsState())
    val state: StateFlow<DefaultAppsState> = _state.asStateFlow()
    private var refreshJob: Job? = null

    /** Drops everything, which may be another phone's. */
    fun onConnectionChanged() {
        refreshJob?.cancel()
        _state.value = DefaultAppsState()
    }

    /** Reads the phone again. What was read before stays until then. */
    fun refresh() {
        refreshJob?.cancel()
        val conn = connectionProvider()
        if (conn?.isShellReady != true) return onConnectionChanged()
        if (_state.value.roles == null) _state.value = DefaultAppsState(status = "Reading the default apps...")
        refreshJob = scope.launch(dispatcher) { _state.value = read(conn) }
    }

    /** Gives [role] to [app], or to none if it's null. */
    fun choose(role: DefaultRole, app: PhoneApp?) {
        val shown = _state.value.roles ?: return
        val step = TweakStep(
            Tool.DEFAULT_APPS, "${role.label}: ${app?.name ?: "none"}", listOf(SettingChange(AppRole(role), app?.packageName))
        )
        runner.run("Changing the default app...") { conn ->
            refreshJob?.cancel()
            // The choice may have been for another phone.
            if (_state.value.roles != shown) throw IOException("Nothing was changed: the phone was disconnected.")
            val outcome = try {
                if (engine.apply(conn, step)) "${step.label}." else TweakEngine.NOT_CHANGED
            } catch (e: TweakException) {
                show(shown, read(conn, e.message.orEmpty()))
                throw e
            }
            show(shown, read(conn, outcome))
            outcome
        }
    }

    /** Replaces [old] with [new], unless the phone was disconnected since. */
    private fun show(old: List<RoleState>, new: DefaultAppsState) = _state.update { if (it.roles == old) new else it }

    private suspend fun read(conn: ConnectionManager, status: String = ""): DefaultAppsState =
        try {
            val roles = readRoles(conn)
            if (roles.isEmpty()) DefaultAppsState(emptyList(), NO_ROLES) else DefaultAppsState(roles, status)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DefaultAppsState(status = "The default apps couldn't be read. ${e.message.orEmpty()}".trim())
        }

    private suspend fun readRoles(conn: ConnectionManager): List<RoleState> {
        val database = loadDatabase()
        return AppRole.readAll(conn).map { (role, holder) ->
            val found = role.findCommands.flatMap { command -> COMPONENT.findAll(conn.read(command)).map { it.groupValues[1] } }
            val apps = (listOfNotNull(holder) + found.filter { it != FALLBACK_HOME }).distinct()
                .map { PhoneApp(it, appName(it, database[it])) }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            RoleState(role, apps.find { it.packageName == holder }, apps)
        }
    }

    private companion object {
        const val NO_ROLES = "This phone doesn't say which apps are its defaults. Android 10 or newer is needed."

        /** Stands in for the home screen while the phone starts. */
        const val FALLBACK_HOME = "com.android.settings"
        val COMPONENT = Regex("^([\\w.]+)/[\\w.$]+\\s*$", RegexOption.MULTILINE)
    }
}
