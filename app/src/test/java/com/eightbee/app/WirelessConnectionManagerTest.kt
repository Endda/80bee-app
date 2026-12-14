package com.eightbee.app

import com.eightbee.app.connection.AdbStreamPort
import com.eightbee.app.connection.ConnectionState
import com.eightbee.app.connection.WirelessAdbClient
import com.eightbee.app.connection.WirelessAdbException
import com.eightbee.app.connection.WirelessAdbException.Reason
import com.eightbee.app.connection.WirelessConnectionManager
import com.eightbee.app.connection.loadOrGenerateAdbCrypto
import com.eightbee.app.connection.selfSignedAdbCertificate
import io.github.muntashirakon.adb.AdbPairingRequiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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
import java.util.ArrayDeque

class WirelessConnectionManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeStream(chunks: List<String>) : AdbStreamPort {
        private val queue = ArrayDeque(chunks.map { it.toByteArray() })
        override var isClosed = false
        override fun read(): ByteArray? = queue.poll()
        override fun write(buffer: ByteArray, length: Int) = Unit
        override fun close() { isClosed = true }
    }

    private class FakeClient : WirelessAdbClient {
        var pairError: Exception? = null
        var connectError: Exception? = null
        var connected = false
        val openedDestinations = mutableListOf<String>()
        var shellOutput = listOf("Pixel ", "9\n")

        override fun pair(host: String, port: Int, pairingCode: String) {
            pairError?.let { throw it }
        }

        override fun connect(host: String, port: Int) {
            connectError?.let { throw it }
            connected = true
        }

        override fun openStream(destination: String): AdbStreamPort {
            openedDestinations += destination
            return FakeStream(shellOutput)
        }

        override val isConnected: Boolean get() = connected
        override fun disconnect() { connected = false }
    }

    private val keyPair: KeyPair by lazy {
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
    }

    private fun manager(client: FakeClient, key: KeyPair? = keyPair) = WirelessConnectionManager(
        keyPairProvider = { key },
        clientFactory = { client },
        ioDispatcher = Dispatchers.Unconfined,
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
        val client = FakeClient()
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
            val client = FakeClient().apply { connectError = error }
            val manager = manager(client)
            assertReason(reason) { manager.connect("10.0.0.2", 5555) }
            assertEquals(ConnectionState.Disconnected, manager.connectionState.value)
            assertFalse(manager.isAvailableFlow.value)
        }
    }

    @Test
    fun pairFailure_mapsToPairingFailed() {
        val client = FakeClient().apply { pairError = IllegalStateException("bad code") }
        assertReason(Reason.PAIRING_FAILED) { manager(client).pair("10.0.0.2", 41000, "123456") }
    }

    @Test
    fun missingKey_mapsToNoKey() {
        assertReason(Reason.NO_KEY) { manager(FakeClient(), key = null).connect("10.0.0.2", 5555) }
    }

    @Test
    fun droppedConnection_flagsDisconnectedOnNextCommand() = runBlocking {
        val client = FakeClient()
        val manager = manager(client)
        manager.connect("10.0.0.2", 5555)

        client.connected = false // e.g. the target left Wi-Fi

        assertReason(Reason.NOT_CONNECTED) { manager.runShellCommand("id") }
        assertEquals(ConnectionState.Disconnected, manager.connectionState.value)
        assertFalse(manager.isAvailableFlow.value)
    }

    @Test
    fun disconnect_resetsState() = runBlocking {
        val client = FakeClient()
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
