package com.eightbee.app.features

import android.os.Build
import androidx.annotation.StringRes
import com.eightbee.app.BloatInfo
import com.eightbee.app.R
import com.eightbee.app.TextRes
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDateTime

/*
 * Why Apps Close: Android's record of how each app last ended, in plain words. It only reads the phone.
 * The rules match the site's (80bee-web/src/js/features/why-apps-close.js).
 */

/** The whole record can be hundreds of KB, so only the parts used here leave the phone. "end" shows that nothing is missing. */
private const val READ_RECORD = "dumpsys activity exit-info | grep -oE '^ACTIVITY MANAGER PROCESS EXIT INFO|^ +package: .*|" +
    "timestamp=[0-9-]+ [0-9:]+|(realUid|packageUid|user|reason|subreason|status|importance)=[0-9]+'; echo end"

/** From Android's ActivityManager: at or below this, the user could see, hear or otherwise notice the app. */
private const val IN_USE = 230

/** A helper, such as a browser tab's, that the app was done with. */
private const val ISOLATED_NOT_NEEDED = 17

/** An app or the phone cleared it while nobody was using it. One UI does this to about 100 apps on some nights. */
private const val KILLED_IN_BACKGROUND = 24
private const val SIGKILL = 9
private const val LOW_MEMORY = 3

/** One time an app ended, with the numbers of Android's ApplicationExitInfo. */
private class ExitRecord(val time: LocalDateTime) {
    val values = mutableMapOf<String, Int>()
    val isInUse get() = values["importance"].let { it != null && it <= IN_USE }

    /** Leaves out other users' apps, and helpers that run under a number of their own. */
    val isTheAppItself
        get() = (values["user"] ?: 0) == 0 && values["realUid"] == values["packageUid"] && values["subreason"] != ISOLATED_NOT_NEEDED
}

/**
 * Why an app ended, worst first. The first one that fits counts. [reasons] are the REASON_ numbers of Android's
 * ApplicationExitInfo. One with a [noteRes] is worth a look, so its apps come first in the list.
 */
enum class ClosingKind(
    @param:StringRes val titleRes: Int,
    @param:StringRes val textRes: Int,
    @param:StringRes val noteRes: Int?,
    private val reasons: Set<Int>
) {
    CRASHED(R.string.closings_crashed_title, R.string.closings_crashed_text, R.string.closings_crashed_note, setOf(4, 5, 7)),
    FROZE(R.string.closings_froze_title, R.string.closings_froze_text, R.string.closings_froze_note, setOf(6)),
    USED_TOO_MUCH(R.string.closings_used_title, R.string.closings_used_text, R.string.closings_used_note, setOf(9)),
    OUT_OF_MEMORY(R.string.closings_memory_title, R.string.closings_memory_text, R.string.closings_memory_note, setOf(2, LOW_MEMORY)),
    STOPPED(R.string.closings_stopped_title, R.string.closings_stopped_text, R.string.closings_stopped_note, setOf(10, 11)),
    CLEARED(R.string.closings_cleared_title, R.string.closings_cleared_text, null, setOf(10)),
    IN_BACKGROUND(R.string.closings_background_title, R.string.closings_background_text, null, setOf(2, LOW_MEMORY, 13, 14)),
    BY_ITSELF(R.string.closings_itself_title, R.string.closings_itself_text, null, setOf(1, 8, 12, 15, 16)),
    UNCLEAR(R.string.closings_unclear_title, R.string.closings_unclear_text, null, emptySet());

    private fun fits(record: ExitRecord): Boolean {
        val reason = record.values["reason"]
        return when (this) {
            UNCLEAR -> true
            OUT_OF_MEMORY -> reason in reasons && record.isInUse && (reason == LOW_MEMORY || record.values["status"] == SIGKILL)
            STOPPED -> reason in reasons && record.values["subreason"] != KILLED_IN_BACKGROUND
            IN_BACKGROUND -> reason in reasons && !record.isInUse
            else -> reason in reasons
        }
    }

    companion object {
        private fun of(record: ExitRecord): ClosingKind = entries.first { it.fits(record) }

        /** Reads each app's endings from the output of [READ_RECORD]. */
        internal fun parse(output: String): Map<String, List<Closings>> {
            val lines = output.lines().map { it.trim() }
            if (!lines.first().startsWith("ACTIVITY MANAGER") || lines.last() != "end") {
                throw IOException("The phone didn't give its whole record. Try again.")
            }
            val apps = mutableMapOf<String, MutableList<ExitRecord>>()
            var records: MutableList<ExitRecord>? = null
            for (line in lines.subList(1, lines.size - 1)) {
                if (line.startsWith("package: ")) {
                    records = apps.getOrPut(line.removePrefix("package: ")) { mutableListOf() }
                    continue
                }
                val (key, value) = line.split('=', limit = 2).takeIf { it.size == 2 } ?: continue
                if (key == "timestamp") {
                    records?.add(ExitRecord(LocalDateTime.parse(value.replace(' ', 'T'))))
                } else {
                    // Only the first counts: a description can hold anything.
                    value.toIntOrNull()?.let { records?.lastOrNull()?.values?.putIfAbsent(key, it) }
                }
            }
            return apps.mapValues { (_, all) ->
                all.filter { it.isTheAppItself }.groupBy(::of).toSortedMap()
                    .map { (kind, found) -> Closings(kind, found.size, found.maxOf { it.time }) }
            }
        }
    }
}

