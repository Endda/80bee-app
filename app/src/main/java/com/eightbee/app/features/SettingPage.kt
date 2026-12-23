package com.eightbee.app.features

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
import java.io.IOException

/** This phone can't use the page at all. The [message] says why and is shown as it is. */
class PageUnavailableException(message: String) : Exception(message)

data class SettingPageState<out T : Any>(
    /** What the phone has now, or null until it's been read. */
    val content: T? = null,
    /** What the page is doing, how the last change went, or why there's nothing to choose. */
    val status: String = ""
)

/**
 * A page that shows one of the phone's settings and changes it. [what] is what the page reads, such as
 * "the default apps". [read] can throw a [PageUnavailableException].
 */
class SettingPageController<T : Any>(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    private val engine: TweakEngine,
    private val what: String,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val read: suspend (ConnectionManager) -> T
) {
    private val _state = MutableStateFlow(SettingPageState<T>())
    val state: StateFlow<SettingPageState<T>> = _state.asStateFlow()
    private var refreshJob: Job? = null

    /** Goes up whenever the phone may be another one. */
    @Volatile
    private var phone = 0

    /** Drops everything, which may be another phone's. */
    fun onConnectionChanged() {
        phone++
        refreshJob?.cancel()
        _state.value = SettingPageState()
    }

    /** Reads the phone again. What was read before stays until then. */
    fun refresh() {
        refreshJob?.cancel()
        val conn = connectionProvider()
        if (conn?.isShellReady != true) return onConnectionChanged()
        if (_state.value.content == null) _state.value = SettingPageState(status = "Reading $what...")
        refreshJob = scope.launch(dispatcher) {
            val now = readState(conn)
            ensureActive()
            _state.value = now
        }
    }

    /** Makes a change that can be undone, then shows what the phone has now. */
    fun change(step: TweakStep) = perform { conn -> if (engine.apply(conn, step)) "${step.label}." else TweakEngine.NOT_CHANGED }

    /** Like [change], for a [task] of its own. It returns how it went. */
    fun perform(task: suspend (ConnectionManager) -> String) {
        if (_state.value.content == null) return
        val changed = phone
        runner.run("Changing $what...") { conn ->
            if (phone != changed) throw IOException("Nothing was changed: the phone was disconnected.")
            val outcome = try {
                task(conn)
            } catch (e: TweakException) {
                showAfter(e.message.orEmpty(), conn, changed)
                throw e
            }
            showAfter(outcome, conn, changed)
            outcome
        }
    }

    private suspend fun showAfter(outcome: String, conn: ConnectionManager, changed: Int) {
        val now = readState(conn, outcome)
        if (phone != changed) return
        refreshJob?.cancel() // it may have read the old values
        _state.value = now
    }

    private suspend fun readState(conn: ConnectionManager, status: String = ""): SettingPageState<T> =
        try {
            SettingPageState(read(conn), status)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PageUnavailableException) {
            SettingPageState(status = e.message.orEmpty())
        } catch (e: Exception) {
            SettingPageState(status = "80bee couldn't read $what. ${e.message.orEmpty()}".trim())
        }
}
