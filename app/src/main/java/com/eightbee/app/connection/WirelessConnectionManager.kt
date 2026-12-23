package com.eightbee.app.connection

import android.content.Context
import android.os.Build
import android.util.Log
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbConnection
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.AdbStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyPair
import java.security.PrivateKey
import java.security.cert.Certificate
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Why a wireless pair or connect attempt failed; the UI maps each reason to a message. */
class WirelessAdbException(val reason: Reason, cause: Throwable? = null) :
    IOException("Wireless ADB: $reason${cause?.message?.let { " ($it)" } ?: ""}", cause) {
    enum class Reason { NO_KEY, PAIRING_FAILED, PAIRING_REQUIRED, TIMED_OUT, CONNECT_FAILED, NOT_CONNECTED }
}

/** The calls this backend needs from an ADB library, so state handling is testable without sockets. */
internal interface WirelessAdbClient {
    fun pair(host: String, port: Int, pairingCode: String)
    fun connect(host: String, port: Int)
    fun openStream(destination: String): AdbStreamPort
    /** One round trip to the target; blocks until it answers, throws if it can't. */
    fun ping()
    val isConnected: Boolean
    fun disconnect()
}

/**
 * Controls another phone over Android 11+ Wireless debugging: [pair] once with the code from the
 * target's pairing dialog, then [connect] to its Wireless debugging IP:port.
 */
