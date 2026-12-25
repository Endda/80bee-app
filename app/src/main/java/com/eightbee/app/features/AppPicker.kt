package com.eightbee.app.features

import com.eightbee.app.BloatInfo
import com.eightbee.app.PackageDatabase
import com.eightbee.app.TextRes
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

/** An app on the phone. One with a [note] is listed first. */
data class PhoneApp(val packageName: String, val name: String, val note: TextRes? = null) {
    fun matches(query: String): Boolean = "$name $packageName".contains(query.trim(), ignoreCase = true)
}

data class AppPickerState(
    /** Null until they've been read. */
    val apps: List<PhoneApp>? = null,
    val includesSystem: Boolean = false,
    /** Why [apps] couldn't be read. */
    val problem: String? = null
)

/** The apps of the phone's main user, to choose one from. Shown by `AppPickerContent`. */
class AppPicker(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val loadDatabase: () -> Map<String, BloatInfo>,
    /** Apps to list first, by package name. */
    private val featured: Map<String, KnownApp> = emptyMap(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _state = MutableStateFlow(AppPickerState())
    val state: StateFlow<AppPickerState> = _state.asStateFlow()
    private var refreshJob: Job? = null
    private var notes: Map<String, TextRes> = emptyMap()

    /** Drops the list, which may be another phone's. */
    fun clear() {
        refreshJob?.cancel()
        notes = emptyMap()
        _state.value = AppPickerState()
    }

    fun includeSystem(include: Boolean) {
        _state.update { it.copy(apps = null, includesSystem = include) }
        refresh()
    }

    /** Reads the list again. The old one stays until then. [notes] are about single apps, by package name. */
    fun refresh(notes: Map<String, TextRes> = this.notes) {
        this.notes = notes
        refreshJob?.cancel()
        val conn = connectionProvider()
        if (conn?.isShellReady != true) {
            _state.value = AppPickerState(problem = "Connect your phone to see its apps.")
            return
        }
        val includesSystem = _state.value.includesSystem
        refreshJob = scope.launch(dispatcher) {
            val read = try {
                AppPickerState(readApps(conn, includesSystem, notes), includesSystem)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppPickerState(includesSystem = includesSystem, problem = "The list of apps couldn't be read. ${e.message.orEmpty()}".trim())
            }
            _state.value = read
        }
    }

    private suspend fun readApps(conn: ConnectionManager, includesSystem: Boolean, notes: Map<String, TextRes>): List<PhoneApp> {
        val result = conn.runShellExact("pm list packages --user 0" + if (includesSystem) "" else " -3")
        if (result.hasFailed) throw IOException(result.output)
        val database = loadDatabase()
        return parsePmListPackages(result.output)
            .filter(PackageDatabase::isValidPackageName)
            .map { app ->
                val known = featured[app]
                PhoneApp(app, known?.name ?: appName(conn, app, database[app]), notes[app] ?: known?.let { TextRes(it.noteRes) })
            }
            .sortedWith(compareBy<PhoneApp> { it.note == null }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
}
