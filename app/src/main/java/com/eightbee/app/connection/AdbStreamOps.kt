package com.eightbee.app.connection

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets

/** Runs [block] on [dispatcher], wrapping non-IO failures in an IOException prefixed with [errorPrefix]. */
internal suspend inline fun <T> withWrappedIoError(
    dispatcher: CoroutineDispatcher,
    errorPrefix: String,
    crossinline block: suspend CoroutineScope.() -> T
): T = withContext(dispatcher) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException("$errorPrefix: ${e.message}", e)
    }
}

/** One ADB service stream, adapted from whichever ADB library the transport uses. */
internal interface AdbStreamPort : Closeable {
    /** Returns the next chunk of data, or null once the stream has ended. */
    fun read(): ByteArray?

    /** Writes the first [length] bytes of [buffer]. */
    fun write(buffer: ByteArray, length: Int)

    val isClosed: Boolean
}

/**
 * Shell, push and pull over ADB service streams. Shared by every ADB transport (OTG, wireless),
 * which only supply [openStream] and [requireConnected].
 */
internal class AdbStreamOps(
    private val transportLabel: String,
    private val tag: String,
    private val ioDispatcher: CoroutineDispatcher,
    private val logSink: (isError: Boolean, tag: String, message: String) -> Unit,
    private val requireConnected: () -> Unit,
    private val openStream: (destination: String) -> AdbStreamPort
) {

    private inline fun <T> withStream(destination: String, block: (AdbStreamPort) -> T): T {
        var stream: AdbStreamPort? = null
        return try {
            stream = openStream(destination)
            block(stream)
        } finally {
            runCatching { stream?.close() }
        }
    }

    private fun readStreamText(stream: AdbStreamPort): String {
        val output = StringBuilder()
        readStreamFully(stream) { bytes -> output.append(String(bytes, StandardCharsets.UTF_8)) }
        return output.toString().trim()
    }

    private inline fun readStreamFully(stream: AdbStreamPort, onChunk: (ByteArray) -> Unit) {
        while (true) {
            val bytes = stream.read() ?: break
            onChunk(bytes)
        }
    }

    private inline fun copyToStream(
        input: InputStream,
        stream: AdbStreamPort,
        onClosed: (Long) -> Unit = {},
        onProgress: (Long) -> Unit = {}
    ): Long {
        var sent = 0L
        val buffer = ByteArray(4096)
        while (true) {
            val bytesRead = input.read(buffer)
            if (bytesRead == -1) break
            if (stream.isClosed) {
                onClosed(sent)
                break
            }
            stream.write(buffer, bytesRead)
            sent += bytesRead
            onProgress(sent)
        }
        return sent
    }

    suspend fun runShellCommand(command: String): String =
        withWrappedIoError(ioDispatcher, "Error executing via $transportLabel") {
            withStream("shell:$command", ::readStreamText)
        }

    suspend fun runShellCommandWithInput(command: String, input: InputStream): String =
        withWrappedIoError(ioDispatcher, "Error executing via $transportLabel") {
            withStream("shell:$command") { stream ->
                val writerJob = launch {
                    try {
                        copyToStream(input, stream)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logSink(true, tag, "Error writing stream input: ${e.message}")
                    }
                }
                try {
                    val output = readStreamText(stream)
                    writerJob.join()
                    output
                } finally {
                    writerJob.cancel()
                }
            }
        }

    suspend fun runShellCommandLive(command: String, onLineRead: (String) -> Unit): Unit =
        withWrappedIoError(ioDispatcher, "Error executing via $transportLabel") {
            withStream("shell:$command") { stream ->
                val buffer = StringBuilder()
                readStreamFully(stream) { bytes ->
                    buffer.append(String(bytes, StandardCharsets.UTF_8))
                    var newlineIndex = buffer.indexOf("\n")
                    while (newlineIndex != -1) {
                        onLineRead(buffer.substring(0, newlineIndex))
                        buffer.delete(0, newlineIndex + 1)
                        newlineIndex = buffer.indexOf("\n")
                    }
                }
                if (buffer.isNotEmpty()) {
                    onLineRead(buffer.toString())
                }
            }
        }

    private suspend fun statRemoteSize(remotePath: String): Long? {
        val quoted = quoteRemoteShellPath(remotePath)
        return runShellCommand("stat -c %s $quoted").trim().toLongOrNull()
    }

    suspend fun pushFile(
        input: InputStream,
        size: Long,
        remotePath: String,
        onProgress: ((Long, Long) -> Unit)?
    ): Unit = withContext(ioDispatcher) {
        requireConnected()
        val quotedPath = quoteRemoteShellPath(remotePath)
        logSink(false, tag, "pushFile: Opening stream to dd of=$quotedPath status=none...")
        // Closing the stream delivers EOF (CLSE) to dd's stdin so it exits cleanly.
        withStream("exec:dd of=$quotedPath status=none") { stream ->
            val sent = copyToStream(
                input = input,
                stream = stream,
                onClosed = { sentSoFar ->
                    throw IOException("Remote closed stream prematurely after $sentSoFar / $size bytes")
                },
                onProgress = { sentSoFar -> onProgress?.invoke(sentSoFar, size) }
            )
            if (sent != size) {
                throw IOException("Push incomplete for $remotePath: sent $sent of $size bytes")
            }
        }

        var remoteSize: Long? = null
        for (attempt in 0 until 15) {
            remoteSize = statRemoteSize(remotePath)
            if (remoteSize == size) break
            delay(100)
        }
        if (remoteSize != size) {
            throw IOException("Push size verification failed for $remotePath: expected $size bytes, got ${remoteSize ?: "unknown"}")
        }
        logSink(false, tag, "pushFile: Verified $size bytes written to $remotePath")
    }

    suspend fun pullFile(
        remotePath: String,
        destination: File,
        maxBytes: Long,
        onProgress: ((Long) -> Unit)?
    ): Unit = withContext(ioDispatcher) {
        requireConnected()
        val quotedPath = quoteRemoteShellPath(remotePath)
        val expectedSize = statRemoteSize(remotePath)
            ?: throw IOException("Unable to stat remote file before pull: $remotePath")
        if (expectedSize <= 0L || expectedSize > maxBytes) {
            throw IOException("Unexpected remote file size for $remotePath: $expectedSize bytes")
        }

        try {
            withStream("exec:cat $quotedPath") { stream ->
                var received = 0L
                destination.outputStream().buffered().use { out ->
                    readStreamFully(stream) { bytes ->
                        received += bytes.size
                        if (received > maxBytes) {
                            throw IOException("Pulled file exceeded maximum allowed size ($maxBytes bytes)")
                        }
                        out.write(bytes)
                        onProgress?.invoke(received)
                    }
                }
                if (received != expectedSize) {
                    throw IOException("Pull size verification failed for $remotePath: expected $expectedSize bytes, got $received")
                }
            }
        } catch (e: Exception) {
            destination.delete()
            throw e
        }
    }
}