class WirelessConnectionManager internal constructor(
    private val keyPairProvider: () -> KeyPair?,
    private val clientFactory: (KeyPair) -> WirelessAdbClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val watchIntervalMs: Long = 3_000,
    private val pingTimeoutMs: Long = 6_000,
    private val logSink: (isError: Boolean, tag: String, message: String) -> Unit = { isError, tag, message ->
        if (isError) Log.e(tag, message) else Log.d(tag, message)
    }
) : ConnectionManager {

    constructor(context: Context) : this(
        keyPairProvider = { loadOrGenerateAdbCrypto(context.filesDir) { Log.e(TAG, it) }?.keyPair },
        clientFactory = ::LibadbWirelessClient
    )

    private companion object {
        const val TAG = "WirelessConnection"
    }

    private val _isAvailableFlow = MutableStateFlow(false)
    override val isAvailableFlow: StateFlow<Boolean> = _isAvailableFlow.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    override val isLocal: Boolean = false
    override val supportsFastboot: Boolean = false

    private val lifecycleMutex = Mutex()
    @Volatile private var client: WirelessAdbClient? = null
    /**
     * Bumped on each successful connect, so a drop noticed on an older connection can't tear down a newer one.
     * Read and written under [stateLock] together with the AdbConnected state.
     */
    @Volatile private var connectGeneration = 0
    private val stateLock = Any()
    private val watchScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var watchJob: Job? = null

    private val adbOps = AdbStreamOps(
        transportLabel = "wireless ADB",
        tag = TAG,
        ioDispatcher = ioDispatcher,
        logSink = logSink,
        requireConnected = { requireConnectedClient() },
        openStream = { destination -> requireConnectedClient().openStream(destination) }
    )

    private fun clientOrCreate(): WirelessAdbClient =
        client ?: clientFactory(
            keyPairProvider() ?: throw WirelessAdbException(WirelessAdbException.Reason.NO_KEY)
        ).also { client = it }

    /** Pairs with the target's "Pair device" dialog. Pairing alone does not connect. */
    suspend fun pair(host: String, port: Int, pairingCode: String): Unit = withContext(ioDispatcher) {
        lifecycleMutex.withLock {
            try {
                clientOrCreate().pair(host, port, pairingCode)
                logSink(false, TAG, "Paired with $host:$port")
            } catch (e: CancellationException) {
                throw e
            } catch (e: WirelessAdbException) {
                throw e
            } catch (e: Exception) {
                logSink(true, TAG, "Pairing with $host:$port failed: ${e.message}")
                throw WirelessAdbException(WirelessAdbException.Reason.PAIRING_FAILED, e)
            }
        }
    }

    /** Connects to the target's Wireless debugging IP:port; the target must already trust our key. */
    suspend fun connect(host: String, port: Int): Unit = withContext(ioDispatcher) {
        lifecycleMutex.withLock {
            watchJob?.cancel()
            client?.let { runCatching { it.disconnect() } }
            markConnecting()
            try {
                clientOrCreate().connect(host, port)
                val generation = markConnected()
                logSink(false, TAG, "Connected to $host:$port")
                startWatching(generation)
            } catch (e: Exception) {
                markDisconnected()
                if (e is CancellationException) {
                    client?.let { runCatching { it.disconnect() } }
                    throw e
                }
                logSink(true, TAG, "Connection to $host:$port failed: ${e.message}")
                throw when (e) {
                    is WirelessAdbException -> e
                    is AdbPairingRequiredException ->
                        WirelessAdbException(WirelessAdbException.Reason.PAIRING_REQUIRED, e)
                    is InterruptedException -> WirelessAdbException(WirelessAdbException.Reason.TIMED_OUT, e)
                    else -> WirelessAdbException(WirelessAdbException.Reason.CONNECT_FAILED, e)
                }
            }
        }
    }

    suspend fun disconnect(): Unit = withContext(ioDispatcher) {
        lifecycleMutex.withLock {
            watchJob?.cancel()
            markDisconnected()
            client?.let { runCatching { it.disconnect() } }
        }
    }

    /** Teardown for ViewModel.onCleared, which can't suspend. The socket closes on a background thread. */
    fun close() {
        watchScope.cancel()
        markDisconnected()
        val current = client ?: return
        client = null
        thread(name = "wireless-adb-close") { runCatching { current.disconnect() } }
    }

    // Every connection-state write goes through [stateLock]; the lock is reentrant, so callers may already hold it.

    /** Under the lock, a drop already past its check finishes before the new attempt starts. */
    private fun markConnecting() = synchronized(stateLock) {
        _isAvailableFlow.value = false
        _connectionState.value = ConnectionState.Connecting
    }

    /** Returns the new [connectGeneration]. */
    private fun markConnected(): Int = synchronized(stateLock) {
        _isAvailableFlow.value = true
        _connectionState.value = ConnectionState.AdbConnected
        ++connectGeneration
    }

    private fun markDisconnected() = synchronized(stateLock) {
        _isAvailableFlow.value = false
        _connectionState.value = ConnectionState.Disconnected
    }

    /** [generation] is [connectGeneration] as the caller saw it before it found the connection dead. */
    private fun markDroppedIfConnected(generation: Int) = synchronized(stateLock) {
        if (generation == connectGeneration && _connectionState.value == ConnectionState.AdbConnected) {
            logSink(true, TAG, "Wireless ADB connection dropped")
            markDisconnected()
            // Closing our end also ends commands still waiting on a target that vanished.
            client?.let { runCatching { it.disconnect() } }
        }
    }

    /**
     * libadb gives no close callback, so poll. adbd closing the socket (Wireless debugging turned off)
     * shows up as [WirelessAdbClient.isConnected] going false. A target that vanished without closing it
     * (rebooted, left Wi-Fi) leaves the socket looking open, so each round also pings it.
     */
    private fun startWatching(generation: Int) {
        watchJob = watchScope.launch {
            while (true) {
                delay(watchIntervalMs)
                val current = client ?: return@launch
                if (!current.isConnected || !answersPing(current)) break
            }
            lifecycleMutex.withLock { markDroppedIfConnected(generation) }
        }
    }

    /** On its own thread: a ping to a vanished target can block on libadb locks that ignore interrupts. */
    private suspend fun answersPing(current: WirelessAdbClient): Boolean {
        val answered = CompletableDeferred<Boolean>()
        val worker = thread(isDaemon = true, name = "wireless-adb-ping") {
            answered.complete(runCatching { current.ping() }.isSuccess)
        }
        try {
            return withTimeoutOrNull(pingTimeoutMs) { answered.await() } ?: false
        } finally {
            // Timed out or the watcher was cancelled: don't leave the thread waiting on the target.
            if (!answered.isCompleted) worker.interrupt()
        }
    }

    /** Returns the live client, or flags the drop (e.g. the target left Wi-Fi) and throws. */
    private fun requireConnectedClient(): WirelessAdbClient {
        val generation = connectGeneration
        val current = client
        if (current != null && current.isConnected) return current
        markDroppedIfConnected(generation)
        throw WirelessAdbException(WirelessAdbException.Reason.NOT_CONNECTED)
    }

    override suspend fun runShellCommand(command: String): String =
        adbOps.runShellCommand(command)

    override suspend fun runShellCommandWithInput(command: String, input: InputStream): String =
        adbOps.runShellCommandWithInput(command, input)

    override suspend fun runShellCommandLive(command: String, onLineRead: (String) -> Unit) =
        adbOps.runShellCommandLive(command, onLineRead)

    override suspend fun pushFile(
        input: InputStream,
        size: Long,
        remotePath: String,
        onProgress: ((Long, Long) -> Unit)?
    ) = adbOps.pushFile(input, size, remotePath, onProgress)

    override suspend fun pullFile(
        remotePath: String,
        output: OutputStream,
        maxBytes: Long,
        onProgress: ((Long) -> Unit)?
    ) = adbOps.pullFile(remotePath, output, maxBytes, onProgress)

    override suspend fun sendFastbootCommand(command: String): FastbootReply =
        throw UnsupportedOperationException("Fastboot is not available over wireless debugging.")

    override suspend fun flashFastbootImage(partition: String, stream: InputStream, size: Long): String =
        throw UnsupportedOperationException("Fastboot is not available over wireless debugging.")

    override fun isAvailable(): Boolean = client?.isConnected == true
}

