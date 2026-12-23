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

data class AppPermissionsState(
    /** The chosen app, or null while the user is choosing one. */
    val app: PhoneApp? = null,
    /** What can be switched for [app] and whether it's on, or null until it's been read. */
    val actions: Map<AppAction, Boolean>? = null,
    /** What it's doing, how the last change went, or why the app couldn't be read. */
    val status: String = ""
) {
    /** What the app's own guide says to give it, as far as this version asks for it. */
    val needed: Set<AppAction> get() = KNOWN_APPS[app?.packageName]?.needs.orEmpty().filter { it in actions.orEmpty() }.toSet()
}

/** Lets the user choose an app, then gives it special permissions or keeps it running. */
class AppPermissionsController(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    private val engine: TweakEngine,
    loadDatabase: () -> Map<String, BloatInfo>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    val picker = AppPicker(scope, connectionProvider, loadDatabase, KNOWN_APPS, dispatcher)

    private val _state = MutableStateFlow(AppPermissionsState())
    val state: StateFlow<AppPermissionsState> = _state.asStateFlow()
    private var readJob: Job? = null

    /** Drops everything, which may be another phone's. */
    fun onConnectionChanged() {
        close()
        picker.clear()
    }

    /** Reads the phone again, since something else may have changed it. */
    fun refresh() {
        picker.refresh()
        _state.value.app?.let(::open)
    }

    fun open(app: PhoneApp) {
        readJob?.cancel()
        val conn = connectionProvider()
        if (conn?.isShellReady != true) return close()
        _state.value = AppPermissionsState(app, status = "Reading what this app may do...")
        readJob = scope.launch(dispatcher) { show(conn, app, "") }
    }

    /** Goes back to choosing an app. */
    fun close() {
        readJob?.cancel()
        _state.value = AppPermissionsState()
    }

    /** Turns [actions] on or off for the chosen app, all of them or none. */
    fun change(actions: Collection<AppAction>, turnOn: Boolean) {
        val app = _state.value.app ?: return
        val step = appStep(Tool.APP_PERMISSIONS, app.packageName, app.name, actions, turnOn)
        runner.run("Changing ${app.name}...") { conn ->
            readJob?.cancel()
            // The app may be another phone's by now.
            if (_state.value.app != app) throw IOException("Nothing was changed: the app was closed or the phone was disconnected.")
            val outcome = try {
                if (engine.apply(conn, step)) "${step.label}." else TweakEngine.NOT_CHANGED
            } catch (e: TweakException) {
                show(conn, app, e.message.orEmpty()) // part of the change may be in place
                throw e
            }
            show(conn, app, outcome)
            outcome
        }
    }

    private suspend fun show(conn: ConnectionManager, app: PhoneApp, status: String) {
        val read = try {
            AppPermissionsState(app, readAppActions(conn, app.packageName), status)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppPermissionsState(app, status = e.message.orEmpty())
        }
        _state.update { if (it.app == app) read else it }
    }
}
