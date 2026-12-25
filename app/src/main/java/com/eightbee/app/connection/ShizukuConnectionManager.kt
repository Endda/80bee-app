package com.eightbee.app.connection

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.eightbee.app.features.copyBounded
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.lang.reflect.Method

class ShizukuConnectionManager(private val context: Context) : ConnectionManager {

    private val _isAvailableFlow = MutableStateFlow(isAvailable())
    override val isAvailableFlow: StateFlow<Boolean> = _isAvailableFlow.asStateFlow()

    private val _connectionState = MutableStateFlow(currentConnectionState())
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    override val isLocal: Boolean = true
    override val supportsFastboot: Boolean = false

    @Volatile
    private var listenersRegistered = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refresh()
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        refresh()
    }
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        refresh()
    }

    private val newProcessMethod: Method by lazy {
        // Shizuku.newProcess is private in API v13; cache the reflective handle once.
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        ).apply { isAccessible = true }
    }

    /** Android only tells 80bee about the apps under `<queries>` in the manifest: those with a launcher icon. */
    override fun appLabel(packageName: String): String? = try {
        val packageManager = context.packageManager
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    override suspend fun runShellCommand(command: String): String =
        executeProcess(command, input = null)

    override suspend fun runShellCommandWithInput(command: String, input: InputStream): String =
        executeProcess(command, input = input)

    override suspend fun runShellCommandLive(command: String, onLineRead: (String) -> Unit) {
        val output = executeProcess(command, input = null)
        if (output.isNotEmpty()) {
            output.lineSequence().forEach(onLineRead)
        }
    }

    override suspend fun pushFile(
        input: InputStream,
        size: Long,
        remotePath: String,
        onProgress: ((Long, Long) -> Unit)?
    ) {
        val quoted = quoteRemoteShellPath(remotePath)
        runShellCommandWithInput("cat > $quoted", input)
        onProgress?.invoke(size, size)
    }

    override suspend fun pullFile(
        remotePath: String,
        output: OutputStream,
        maxBytes: Long,
        onProgress: ((Long) -> Unit)?
    ): Unit = withWrappedIoError(Dispatchers.IO, "Error reading via Shizuku") {
        val quoted = quoteRemoteShellPath(remotePath)
        pullVerified(remotePath, runShellCommand("stat -c %s $quoted").toLongOrNull(), maxBytes) {
            val process = startProcess("cat $quoted")
            try {
                process.inputStream.use { input ->
                    copyBounded(input, output, maxBytes, "Pulled file exceeded maximum allowed size ($maxBytes bytes)") {
                        ensureActive()
                        onProgress?.invoke(it)
                    }
                }
            } finally {
                process.destroy()
            }
        }
    }

    private fun startProcess(command: String): Process =
        newProcessMethod.invoke(null, arrayOf("sh", "-c", command), null, null) as Process

    private suspend fun executeProcess(command: String, input: InputStream?): String = withContext(Dispatchers.IO) {
        if (!isAvailable()) {
            throw IOException("Shizuku is not running or permission not granted.")
        }

        try {
            val process = startProcess(command)
            coroutineScope {
                val inputJob = input?.let { stream ->
                    launch {
                        try {
                            process.outputStream.use { out ->
                                stream.copyTo(out)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                    }
                }

                // Drain stdout and stderr concurrently so large stderr cannot deadlock the pipe buffer.
                val stdoutDeferred = async {
                    BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
                }
                val stderrDeferred = async {
                    BufferedReader(InputStreamReader(process.errorStream)).use { it.readText() }
                }

                val stdout = stdoutDeferred.await()
                val stderr = stderrDeferred.await()
                inputJob?.join()
                process.waitFor()

                buildString {
                    if (stdout.isNotEmpty()) append(stdout)
                    if (stderr.isNotEmpty()) {
                        if (isNotEmpty() && !endsWith('\n')) append('\n')
                        append(stderr)
                    }
                }.trim()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Error executing via Shizuku: ${e.message}", e)
        }
    }

    override suspend fun sendFastbootCommand(command: String): FastbootReply {
        throw UnsupportedOperationException("Fastboot commands cannot be executed locally via Shizuku.")
    }

    override suspend fun flashFastbootImage(partition: String, stream: InputStream, size: Long): String {
        throw UnsupportedOperationException("Fastboot commands cannot be executed locally via Shizuku.")
    }

    override fun isAvailable(): Boolean {
        return try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) {
            false
        }
    }

    private fun currentConnectionState(): ConnectionState =
        if (isAvailable()) ConnectionState.LocalConnected else ConnectionState.Disconnected

    /** False when Shizuku couldn't be asked: it isn't running, hasn't reached 80bee yet, or is too old. */
    fun requestPermission(requestCode: Int): Boolean {
        return try {
            if (!Shizuku.pingBinder() || Shizuku.isPreV11() || Shizuku.getVersion() < 11) return false
            Shizuku.requestPermission(requestCode)
            true
        } catch (e: Exception) {
            Log.e("ShizukuConnectionManager", "Failed to request Shizuku permission", e)
            false
        }
    }

    fun startListening() {
        if (listenersRegistered) return
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
            listenersRegistered = true
        } catch (e: Exception) {
            Log.w("ShizukuConnectionManager", "Failed to register Shizuku listeners", e)
        }
        refresh()
    }

    fun close() {
        if (!listenersRegistered) return
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        } catch (e: Exception) {
            Log.w("ShizukuConnectionManager", "Failed to unregister Shizuku listeners", e)
        } finally {
            listenersRegistered = false
        }
    }

    fun refresh() {
        val available = isAvailable()
        _isAvailableFlow.value = available
        _connectionState.value = if (available) ConnectionState.LocalConnected else ConnectionState.Disconnected
    }
}