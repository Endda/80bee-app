package com.eightbee.app.features

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.eightbee.app.ConnectedPhone
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.connection.ConnectionState
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt

internal const val MAX_SIDELOAD_APK_ENTRIES = 200
internal const val MAX_SIDELOAD_BYTES = 4L * 1024 * 1024 * 1024
internal const val MAX_BOOT_IMAGE_BYTES = 512L * 1024 * 1024
internal const val MAX_MAGISK_APK_BYTES = 256L * 1024 * 1024
internal const val MAX_SNAPSHOT_BYTES = 5 * 1024 * 1024

/** The target device's API level, or 0 when `ro.build.version.sdk` is missing or unparsable. */
internal suspend fun ConnectionManager.sdkInt(): Int =
    runShellCommand("getprop ro.build.version.sdk").trim().toIntOrNull() ?: 0

/** Whether Android is running on the phone and takes shell commands. */
internal val ConnectionManager.isShellReady: Boolean
    get() = connectionState.value.let { it == ConnectionState.AdbConnected || it == ConnectionState.LocalConnected }

internal fun copyBounded(
    input: InputStream,
    output: OutputStream,
    budget: Long,
    overflowMessage: String = "Archive is too large to sideload.",
    bufferSize: Int = 64 * 1024,
    onBytesCopied: ((Long) -> Unit)? = null
): Long {
    val buffer = ByteArray(bufferSize)
    var copied = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        copied += read
        if (copied > budget) throw IOException(overflowMessage)
        output.write(buffer, 0, read)
        onBytesCopied?.invoke(copied)
    }
    return copied
}

internal fun readUriTextBounded(
    context: Context,
    uri: Uri,
    maxBytes: Int = MAX_SNAPSHOT_BYTES
): String {
    val stream = context.contentResolver.openInputStream(uri)
        ?: throw IOException("Unable to open selected snapshot file.")
    stream.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                throw IOException("Snapshot file exceeds the 5 MB limit.")
            }
            out.write(buffer, 0, read)
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }
}

/**
 * Lowercase hex SHA-256 of each certificate that signed [apkFile], or empty if it is unsigned, doesn't parse, or its
 * signature doesn't match its contents.
 */
@Suppress("DEPRECATION")
internal fun apkSignerSha256(packageManager: PackageManager, apkFile: File): Set<String> {
    // GET_SIGNATURES is needed on every version: on API 28-29 it is the only flag that makes the platform verify an archive.
    var flags = PackageManager.GET_SIGNATURES
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) flags = flags or PackageManager.GET_SIGNING_CERTIFICATES
    val info = packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
    val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info?.signingInfo?.apkContentsSigners
    } else {
        info?.signatures
    }
    return signers.orEmpty().mapTo(mutableSetOf()) { signer ->
        sha256Hex(signer.toByteArray())
    }
}

internal fun getUriFileName(context: Context, uri: Uri): String {
    var result: String? = null
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index != -1) {
                    result = cursor.getString(index)
                }
            }
        }
    }
    if (result == null) {
        val path = uri.path
        if (path != null) {
            val cut = path.lastIndexOf('/')
            result = if (cut != -1) path.substring(cut + 1) else path
        }
    }
    return result ?: "unknown"
}

internal fun getUriSize(context: Context, uri: Uri): Long {
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx != -1 && !cursor.isNull(idx)) {
                    return cursor.getLong(idx)
                }
            }
        }
    }
    return -1L
}

internal fun parsePmListPackages(output: String): List<String> {
    return output.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("package:") }
        .map { it.substringAfter("package:") }
        .filter { it.isNotEmpty() }
        .toList()
}

/** What [phoneFrom] needs from [queryKeyValues]. */
internal val PHONE_QUERIES = mapOf("brand" to "getprop ro.product.manufacturer", "sdk" to "getprop ro.build.version.sdk")

/** The phone that gave these answers to [PHONE_QUERIES]. */
internal fun phoneFrom(values: Map<String, String>) =
    ConnectedPhone(brand = values["brand"].orEmpty(), sdk = values["sdk"]?.toIntOrNull() ?: 0)

private const val KV_MARKER_PREFIX = "__K_"
private const val KV_MARKER_SEP = "__="

internal suspend fun ConnectionManager.queryKeyValues(queries: Map<String, String>): Map<String, String> {
    if (queries.isEmpty()) return emptyMap()
    val script = queries.entries.joinToString("; ") { (key, cmd) ->
        "echo \"$KV_MARKER_PREFIX${key}$KV_MARKER_SEP$($cmd 2>/dev/null)\""
    }
    return parseKeyValueOutput(runShellCommand(script))
}

internal fun parseKeyValueOutput(raw: String): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    for (line in raw.lineSequence()) {
        val trimmed = line.trim()
        if (!trimmed.startsWith(KV_MARKER_PREFIX)) continue
        val sepIdx = trimmed.indexOf(KV_MARKER_SEP, startIndex = KV_MARKER_PREFIX.length)
        if (sepIdx == -1) continue
        val key = trimmed.substring(KV_MARKER_PREFIX.length, sepIdx)
        val value = trimmed.substring(sepIdx + KV_MARKER_SEP.length).trim()
        result[key] = value
    }
    return result
}

/** A command's exact output, without its last line break, and its exit code. */
internal class ShellResult(val output: String, val exitCode: Int)

private const val EXACT_START = "80bee-start"
private const val EXACT_EXIT = "80bee-exit:"

/**
 * Runs [command] when the exact output matters: spaces at both ends are kept, errors are part of the output,
 * and output that was cut short is an [IOException].
 */
internal suspend fun ConnectionManager.runShellExact(command: String): ShellResult {
    var raw = runShellCommand("echo $EXACT_START; { $command; } 2>&1; echo \"$EXACT_EXIT\$?\"")
    if (raw.startsWith("$EXACT_START\r\n")) raw = raw.replace("\r\n", "\n") // Android 6 and older
    val exitCode = raw.substringAfterLast(EXACT_EXIT, "").toIntOrNull()
    if (!raw.startsWith("$EXACT_START\n") || exitCode == null) throw IOException("The phone stopped answering partway through.")
    val output = raw.removePrefix("$EXACT_START\n").substringBeforeLast(EXACT_EXIT).removeSuffix("\n")
    return ShellResult(output, exitCode)
}

/** [text] as one word for the phone's shell, whatever it contains. */
internal fun shellQuote(text: String): String = "'${text.replace("'", "'\\''")}'"

/** A size to show, in thousands like Android's own settings. */
internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", bytes / 1e9)
    bytes >= 1_000_000 -> "${(bytes / 1e6).roundToInt()} MB"
    else -> "${(bytes / 1e3).roundToInt()} KB"
}

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
