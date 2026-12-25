package com.eightbee.app

import com.eightbee.app.connection.ConnectionState
import com.eightbee.app.connection.WirelessAdbClient
import com.eightbee.app.connection.WirelessAdbException
import com.eightbee.app.connection.WirelessAdbException.Reason
import com.eightbee.app.connection.WirelessConnectionManager
import com.eightbee.app.connection.loadOrGenerateAdbCrypto
import com.eightbee.app.connection.selfSignedAdbCertificate
import io.github.muntashirakon.adb.AdbPairingRequiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.KeyPair
import java.security.KeyPairGenerator

class WirelessConnectionManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val keyPair: KeyPair by lazy {
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
    }

    private fun manager(
        client: FakeWirelessClient,
        key: KeyPair? = keyPair,
        watchIntervalMs: Long = 60_000,
        pingTimeoutMs: Long = 60_000
    ) = WirelessConnectionManager(
        keyPairProvider = { key },
        clientFactory = { client },
        ioDispatcher = Dispatchers.Unconfined,
        watchIntervalMs = watchIntervalMs,
        pingTimeoutMs = pingTimeoutMs,
        logSink = { _, _, _ -> }
    )

    private fun assertReason(expected: Reason, block: suspend () -> Unit) = runBlocking {
        try {
            block()
            fail("Expected WirelessAdbException($expected)")
        } catch (e: WirelessAdbException) {
            assertEquals(expected, e.reason)
        }
    }

    @Test
    fun connectSuccess_reportsAdbConnectedAndRunsShell() = runBlocking {
        val client = FakeWirelessClient()
        val manager = manager(client)

        manager.connect("192.168.1.20", 37000)

        assertEquals(ConnectionState.AdbConnected, manager.connectionState.value)
        assertTrue(manager.isAvailableFlow.value)
        assertFalse(manager.isLocal)
        assertFalse(manager.supportsFastboot)
        assertEquals("Pixel 9", manager.runShellCommand("getprop ro.product.model"))
        assertEquals(listOf("shell:getprop ro.product.model"), client.openedDestinations)
    }

    @Test
    fun connectFailures_mapToReasonsAndLeaveDisconnected() {
        val cases = listOf(
            AdbPairingRequiredException("not paired") to Reason.PAIRING_REQUIRED,
            InterruptedException("timeout") to Reason.TIMED_OUT,
            java.io.IOException("refused") to Reason.CONNECT_FAILED
        )
        for ((error, reason) in cases) {
            val client = FakeWirelessClient().apply { connectError = error }
            val manager = manager(client)
            assertReason(reason) { manager.connect("10.0.0.2", 5555) }
            assertEquals(ConnectionState.Disconnected, manager.connectionState.value)
            assertFalse(manager.isAvailableFlow.value)
        }
    }

    @Test
    fun pairFailure_mapsToPairingFailed() {
        val client = FakeWirelessClient().apply { pairError = IllegalStateException("bad code") }
        assertReason(Reason.PAIRING_FAILED) { manager(client).pair("10.0.0.2", 41000, "123456") }
    }

    @Test
    fun missingKey_mapsToNoKey() {
        assertReason(Reason.NO_KEY) { manager(FakeWirelessClient(), key = null).connect("10.0.0.2", 5555) }
    }

    @Test
    fun droppedConnection_flagsDisconnectedOnNextCommand() = runBlocking {
        val client = FakeWirelessClient()
        val manager = manager(client)
        manager.connect("10.0.0.2", 5555)

        client.connected = false // e.g. the target left Wi-Fi

        assertReason(Reason.NOT_CONNECTED) { manager.runShellCommand("id") }
        assertEquals(ConnectionState.Disconnected, manager.connectionState.value)
        assertFalse(manager.isAvailableFlow.value)
    }

    @Test
    fun droppedConnection_isNoticedWithoutACommand() = runBlocking {
        val client = FakeWirelessClient()
        val manager = manager(client, watchIntervalMs = 10)
        manager.connect("10.0.0.2", 5555)

        client.connected = false // adbd closed the socket

        withTimeout(2_000) { manager.connectionState.first { it == ConnectionState.Disconnected } }
        assertFalse(manager.isAvailableFlow.value)
    }

    @Test
    fun silentTarget_isDroppedWhenPingTimesOut() = runBlocking {
        val client = FakeWirelessClient()
        val manager = manager(client, watchIntervalMs = 10, pingTimeoutMs = 50)
        manager.connect("10.0.0.2", 5555)

        client.answersPing = false // e.g. the target rebooted; our socket still looks open

        withTimeout(2_000) { manager.connectionState.first { it == ConnectionState.Disconnected } }
        assertFalse(manager.isAvailableFlow.value)
        // The socket is closed so stuck commands end, but only just after the state changes.
        withTimeout(2_000) { while (client.connected) delay(10) }
    }

    @Test
    fun disconnect_resetsState() = runBlocking {
        val client = FakeWirelessClient()
        val manager = manager(client)
        manager.connect("10.0.0.2", 5555)

        manager.disconnect()

        assertEquals(ConnectionState.Disconnected, manager.connectionState.value)
        assertFalse(client.connected)
        assertFalse(manager.isAvailable())
    }

    @Test
    fun selfSignedCertificate_carriesOurPublicKeyAndVerifies() {
        val certificate = selfSignedAdbCertificate(keyPair)

        assertArrayEquals(keyPair.public.encoded, certificate.publicKey.encoded)
        certificate.verify(keyPair.public)
        certificate.checkValidity()
    }

    @Test
    fun adbKey_isGeneratedOnceAndReloaded() {
        val dir = tempFolder.newFolder()
        val first = loadOrGenerateAdbCrypto(dir) { fail(it) }!!
        val second = loadOrGenerateAdbCrypto(dir) { fail(it) }!!

        assertArrayEquals(first.keyPair.public.encoded, second.keyPair.public.encoded)
    }
}
