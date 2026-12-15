package com.eightbee.app.features

import com.eightbee.app.connection.AdbService
import com.eightbee.app.connection.WirelessAdbException
import com.eightbee.app.connection.WirelessAdbException.Reason
import com.eightbee.app.connection.WirelessConnectionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

sealed interface WirelessStep {
    data object Idle : WirelessStep
    /** Showing [qr] until the target scans it and starts its pairing service. */
    data class WaitingForScan(val qr: QrPairing) : WirelessStep
    /** Nobody scanned the QR code in time. */
    data object ScanTimedOut : WirelessStep
    data object Pairing : WirelessStep
    data object FindingPort : WirelessStep
    data object Connecting : WirelessStep
    /** Discovery couldn't find the connect port, so the user types it in. */
    data class NeedsConnectPort(val host: String) : WirelessStep
}

data class WirelessUiState(
    val step: WirelessStep = WirelessStep.Idle,
    val error: Reason? = null,
    val lastTarget: WirelessTarget? = null
) {
    val isBusy: Boolean
        get() = step is WirelessStep.WaitingForScan || step == WirelessStep.Pairing ||
            step == WirelessStep.FindingPort || step == WirelessStep.Connecting
}

/**
 * Pairs with and connects to another phone over Wireless debugging, then hands the connection to
 * [onConnected]. Remembers the target so [reconnect] can skip pairing next time.
 */
class WirelessController(
    private val scope: CoroutineScope,
    private val manager: WirelessConnectionManager,
    private val store: WirelessTargetStore,
    private val findConnectPort: suspend (host: String, timeoutMs: Long) -> Int?,
    private val findPairingService: suspend (name: String, timeoutMs: Long) -> AdbService?,
    private val onConnected: () -> Unit
) {
    private val _state = MutableStateFlow(WirelessUiState(lastTarget = store.load()))
    val state: StateFlow<WirelessUiState> = _state.asStateFlow()

    private var job: Job? = null

    /** Shows a fresh QR code, waits for the target to scan it, then pairs and connects. */
    fun pairWithQr(qr: QrPairing = QrPairing.random()) = launchStep {
        setStep(WirelessStep.WaitingForScan(qr))
        val service = findPairingService(qr.serviceName, QR_SCAN_TIMEOUT_MS)
        if (service == null) setStep(WirelessStep.ScanTimedOut)
        else pairAndConnect(service.hosts.first(), service.port, qr.password)
    }

    /** Pairs using the code from the target's "Pair device with pairing code" dialog, then connects. */
    fun pair(host: String, pairingPort: Int, code: String) = launchStep { pairAndConnect(host, pairingPort, code) }

    /** Connects with the port the user typed after discovery came up empty. */
    fun connect(host: String, port: Int) = launchStep { connectTo(host, port) }

    fun reconnect() {
        val target = _state.value.lastTarget ?: return
        launchStep {
            setStep(WirelessStep.Connecting)
            // The port changes each time Wireless debugging is switched on, so look it up first.
            val port = findConnectPort(target.host, RECONNECT_DISCOVERY_MS) ?: target.port
            connectTo(target.host, port)
        }
    }

    /** Backs out of any step. A connect that is already underway is torn down. */
    fun cancel() {
        val wasConnecting = _state.value.step == WirelessStep.Connecting
        job?.cancel()
        _state.update { it.copy(step = WirelessStep.Idle, error = null) }
        if (wasConnecting) scope.launch { manager.disconnect() }
    }

    private suspend fun pairAndConnect(host: String, pairingPort: Int, secret: String) {
        setStep(WirelessStep.Pairing)
        manager.pair(host, pairingPort, secret)
        setStep(WirelessStep.FindingPort)
        val port = findConnectPort(host, PAIR_DISCOVERY_MS)
        if (port == null) setStep(WirelessStep.NeedsConnectPort(host)) else connectTo(host, port)
    }

    private suspend fun connectTo(host: String, port: Int) {
        setStep(WirelessStep.Connecting)
        try {
            manager.connect(host, port)
        } catch (e: WirelessAdbException) {
            // A wrong or stale port looks like any other unreachable target, so offer to type it in.
            if (e.reason == Reason.CONNECT_FAILED || e.reason == Reason.TIMED_OUT) {
                _state.update { it.copy(step = WirelessStep.NeedsConnectPort(host), error = e.reason) }
                return
            }
            throw e
        }
        val model = try {
            manager.runShellCommand("getprop ro.product.model").trim()
        } catch (_: IOException) {
            null
        }
        val target = WirelessTarget(host, port, model?.takeIf { it.isNotEmpty() } ?: host)
        store.save(target)
        _state.value = WirelessUiState(lastTarget = target)
        onConnected()
    }

    private fun setStep(step: WirelessStep) = _state.update { it.copy(step = step) }

    private fun launchStep(block: suspend () -> Unit) {
        if (job?.isActive == true) return
        _state.update { it.copy(error = null) }
        job = scope.launch {
            try {
                block()
            } catch (e: WirelessAdbException) {
                _state.update { it.copy(step = WirelessStep.Idle, error = e.reason) }
            }
        }
    }

    private companion object {
        const val PAIR_DISCOVERY_MS = 8_000L
        const val RECONNECT_DISCOVERY_MS = 3_000L
        const val QR_SCAN_TIMEOUT_MS = 60_000L
    }
}