/** libadb-android backed client. Uses the shared RSA key wrapped in a self-signed TLS certificate. */
private class LibadbWirelessClient(keyPair: KeyPair) : WirelessAdbClient {
    private val manager = object : AbsAdbConnectionManager() {
        private val certificate: Certificate = selfSignedAdbCertificate(keyPair)
        override fun getPrivateKey(): PrivateKey = keyPair.private
        override fun getCertificate(): Certificate = certificate
        override fun getDeviceName(): String = "80bee"
    }.apply {
        // Targets with Wireless debugging are Android 11+, which speaks the TLS-capable protocol.
        api = Build.VERSION_CODES.R
        setTimeout(15, TimeUnit.SECONDS)
        isThrowOnUnauthorised = true
    }

    override fun pair(host: String, port: Int, pairingCode: String) {
        manager.pair(host, port, pairingCode)
    }

    /**
     * Held so [ping], [isConnected] and [disconnect] skip the manager's lock: openStream waits for the
     * target's reply while holding it, so a command sent to a target that vanished holds it forever.
     */
    @Volatile private var connection: AdbConnection? = null

    override fun connect(host: String, port: Int) {
        manager.connect(host, port)
        if (!manager.isConnected) {
            throw WirelessAdbException(WirelessAdbException.Reason.CONNECT_FAILED)
        }
        connection = manager.adbConnection
    }

    override fun openStream(destination: String): AdbStreamPort =
        LibadbStreamPort(manager.openStream(destination))

    override fun ping() {
        (connection ?: throw IOException("Not connected")).open("shell:true").close()
    }

    // Same test as manager.isConnected, without its lock.
    override val isConnected: Boolean
        get() = connection?.let { it.isConnected && it.isConnectionEstablished } == true

    // Closing the socket first wakes any command stuck holding the manager's lock, so disconnect can't hang.
    // Never manager.close(): it destroys the private key, which OTG shares.
    override fun disconnect() {
        connection?.let { runCatching { it.close() } }
        connection = null
        manager.disconnect()
    }
}

private class LibadbStreamPort(private val stream: AdbStream) : AdbStreamPort {
    private val readBuffer = ByteArray(16 * 1024)

    override fun read(): ByteArray? {
        while (true) {
            val count = try {
                stream.read(readBuffer, 0, readBuffer.size)
            } catch (e: IOException) {
                if (e.message?.startsWith("Stream closed") == true) return null else throw e
            }
            if (count < 0) return null
            if (count > 0) return readBuffer.copyOf(count)
        }
    }

    override fun write(buffer: ByteArray, length: Int) {
        stream.write(buffer, 0, length)
        stream.flush()
    }

    override val isClosed: Boolean get() = stream.isClosed

    override fun close() = stream.close()
}
