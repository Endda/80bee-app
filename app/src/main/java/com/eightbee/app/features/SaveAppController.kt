package com.eightbee.app.features

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.eightbee.app.BloatInfo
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
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The file the user chose to save to. */
interface SaveDestination {
    fun open(): OutputStream

    /** Removes it, so a file that's empty or cut short isn't mistaken for the app. */
    fun delete()
}

class DocumentDestination(private val resolver: ContentResolver, private val uri: Uri) : SaveDestination {
    // "t" empties a file that's being replaced.
    override fun open() = resolver.openOutputStream(uri, "wt") ?: throw IOException("The file couldn't be opened.")

    override fun delete() {
        runCatching { DocumentsContract.deleteDocument(resolver, uri) } // some places don't allow it
    }
}

/** One of an app's APK files on the phone. */
data class ApkPart(val path: String, val size: Long)

/** The APK files of an app: one, or several that Android installs together. */
data class AppFiles(val version: String, val parts: List<ApkPart>) {
    val size: Long get() = parts.sumOf { it.size }
    val isSplit: Boolean get() = parts.size > 1

    val mimeType: String get() = if (isSplit) "application/octet-stream" else "application/vnd.android.package-archive"

    fun fileName(app: String): String {
        val name = listOf(app, version).filter { it.isNotEmpty() }.joinToString("-").replace(Regex("[^\\w.+-]+"), "_")
        return "$name.${if (isSplit) "apks" else "apk"}"
    }
}

data class SaveAppState(
    /** The chosen app, or null while the user is choosing one. */
    val app: PhoneApp? = null,
    /** Null until they've been read, or if [app] can't be saved. */
    val files: AppFiles? = null,
    /** How much has been copied, or null while nothing is being saved. */
    val percent: Int? = null,
    /** What it's doing, how it went, or why the app can't be saved. */
    val status: String = ""
)

/** Copies an installed app to a file: one .apk, or one .apks when the app comes in parts. */
class SaveAppController(
    private val scope: CoroutineScope,
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    loadDatabase: () -> Map<String, BloatInfo>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    val picker = AppPicker(scope, connectionProvider, loadDatabase, dispatcher = dispatcher)

    private val _state = MutableStateFlow(SaveAppState())
    val state: StateFlow<SaveAppState> = _state.asStateFlow()
    private var readJob: Job? = null

    /** Drops everything, which may be another phone's. */
    fun onConnectionChanged() {
        close()
        picker.clear()
    }

    fun open(app: PhoneApp) {
        readJob?.cancel()
        val conn = connectionProvider()
        if (conn?.isShellReady != true) return close()
        _state.value = SaveAppState(app, status = "Reading the app...")
        readJob = scope.launch(dispatcher) {
            val read = try {
                SaveAppState(app, readFiles(conn, app.packageName))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SaveAppState(app, status = e.message.orEmpty())
            }
            _state.update { if (it.app == app) read else it }
        }
    }

    /** Goes back to choosing an app. One that's being saved carries on. */
    fun close() {
        readJob?.cancel()
        _state.value = SaveAppState()
    }

    /** Saves the chosen app to [destination], which is removed if that fails. */
    fun save(destination: SaveDestination) {
        val chosen = _state.value
        if (chosen.app == null || chosen.files == null || connectionProvider()?.isShellReady != true) {
            scope.launch(dispatcher) { destination.delete() }
            return runner.report(GONE)
        }
        fun show(change: SaveAppState.() -> SaveAppState) =
            _state.update { if (it.app == chosen.app && it.files == chosen.files) it.change() else it }
        runner.run("Saving ${chosen.app.name}...") { conn ->
            try {
                if (_state.value.app != chosen.app) throw IOException(GONE)
                show { copy(percent = 0, status = "Copying ${app?.name}. Keep the phone connected and 80bee open...") }
                copyParts(conn, chosen.files, destination) { copied ->
                    show { copy(percent = (copied * 100 / chosen.files.size).toInt()) }
                }
            } catch (e: Exception) {
                destination.delete()
                show { copy(percent = null, status = if (e is CancellationException) "" else e.message.orEmpty()) }
                throw e
            }
            val saved = "${chosen.app.name} is saved."
            show { copy(percent = null, status = saved) }
            saved
        }
    }

    private suspend fun copyParts(conn: ConnectionManager, files: AppFiles, destination: SaveDestination, onCopied: (Long) -> Unit) {
        var done = 0L
        suspend fun copy(part: ApkPart, output: OutputStream) {
            conn.pullFile(part.path, output, maxBytes = part.size) { onCopied(done + it) }
            done += part.size
        }
        destination.open().buffered().use { output ->
            if (!files.isSplit) return copy(files.parts.single(), output)
            ZipOutputStream(output).use { zip ->
                zip.setLevel(Deflater.NO_COMPRESSION) // APKs are already compressed
                for (part in files.parts) {
                    zip.putNextEntry(ZipEntry(part.path.substringAfterLast('/')))
                    copy(part, zip)
                    zip.closeEntry()
                }
            }
        }
    }

    private suspend fun readFiles(conn: ConnectionManager, app: String): AppFiles {
        val paths = parsePmListPackages(conn.runShellExact("pm path --user 0 ${shellQuote(app)}").output).filter { it.startsWith("/") }
        if (paths.isEmpty()) throw IOException("The phone has no APK for this app. It may have been removed or archived.")
        val result = conn.runShellExact("stat -c %s ${paths.joinToString(" ", transform = ::shellQuote)}")
        val sizes = result.output.lines().mapNotNull(String::toLongOrNull)
        if (result.hasFailed || sizes.size != paths.size) throw IOException("The phone doesn't let this app's files be read.")
        // An updated preinstalled app lists its original version too, after the current one.
        val versions = conn.runShellExact("dumpsys package ${shellQuote(app)} | grep versionName=").output
        val version = Regex("versionName=(.*)").find(versions)?.groupValues?.get(1)?.trim().orEmpty()
        val files = AppFiles(version, paths.zip(sizes, ::ApkPart))
        if (files.size > MAX_SIDELOAD_BYTES) {
            throw IOException("This app is ${formatBytes(files.size)}. The most 80bee can save is ${formatBytes(MAX_SIDELOAD_BYTES)}.")
        }
        return files
    }

    private companion object {
        const val GONE = "Nothing was saved: the app was closed or the phone was disconnected."
    }
}
