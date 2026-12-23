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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** The phone's storage, in bytes. */
data class StorageSpace(val total: Long, val free: Long)

data class ClearCachesState(
    /** Null until it's been read, or if it can't be. */
    val space: StorageSpace? = null,
    /** What it's doing, or how it went. */
    val status: String = ""
)

/** Has Android delete every app's temporary files, and shows how much space that freed. */
class ClearCachesController(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _state = MutableStateFlow(ClearCachesState())
    val state: StateFlow<ClearCachesState> = _state.asStateFlow()
    private var refreshJob: Job? = null

    /** Drops everything, which may be another phone's. */
    fun onConnectionChanged() {
        refreshJob?.cancel()
        _state.value = ClearCachesState()
    }

    fun refresh() {
        refreshJob?.cancel()
        val conn = connectionProvider()
        if (conn?.isShellReady != true) return onConnectionChanged()
        refreshJob = scope.launch(dispatcher) {
            val space = try {
                readSpace(conn)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null // only extra: clearing reads it again, and says so if it can't
            }
            _state.update { it.copy(space = space) }
        }
    }

    fun clear() {
        if (connectionProvider()?.isShellReady != true) return
        val started = ClearCachesState(_state.value.space, "Clearing. This can take a minute...")
        _state.value = started
        runner.run("Clearing caches...") { conn ->
            refreshJob?.cancel()
            // Not shown if the phone was disconnected since
            fun show(space: StorageSpace?, status: String) =
                _state.update { if (it.status == started.status) ClearCachesState(space, status) else it }
            try {
                val before = readSpace(conn)
                val result = conn.runShellExact(CLEAR)
                val after = readSpace(conn)
                val freed = after.free - before.free
                val status = when {
                    freed >= WORTH_SAYING -> "Done: ${formatBytes(freed)} freed."
                    result.hasFailed || "exception" in result.output.lowercase() -> "The phone didn't clear the caches."
                    else -> "Done. There was almost nothing to clear."
                }
                show(after, status)
                status
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show(started.space, e.message.orEmpty())
                throw e
            }
        }
    }

    private suspend fun readSpace(conn: ConnectionManager): StorageSpace {
        val (total, free) = SIZES.find(conn.read("df -k /data"))?.destructured
            ?: throw IOException("The phone's free space couldn't be read.")
        return StorageSpace(total.toLong() * 1024, free.toLong() * 1024)
    }

    private companion object {
        // Android clears caches until this much space is free. No phone has that much, so it clears them all.
        const val CLEAR = "pm trim-caches 4096G"
        const val WORTH_SAYING = 1_000_000L
        val SIZES = Regex("\\s(\\d+)\\s+\\d+\\s+(\\d+)\\s+\\d+%")
    }
}
