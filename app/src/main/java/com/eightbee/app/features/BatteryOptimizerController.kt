package com.eightbee.app.features

import com.eightbee.app.connection.ConnectionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Reads and switches the [OptimizerTweak]s; [state] holds the ones currently on. */
class BatteryOptimizerController(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    private val engine: TweakEngine
) {
    private val _state = MutableStateFlow<Set<OptimizerTweak>>(emptySet())
    val state: StateFlow<Set<OptimizerTweak>> = _state.asStateFlow()
    private var refreshJob: Job? = null

    fun refreshState() {
        val conn = connectionProvider() ?: return
        if (!conn.isAvailable()) return
        refreshJob?.cancel()
        refreshJob = scope.launch(Dispatchers.IO) {
            try {
                readState(conn)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun readState(conn: ConnectionManager) {
        val read = conn.queryKeyValues(REFRESH_QUERIES)
        _state.value = OptimizerTweak.entries.filter { tweak -> tweak.values.all { it.isIn(read[it.setting.id]) } }.toSet()
    }

    /** Turning a switch off puts back the values from before 80bee turned it on, or Android's defaults if none are saved. */
    fun setTweak(tweak: OptimizerTweak, active: Boolean) {
        runner.run("Changing battery settings...", afterSuccess = ::readState) { conn ->
            val step = if (active) tweak.turnOn() else tweak.turnOff(stillOn = _state.value)
            val changed = try {
                if (active) engine.apply(conn, step) else engine.restore(conn, step)
            } catch (e: TweakException) {
                refreshState() // part of the change may be in place
                throw e
            }
            if (changed) "${step.label}." else TweakEngine.NOT_CHANGED
        }
    }

    private companion object {
        val REFRESH_QUERIES = OptimizerTweak.entries.flatMap { it.values }.associate { it.setting.id to it.setting.readCommand }
    }
}
