package com.eightbee.app.features

import android.content.Context
import androidx.core.content.edit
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

/** The phone we last connected to over Wireless debugging, for one-tap reconnect. */
data class WirelessTarget(val host: String, val port: Int, val name: String)

interface WirelessTargetStore {
    fun load(): WirelessTarget?
    fun save(target: WirelessTarget)
}

class PrefsWirelessTargetStore(context: Context) : WirelessTargetStore {
    private val prefs = context.getSharedPreferences("wireless_target", Context.MODE_PRIVATE)

    override fun load(): WirelessTarget? {
        val host = prefs.getString(KEY_HOST, null) ?: return null
        return WirelessTarget(host, prefs.getInt(KEY_PORT, 0), prefs.getString(KEY_NAME, null) ?: host)
    }

    override fun save(target: WirelessTarget) {
        prefs.edit {
            putString(KEY_HOST, target.host)
            putInt(KEY_PORT, target.port)
            putString(KEY_NAME, target.name)
        }
    }

    private companion object {
        const val KEY_HOST = "host"
        const val KEY_PORT = "port"
        const val KEY_NAME = "name"
    }
}

sealed interface WirelessStep {
    data object Idle : WirelessStep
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
        get() = step == WirelessStep.Pairing || step == WirelessStep.FindingPort || step == WirelessStep.Connecting
}

/** Parses "192.168.1.5:37123" as shown on the target's Wireless debugging screens. */
fun parseHostPort(text: String): Pair<String, Int>? {
    val trimmed = text.trim()
    val host = trimmed.substringBeforeLast(':', "")
    val port = parsePort(trimmed.substringAfterLast(':')) ?: return null
    if (host.isEmpty() || host.any { it.isWhitespace() || it == ':' || it == '/' }) return null
    return host to port
}

fun parsePort(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..65535 }

fun isPairingCode(text: String): Boolean = text.length == 6 && text.all { it in '0'..'9' }

/**
 * Pairs with and connects to another phone over Wireless debugging, then hands the connection to
 * [onConnected]. Remembers the target so [reconnect] can skip pairing next time.
 */
class WirelessController(
    private val scope: CoroutineScope,
    private val manager: WirelessConnectionManager,
    private val store: WirelessTargetStore,
    private val findConnectPort: suspend (host: String, timeoutMs: Long) -> Int?,
    private val onConnected: () -> Unit
) {
    private val _state = MutableStateFlow(WirelessUiState(lastTarget = store.load()))
    val state: StateFlow<WirelessUiState> = _state.asStateFlow()

    private var job: Job? = null

    /** Pairs using the code from the target's "Pair device with pairing code" dialog, then connects. */
    fun pair(host: String, pairingPort: Int, code: String) = launchStep {
        setStep(WirelessStep.Pairing)
        manager.pair(host, pairingPort, code)
        setStep(WirelessStep.FindingPort)
        val port = findConnectPort(host, PAIR_DISCOVERY_MS)
        if (port == null) setStep(WirelessStep.NeedsConnectPort(host)) else connectTo(host, port)
    }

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
    }
}
