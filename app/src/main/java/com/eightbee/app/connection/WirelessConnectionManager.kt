package com.eightbee.app.connection

import android.content.Context
import android.os.Build
import android.util.Log
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.AdbStream
import kotlinx.coroutines.CancellationException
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
import java.io.File
import java.io.IOException
import java.io.InputStream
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
    private val watchIntervalMs: Long = 2_000,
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
            _isAvailableFlow.value = false
            _connectionState.value = ConnectionState.Connecting
            try {
                clientOrCreate().connect(host, port)
                _isAvailableFlow.value = true
                _connectionState.value = ConnectionState.AdbConnected
                logSink(false, TAG, "Connected to $host:$port")
                startWatching()
            } catch (e: Exception) {
                _connectionState.value = ConnectionState.Disconnected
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

    private fun markDisconnected() {
        _isAvailableFlow.value = false
        _connectionState.value = ConnectionState.Disconnected
    }

    private fun markDroppedIfConnected() {
        if (_connectionState.value == ConnectionState.AdbConnected) {
            logSink(true, TAG, "Wireless ADB connection dropped")
            markDisconnected()
        }
    }

    /**
     * libadb gives no close callback, so poll: adbd closing the socket (Wireless debugging turned off,
     * or the target's Wi-Fi changed) shows up as [WirelessAdbClient.isConnected] going false.
     */
    private fun startWatching() {
        watchJob = watchScope.launch {
            while (client?.isConnected == true) delay(watchIntervalMs)
            lifecycleMutex.withLock { if (client?.isConnected != true) markDroppedIfConnected() }
        }
    }

    /** Returns the live client, or flags the drop (e.g. the target left Wi-Fi) and throws. */
    private fun requireConnectedClient(): WirelessAdbClient {
        val current = client
        if (current != null && current.isConnected) return current
        markDroppedIfConnected()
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
        destination: File,
        maxBytes: Long,
        onProgress: ((Long) -> Unit)?
    ) = adbOps.pullFile(remotePath, destination, maxBytes, onProgress)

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

    override fun connect(host: String, port: Int) {
        manager.connect(host, port)
        if (!manager.isConnected) {
            throw WirelessAdbException(WirelessAdbException.Reason.CONNECT_FAILED)
        }
    }

    override fun openStream(destination: String): AdbStreamPort =
        LibadbStreamPort(manager.openStream(destination))

    override val isConnected: Boolean get() = manager.isConnected

    // Never manager.close(): it destroys the private key, which OTG shares.
    override fun disconnect() = manager.disconnect()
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
