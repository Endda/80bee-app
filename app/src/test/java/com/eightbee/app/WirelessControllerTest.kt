package com.eightbee.app

import io.github.muntashirakon.adb.AdbPairingRequiredException
import com.eightbee.app.connection.WirelessAdbException.Reason
import com.eightbee.app.connection.WirelessConnectionManager
import com.eightbee.app.features.WirelessController
import com.eightbee.app.features.WirelessStep
import com.eightbee.app.features.WirelessTarget
import com.eightbee.app.features.WirelessTargetStore
import com.eightbee.app.features.isPairingCode
import com.eightbee.app.features.parseHostPort
import com.eightbee.app.features.parsePort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.KeyPair
import java.security.KeyPairGenerator

class WirelessControllerTest {

    private class MemoryStore(var target: WirelessTarget? = null) : WirelessTargetStore {
        override fun load() = target
        override fun save(target: WirelessTarget) { this.target = target }
    }

    private val client = FakeWirelessClient()
    private val store = MemoryStore()
    private var connectedCalls = 0
    private val lookups = mutableListOf<String>()

    private fun controller(discoveredPort: Int?): WirelessController {
        val manager = WirelessConnectionManager(
            keyPairProvider = { keyPair },
            clientFactory = { client },
            ioDispatcher = Dispatchers.Unconfined,
            watchIntervalMs = 60_000,
            logSink = { _, _, _ -> }
        )
        return WirelessController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            manager = manager,
            store = store,
            findConnectPort = { host, _ -> lookups += host; discoveredPort },
            onConnected = { connectedCalls++ }
        )
    }

    @Test
    fun pair_findsConnectPortConnectsAndRemembersTarget() {
        val controller = controller(discoveredPort = 37123)

        controller.pair("192.168.1.20", 41000, "123456")

        assertEquals(listOf(Triple("192.168.1.20", 41000, "123456")), client.pairs)
        assertEquals(listOf("192.168.1.20" to 37123), client.connects)
        assertEquals(1, connectedCalls)
        val expected = WirelessTarget("192.168.1.20", 37123, "Pixel 9")
        assertEquals(expected, store.target)
        assertEquals(expected, controller.state.value.lastTarget)
        assertEquals(WirelessStep.Idle, controller.state.value.step)
        assertNull(controller.state.value.error)
    }

    @Test
    fun pair_withoutDiscoveredPort_asksForItThenConnects() {
        val controller = controller(discoveredPort = null)

        controller.pair("192.168.1.20", 41000, "123456")

        assertEquals(WirelessStep.NeedsConnectPort("192.168.1.20"), controller.state.value.step)
        assertTrue(client.connects.isEmpty())

        controller.connect("192.168.1.20", 40001)

        assertEquals(listOf("192.168.1.20" to 40001), client.connects)
        assertEquals(1, connectedCalls)
    }

    @Test
    fun pairFailure_showsErrorAndDoesNotConnect() {
        client.pairError = IllegalStateException("bad code")
        val controller = controller(discoveredPort = 37123)

        controller.pair("192.168.1.20", 41000, "000000")

        assertEquals(WirelessStep.Idle, controller.state.value.step)
        assertEquals(Reason.PAIRING_FAILED, controller.state.value.error)
        assertTrue(client.connects.isEmpty())
        assertEquals(0, connectedCalls)
    }

    @Test
    fun reconnect_prefersDiscoveredPortOverSavedOne() {
        store.target = WirelessTarget("10.0.0.5", 30000, "Galaxy")
        controller(discoveredPort = 41999).reconnect()

        assertEquals(listOf("10.0.0.5"), lookups)
        assertEquals(listOf("10.0.0.5" to 41999), client.connects)
        assertEquals(1, connectedCalls)
    }

    @Test
    fun reconnect_fallsBackToSavedPort() {
        store.target = WirelessTarget("10.0.0.5", 30000, "Galaxy")
        controller(discoveredPort = null).reconnect()

        assertEquals(listOf("10.0.0.5" to 30000), client.connects)
        assertEquals(1, connectedCalls)
    }

    @Test
    fun unreachableTarget_offersToEnterThePort() {
        store.target = WirelessTarget("10.0.0.5", 30000, "Galaxy")
        client.connectError = IOException("refused")
        val controller = controller(discoveredPort = null)

        controller.reconnect()

        assertEquals(WirelessStep.NeedsConnectPort("10.0.0.5"), controller.state.value.step)
        assertEquals(Reason.CONNECT_FAILED, controller.state.value.error)
        assertEquals(0, connectedCalls)
    }

    @Test
    fun untrustedKey_asksToPairAgain() {
        store.target = WirelessTarget("10.0.0.5", 30000, "Galaxy")
        client.connectError = AdbPairingRequiredException("not paired")
        val controller = controller(discoveredPort = null)

        controller.reconnect()

        assertEquals(WirelessStep.Idle, controller.state.value.step)
        assertEquals(Reason.PAIRING_REQUIRED, controller.state.value.error)
    }

    @Test
    fun cancel_returnsToIdleAndClearsError() {
        client.pairError = IllegalStateException("bad code")
        val controller = controller(discoveredPort = null)
        controller.pair("192.168.1.20", 41000, "000000")

        controller.cancel()

        assertEquals(WirelessStep.Idle, controller.state.value.step)
        assertNull(controller.state.value.error)
    }

    @Test
    fun inputParsing() {
        assertEquals("192.168.1.20" to 37123, parseHostPort(" 192.168.1.20:37123 "))
        assertEquals("pixel.lan" to 5555, parseHostPort("pixel.lan:5555"))
        assertNull(parseHostPort("192.168.1.20"))
        assertNull(parseHostPort(":5555"))
        assertNull(parseHostPort("192.168.1.20:70000"))
        assertNull(parseHostPort("fe80::1:5555"))
        assertEquals(37123, parsePort("37123"))
        assertNull(parsePort("0"))
        assertTrue(isPairingCode("012345"))
        assertFalse(isPairingCode("12345"))
        assertFalse(isPairingCode("12345a"))
    }

    private companion object {
        val keyPair: KeyPair by lazy {
            KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
        }
    }
}
