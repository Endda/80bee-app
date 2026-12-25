package com.eightbee.app.features

import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Settings changed together, so they're undone together: half a Private DNS change would leave the phone without DNS. */
data class UndoStep(val time: Long, val label: String, val tool: Tool?, val tweaks: List<SavedTweak>) {
    /** The settings whose old value is known. */
    val undoable: Set<PhoneSetting> get() = tweaks.filter { it.old != null }.map { it.setting }.toSet()
}

data class UndoState(
    /** Newest first, or null until they've been read. */
    val steps: List<UndoStep>? = null,
    /** Why [steps] couldn't be read. */
    val problem: String? = null,
    /** How the last undo went. */
    val result: String? = null
)

/** Lists the settings 80bee changed on the connected phone, from [TweakEngine]'s saved old values, and puts them back. */
class UndoController(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    private val engine: TweakEngine,
    /** Called after an undo, so tools can read the phone's settings again. */
    private val onUndone: () -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _state = MutableStateFlow(UndoState())
    val state: StateFlow<UndoState> = _state.asStateFlow()
    private var refreshJob: Job? = null

    /** Whether to look for unconfirmed changes at the next [refresh] that can read the list. */
    @Volatile
    private var checkUnconfirmed = false

    /**
     * Drops the list, which may be another phone's, and reads the new one. If 80bee last closed before the user chose
     * to keep a change, it's put back now.
     */
    fun onConnectionChanged() {
        _state.value = UndoState()
        checkUnconfirmed = true
        refresh()
    }

    fun refresh() {
        refreshJob?.cancel()
        val conn = connectionProvider()
        if (conn?.isShellReady != true) {
            _state.value = UndoState(problem = "Connect your phone to see what 80bee changed on it.")
            return
        }
        refreshJob = scope.launch(dispatcher) {
            val read = try {
                UndoState(steps = readSteps(conn))
            } catch (e: TweakException) {
                UndoState(problem = e.message)
            }
            // The last result is out of date once something else has changed the list.
            _state.update { if (it.steps == read.steps) read.copy(result = it.result) else read }
            ensureActive() // the connection may have changed again
            if (checkUnconfirmed && read.steps != null) {
                checkUnconfirmed = false
                if (read.steps.any { step -> step.tweaks.any { it.unconfirmed != null } }) putBackUnconfirmed()
            }
        }
    }

    private fun putBackUnconfirmed() {
        runner.run("Putting back a change you didn't confirm...") { conn ->
            try {
                val labels = engine.putBackUnconfirmed(conn)
                if (labels.isEmpty()) {
                    "Left as it is, because the setting has changed since."
                } else {
                    "Put back, because you didn't confirm it: ${labels.joinToString()}"
                }
            } finally {
                refresh()
                onUndone()
            }
        }
    }

    fun undo(steps: List<UndoStep>) {
        runner.run("Putting it back...") { conn ->
            _state.update { it.copy(result = null) }
            try {
                val failed = engine.undo(conn, steps.flatMap { it.undoable }.toSet()).failed
                val left = readSteps(conn)
                describe(steps, failed).also { result -> _state.value = UndoState(steps = left, result = result) }
            } catch (e: TweakException) {
                _state.update { it.copy(result = e.message) }
                throw e
            } finally {
                onUndone()
            }
        }
    }

    private suspend fun readSteps(conn: ConnectionManager): List<UndoStep> =
        engine.list(conn)
            .groupBy { it.time }
            .map { (time, tweaks) -> UndoStep(time, tweaks.first().label, tweaks.first().tool, tweaks) }
            .sortedByDescending { it.time }

    private fun describe(steps: List<UndoStep>, failed: List<Pair<SavedTweak, TweakException>>): String {
        if (failed.isEmpty()) return steps.singleOrNull()?.let { "Put back: ${it.label}" } ?: "All ${steps.size} changes were put back."
        val labels = failed.map { (tweak, _) -> "\"${tweak.label}\"" }.distinct().joinToString()
        val reasons = failed.map { (_, error) -> error.message }.distinct().joinToString(" ")
        return "Couldn't put back $labels. $reasons"
    }
}