/** How often an app ended for one reason, and when it last did, by the phone's own clock. */
data class Closings(val kind: ClosingKind, val times: Int, val last: LocalDateTime) {
    val timesText: TextRes get() = if (times == 1) TextRes(R.string.closings_once) else named(R.string.closings_times_format, times)
}

/** What the list of apps says about one, or null if nothing is worth a look. */
private fun noteOf(closings: List<Closings>): TextRes? = closings
    .mapNotNull { found -> found.kind.noteRes?.let { TextRes(R.string.closings_note_format, listOf(TextRes(it), found.timesText)) } }
    .reduceOrNull { notes, note -> TextRes(R.string.closings_notes_format, listOf(notes, note)) }

data class WhyAppsCloseState(
    /** The chosen app, or null while the user is choosing one. */
    val app: PhoneApp? = null,
    /** Every app's endings, worst first, or null until they've been read. */
    val record: Map<String, List<Closings>>? = null,
    /** Why the record couldn't be read. */
    val problem: String? = null
) {
    /** The chosen app's endings, or null until they've been read. */
    val closings: List<Closings>? get() = record?.let { it[app?.packageName].orEmpty() }
}

/** Lets the user choose an app, then explains why it closed. */
class WhyAppsCloseController(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    loadDatabase: () -> Map<String, BloatInfo>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    val picker = AppPicker(scope, connectionProvider, loadDatabase, dispatcher = dispatcher)

    private val _state = MutableStateFlow(WhyAppsCloseState())
    val state: StateFlow<WhyAppsCloseState> = _state.asStateFlow()
    private var readJob: Job? = null

    /** Drops everything, which may be another phone's. */
    fun onConnectionChanged() {
        readJob?.cancel()
        _state.value = WhyAppsCloseState()
        picker.clear()
    }

    /** Reads the record again. The chosen app stays open. */
    fun refresh() {
        readJob?.cancel()
        val conn = connectionProvider()
        if (conn?.isShellReady != true) {
            onConnectionChanged()
            return picker.refresh() // says to connect a phone
        }
        _state.update { it.copy(record = null, problem = null) }
        readJob = scope.launch(dispatcher) {
            val read = try {
                WhyAppsCloseState(record = readRecord(conn))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                WhyAppsCloseState(problem = e.message.orEmpty())
            }
            ensureActive()
            _state.update { read.copy(app = it.app) }
            read.record?.let { record -> picker.refresh(record.mapNotNull { (app, closings) -> noteOf(closings)?.let { app to it } }.toMap()) }
        }
    }

    fun open(app: PhoneApp) = _state.update { it.copy(app = app) }

    /** Goes back to choosing an app. */
    fun close() = _state.update { it.copy(app = null) }

    private suspend fun readRecord(conn: ConnectionManager): Map<String, List<Closings>> {
        if (conn.sdkInt() < Build.VERSION_CODES.R) throw IOException("This needs Android 11 or newer.")
        return ClosingKind.parse(conn.read(READ_RECORD))
    }
}
