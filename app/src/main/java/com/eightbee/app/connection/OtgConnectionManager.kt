package com.eightbee.app.connection

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.util.Log
import com.cgutman.adblib.AdbConnection
import com.cgutman.adblib.AdbCrypto
import com.cgutman.adblib.AdbStream
import com.cgutman.adblib.UsbChannel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class OtgConnectionManager internal constructor(
    private val filesDirProvider: () -> File,
    private val hasUsbPermission: (UsbDevice) -> Boolean = { false },
    private val openUsbDevice: (UsbDevice) -> UsbDeviceConnection? = { null },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cryptoProvider: (() -> AdbCrypto?)? = null,
    private val logSink: (isError: Boolean, tag: String, message: String) -> Unit = { isError, tag, message ->
        if (isError) Log.e(tag, message) else Log.d(tag, message)
    },
    initialAdbConnection: AdbConnection? = null,
    initialFastbootClient: FastbootUsbClient? = null
) : ConnectionManager {

    constructor(
        context: Context,
        usbManager: UsbManager
    ) : this(
        filesDirProvider = { context.filesDir },
        hasUsbPermission = { usbManager.hasPermission(it) },
        openUsbDevice = { usbManager.openDevice(it) }
    )

    companion object {
        private const val TAG = "OtgConnectionManager"

        fun findInterfaces(device: UsbDevice): Pair<UsbInterface?, UsbInterface?> {
            var adbInterface: UsbInterface? = null
            var fastbootInterface: UsbInterface? = null
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == 255) {
                    if (intf.interfaceSubclass == 66 && intf.interfaceProtocol == 1) {
                        adbInterface = intf
                    } else if (intf.interfaceSubclass == 0x42 && intf.interfaceProtocol == 0x03) {
                        fastbootInterface = intf
                    }
                }
            }
            return adbInterface to fastbootInterface
        }

        fun isAdbOrFastbootDevice(device: UsbDevice): Boolean {
            val (adb, fastboot) = findInterfaces(device)
            return adb != null || fastboot != null
        }
    }

    private val _isAvailableFlow = MutableStateFlow(false)
    override val isAvailableFlow: StateFlow<Boolean> = _isAvailableFlow.asStateFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    override val isLocal: Boolean = false
    override val supportsFastboot: Boolean = true

    private val stateLock = Any()

    @Volatile private var connectedDevice: UsbDevice? = null
    @Volatile private var adbConnection: AdbConnection? = initialAdbConnection
    @Volatile private var fastbootClient: FastbootUsbClient? = initialFastbootClient
    @Volatile private var connectionJob: Job? = null
    @Volatile private var pendingDisconnectJob: Job? = null
    private val ioScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    // Load/generate the 2048-bit RSA ADB keypair off the main thread; connectDevice() awaits this.
    private val cryptoDeferred: Deferred<AdbCrypto?> = ioScope.async {
        cryptoProvider?.invoke() ?: loadOrGenerateAdbCrypto(filesDirProvider()) { logSink(true, TAG, it) }
    }

    fun setDevice(device: UsbDevice?): Boolean {
        logSink(false, TAG, "setDevice: $device")
        if (device == null) {
            disconnect()
            return false
        }

        val current = connectedDevice
        if (current != null &&
            isSameDevice(current, device) &&
            _connectionState.value != ConnectionState.Disconnected
        ) {
            logSink(false, TAG, "Device ${device.deviceName} is already active/connecting; skipping reconnect")
            return false
        }

        if (hasUsbPermission(device)) {
            logSink(false, TAG, "Permission already granted for ${device.deviceName}")
            if (current != null || adbConnection != null || fastbootClient != null) {
                pendingDisconnectJob = disconnect()
            }
            connectedDevice = device
            connectDevice()
            return true
        } else {
            logSink(false, TAG, "Waiting for permission for ${device.deviceName}")
            return false
        }
    }

    fun onDeviceDetached(device: UsbDevice): Boolean {
        val current = connectedDevice ?: return false
        if (!isSameDevice(current, device)) {
            logSink(false, TAG, "Ignoring detach for unrelated USB device ${device.deviceName}")
            return false
        }
        disconnect()
        return true
    }

    private fun isSameDevice(first: UsbDevice, second: UsbDevice): Boolean =
        first.deviceId == second.deviceId || first.deviceName == second.deviceName

    private fun clearConnectingDeviceIfCurrent(device: UsbDevice) {
        synchronized(stateLock) {
            if (connectedDevice == device) {
                connectedDevice = null
                _connectionState.value = ConnectionState.Disconnected
            }
        }
    }

    private inline fun commitConnectionIfCurrent(
        device: UsbDevice,
        active: Boolean,
        targetState: ConnectionState,
        assign: () -> Unit
    ): Boolean {
        synchronized(stateLock) {
            if (connectedDevice == device && active) {
                assign()
                _isAvailableFlow.value = true
                _connectionState.value = targetState
                return true
            }
        }
        return false
    }

    private fun connectDevice() {
        val device = connectedDevice ?: return
        logSink(false, TAG, "connectDevice: Starting connection process for ${device.deviceName}")
        logSink(false, TAG, "Device details: Vendor=${device.vendorId}, Product=${device.productId}, Class=${device.deviceClass}")
        logSink(false, TAG, "Configuration count: ${device.configurationCount}")

        val (adbInterface, fastbootInterface) = findInterfaces(device)

        if (adbInterface == null && fastbootInterface == null) {
            logSink(true, TAG, "Aborting: No ADB or Fastboot interface found")
            return
        }

        connectionJob?.cancel()
        _connectionState.value = ConnectionState.Connecting

        connectionJob = ioScope.launch {
            pendingDisconnectJob?.join()
            var openedConnection: UsbDeviceConnection? = null
            var pendingAdb: AdbConnection? = null
            var pendingFastboot: FastbootUsbClient? = null
            var committed = false
            try {
                val connection = openUsbDevice(device) ?: run {
                    logSink(true, TAG, "Failed to open USB device connection")
                    clearConnectingDeviceIfCurrent(device)
                    return@launch
                }
                openedConnection = connection

                if (device.configurationCount > 1) {
                    connection.setConfiguration(device.getConfiguration(0))
                }

                if (adbInterface != null) {
                    val crypto = cryptoDeferred.await() ?: run {
                        logSink(true, TAG, "AdbCrypto not initialized")
                        clearConnectingDeviceIfCurrent(device)
                        return@launch
                    }

                    val channel = UsbChannel(connection, adbInterface)
                    val newAdbConnection = AdbConnection.create(channel, crypto)
                    pendingAdb = newAdbConnection
                    newAdbConnection.connect()

                    committed = commitConnectionIfCurrent(device, isActive, ConnectionState.AdbConnected) {
                        adbConnection = newAdbConnection
                    }
                    if (committed) {
                        logSink(false, TAG, "ADB Connection successful for ${device.deviceName}")
                    }
                } else if (fastbootInterface != null) {
                    val client = FastbootUsbClient(fastbootInterface, connection)
                    pendingFastboot = client
                    committed = commitConnectionIfCurrent(device, isActive, ConnectionState.FastbootConnected) {
                        fastbootClient = client
                    }
                    if (committed) {
                        logSink(false, TAG, "Fastboot Connection successful for ${device.deviceName}")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logSink(true, TAG, "Connection failed for ${device.deviceName}: ${e.message}")
                // A superseded job can fail late, once its blocking connect() times out; leave the newer one alone.
                synchronized(stateLock) {
                    if (isActive && connectedDevice == device) disconnect()
                }
            } finally {
                if (!committed) {
                    when {
                        pendingAdb != null -> runCatching { pendingAdb.close() }
                        pendingFastboot != null -> runCatching { pendingFastboot.close() }
                        else -> runCatching { openedConnection?.close() }
                    }
                }
            }
        }
    }

    fun disconnect(): Job {
        val currentAdb: AdbConnection?
        val currentFb: FastbootUsbClient?
        synchronized(stateLock) {
            connectionJob?.cancel()
            connectionJob = null
            _isAvailableFlow.value = false
            _connectionState.value = ConnectionState.Disconnected

            currentAdb = adbConnection
            currentFb = fastbootClient

            adbConnection = null
            fastbootClient = null
            connectedDevice = null
        }

        return ioScope.launch(NonCancellable) {
            runCatching { currentAdb?.close() }
            runCatching { currentFb?.close() }
        }
    }

    fun close() {
        val cleanupJob = disconnect()
        ioScope.launch(NonCancellable) {
            cleanupJob.join()
            ioScope.cancel()
        }
    }

    private fun requireAdbConnection(): AdbConnection =
        adbConnection ?: throw IOException("ADB not connected.")

    private fun requireFastbootClient(disconnectedMessage: String): FastbootUsbClient =
        fastbootClient ?: throw IOException(disconnectedMessage)

    private val adbOps = AdbStreamOps(
        transportLabel = "OTG",
        tag = TAG,
        ioDispatcher = ioDispatcher,
        logSink = logSink,
        requireConnected = { requireAdbConnection() },
        openStream = { destination -> AdblibStreamPort(requireAdbConnection().open(destination)) }
    )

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
        withWrappedIoError(ioDispatcher, "Error executing Fastboot via OTG") {
            requireFastbootClient("No Fastboot OTG device connected or authorized.").sendCommand(command)
        }

    override suspend fun flashFastbootImage(partition: String, stream: InputStream, size: Long): String =
        withWrappedIoError(ioDispatcher, "Error flashing via OTG") {
            val client = requireFastbootClient("No Fastboot OTG device connected.")
            val result = client.flashImage(partition, stream, size)
            if (!result.startsWith("Successfully flashed")) {
                throw IOException(result)
            }
            result
        }

    override fun isAvailable(): Boolean {
        return adbConnection != null || fastbootClient != null
    }
}

/** Adapts an adblib stream; adblib signals end of stream by throwing "Stream closed" or interrupting. */
private class AdblibStreamPort(private val stream: AdbStream) : AdbStreamPort {
    override fun read(): ByteArray? = try {
        stream.read()
    } catch (_: InterruptedException) {
        null
    } catch (e: IOException) {
        if (e.message == "Stream closed") null else throw e
    }

    override fun write(buffer: ByteArray, length: Int) {
        stream.write(if (length == buffer.size) buffer else buffer.copyOfRange(0, length))
    }

    override val isClosed: Boolean get() = stream.isClosed

    override fun close() = stream.close()
}
