package com.eightbee.app

import com.eightbee.app.connection.AdbStreamPort
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.connection.ConnectionState
import com.eightbee.app.connection.FastbootReply
import com.eightbee.app.connection.WirelessAdbClient
import com.eightbee.app.features.CommandRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.InputStream
import java.io.OutputStream
import java.util.ArrayDeque

internal class FakeConnectionManager(
    var fastbootReply: FastbootReply = FastbootReply(status = "OKAY", message = "done"),
    var shellResponder: (String) -> String = { "" },
    var shellWithInputResponder: (String, ByteArray) -> String = { _, _ -> "" },
    var available: Boolean = true,
    initialConnectionState: ConnectionState = ConnectionState.AdbConnected,
    override val supportsFastboot: Boolean = true,
    override val isLocal: Boolean = false
) : ConnectionManager {
    override val isAvailableFlow: StateFlow<Boolean> = MutableStateFlow(true)
    override val connectionState: StateFlow<ConnectionState> = MutableStateFlow(initialConnectionState)

    /** What [pullFile] gets for a path. It can throw to stop partway. */
    var files: (String) -> ByteArray = { ByteArray(0) }
    var appLabels: Map<String, String> = emptyMap()
    val executedShellCommands = mutableListOf<String>()
    val executedShellInputCommands = mutableListOf<Pair<String, ByteArray>>()
    val executedFastbootCommands = mutableListOf<String>()

    override fun appLabel(packageName: String): String? = appLabels[packageName]

    override suspend fun runShellCommand(command: String): String {
        executedShellCommands.add(command)
        return shellResponder(command)
    }

    override suspend fun runShellCommandWithInput(command: String, input: InputStream): String {
        val bytes = input.readBytes()
        executedShellInputCommands.add(command to bytes)
        return shellWithInputResponder(command, bytes)
    }

    override suspend fun runShellCommandLive(command: String, onLineRead: (String) -> Unit) {}

    override suspend fun pushFile(
        input: InputStream,
        size: Long,
        remotePath: String,
        onProgress: ((Long, Long) -> Unit)?
    ) {}

    override suspend fun pullFile(
        remotePath: String,
        output: OutputStream,
        maxBytes: Long,
        onProgress: ((Long) -> Unit)?
    ) {
        val bytes = files(remotePath)
        output.write(bytes)
        onProgress?.invoke(bytes.size.toLong())
    }

    override suspend fun sendFastbootCommand(command: String): FastbootReply {
        executedFastbootCommands.add(command)
        return fastbootReply
    }

    override suspend fun flashFastbootImage(partition: String, stream: InputStream, size: Long): String = "Successfully flashed $partition!"

    override fun isAvailable(): Boolean = available
}

/** A runner whose jobs execute eagerly on the caller's thread, so tests can assert right after a call. */
internal fun eagerRunner(scope: CoroutineScope, conn: ConnectionManager) =
    CommandRunner(scope, connectionProvider = { conn }, dispatcher = Dispatchers.Unconfined)

internal class FakeAdbStream(chunks: List<String>) : AdbStreamPort {
    private val queue = ArrayDeque(chunks.map { it.toByteArray() })
    override var isClosed = false
    override fun read(): ByteArray? = queue.poll()
    override fun write(buffer: ByteArray, length: Int) = Unit
    override fun close() { isClosed = true }
}

internal class FakeWirelessClient : WirelessAdbClient {
    var pairError: Exception? = null
    var connectError: Exception? = null
    @Volatile var connected = false
    val openedDestinations = mutableListOf<String>()
    val pairs = mutableListOf<Triple<String, Int, String>>()
    val connects = mutableListOf<Pair<String, Int>>()
    var shellOutput = listOf("Pixel ", "9\n")

    override fun pair(host: String, port: Int, pairingCode: String) {
        pairs += Triple(host, port, pairingCode)
        pairError?.let { throw it }
    }

    override fun connect(host: String, port: Int) {
        connects += host to port
        connectError?.let { throw it }
        connected = true
    }

    override fun openStream(destination: String): AdbStreamPort {
        openedDestinations += destination
        return FakeAdbStream(shellOutput)
    }

    /** False models a target that vanished without closing the socket: pings never come back. */
    @Volatile var answersPing = true

    override fun ping() {
        if (!answersPing) Thread.sleep(60_000)
    }

    override val isConnected: Boolean get() = connected
    override fun disconnect() { connected = false }
}
