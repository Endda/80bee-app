package com.eightbee.app.features

import com.eightbee.app.connection.ConnectionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Reads and changes the [VisionControl]s. [state] is empty until they've been read. */
class VisionComfortController(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    private val engine: TweakEngine,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _state = MutableStateFlow<Map<VisionControl, VisionState>>(emptyMap())
    val state: StateFlow<Map<VisionControl, VisionState>> = _state.asStateFlow()
    private var refreshJob: Job? = null

    /** Drops the values, which may be another phone's, and reads them again. */
    fun refresh() {
        refreshJob?.cancel()
        _state.value = emptyMap()
        val conn = connectionProvider()
        if (conn?.isShellReady != true) return
        refreshJob = scope.launch(dispatcher) {
            val reading = try {
                read(conn)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                VisionReading(emptyMap())
            }
            show(reading)
        }
    }

    fun change(control: VisionControl, value: String) =
        changeSettings("Changing ${control.label.lowercase()}...") { control.step(value, it) }

    /** Makes text and everything else larger, as one step. Leaves alone what's already that large. */
    fun setUpLargeText() = changeSettings("Setting up large text...", VisionControl::largeTextStep)

    private fun changeSettings(status: String, step: (VisionReading) -> TweakStep?) {
        runner.run(status, afterSuccess = { conn -> show(read(conn)) }) { conn ->
            refreshJob?.cancel()
            try {
                val wanted = step(read(conn)) ?: return@run "The text and screen on this phone are already this large or larger."
                if (engine.apply(conn, wanted)) "${wanted.label}." else TweakEngine.NOT_CHANGED
            } catch (e: TweakException) {
                refresh() // part of the change may be in place
                throw e
            }
        }
    }

    private suspend fun read(conn: ConnectionManager) = VisionReading(conn.queryKeyValues(VisionControl.QUERIES))

    private fun show(reading: VisionReading) {
        _state.value = VisionControl.entries.associateWith { it.stateOn(reading) }
    }
}
