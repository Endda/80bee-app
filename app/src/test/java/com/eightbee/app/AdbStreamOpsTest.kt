package com.eightbee.app

import com.eightbee.app.connection.AdbStreamOps
import com.eightbee.app.connection.AdbStreamPort
import com.eightbee.app.connection.MAX_SHELL_OUTPUT_BYTES
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch

class AdbStreamOpsTest {

    private fun ops(stream: AdbStreamPort, idleTimeoutMs: Long = 60_000) = AdbStreamOps(
        transportLabel = "test",
        tag = "test",
        ioDispatcher = Dispatchers.IO,
        logSink = { _, _, _ -> },
        requireConnected = {},
        idleTimeoutMs = idleTimeoutMs,
        openStream = { stream }
    )

    /** Never sends anything. Like the real ports, reports a normal end of stream once closed. */
    private class SilentStream : AdbStreamPort {
        val reading = CountDownLatch(1)
        private val closed = CountDownLatch(1)
        override fun read(): ByteArray? {
            reading.countDown()
            closed.await()
            return null
        }
        override fun write(buffer: ByteArray, length: Int) = Unit
        override val isClosed: Boolean get() = closed.count == 0L
        override fun close() = closed.countDown()
    }

    /** Prints nothing until [writes] chunks have arrived, each taking [writeMs]. */
    private class SlowUploadStream(writes: Int, private val writeMs: Long) : AdbStreamPort {
        private val uploaded = CountDownLatch(writes)
        private var replied = false
        override fun read(): ByteArray? {
            uploaded.await()
            return if (replied) null else "Success".toByteArray().also { replied = true }
        }
        override fun write(buffer: ByteArray, length: Int) {
            Thread.sleep(writeMs)
            uploaded.countDown()
        }
        @Volatile override var isClosed = false
        override fun close() {
            isClosed = true
            while (uploaded.count > 0) uploaded.countDown()
        }
    }

    /** Sends [bytes] one at a time, so every multi-byte character is split. */
    private class ByteAtATimeStream(bytes: ByteArray) : AdbStreamPort {
        private val remaining = bytes.iterator()
        override fun read(): ByteArray? = if (remaining.hasNext()) byteArrayOf(remaining.nextByte()) else null
        override fun write(buffer: ByteArray, length: Int) = Unit
        override val isClosed = false
        override fun close() = Unit
    }

    private val halfCap = "a".repeat(MAX_SHELL_OUTPUT_BYTES / 2)

    @Test
    fun shellOutputUpToTheCap_isReturnedWhole() = runBlocking {
        val output = ops(FakeAdbStream(listOf(halfCap, halfCap))).runShellCommand("x")
        assertEquals(MAX_SHELL_OUTPUT_BYTES, output.length)
    }

    @Test
    fun shellOutputPastTheCap_failsAndClosesTheStream() {
        val stream = FakeAdbStream(listOf(halfCap, halfCap, "b"))
        assertThrows(IOException::class.java) { runBlocking { ops(stream).runShellCommand("x") } }
        assertTrue(stream.isClosed)
    }

    @Test
    fun liveOutputWithoutNewlinesPastTheCap_fails() {
        val stream = FakeAdbStream(listOf("line\n", halfCap, halfCap))
        val lines = mutableListOf<String>()
        assertThrows(IOException::class.java) { runBlocking { ops(stream).runShellCommandLive("x") { lines += it } } }
        assertEquals(listOf("line"), lines)
    }

    @Test
    fun charactersSplitAcrossChunks_areDecodedWhole() = runBlocking {
        val text = "caf\u00e9 \u20ac \ud83d\udc1d\nna\u00efve"
        assertEquals(text, ops(ByteAtATimeStream(text.toByteArray())).runShellCommand("x"))

        val lines = mutableListOf<String>()
        ops(ByteAtATimeStream(text.toByteArray())).runShellCommandLive("x") { lines += it }
        assertEquals(text.lines(), lines)
    }

    @Test
    fun invalidOrCutOffCharacters_areReplaced() = runBlocking {
        val bytes = byteArrayOf('a'.code.toByte(), 0xFF.toByte(), 'b'.code.toByte(), 0xE2.toByte(), 0x82.toByte())
        assertEquals("a\uFFFDb\uFFFD", ops(ByteAtATimeStream(bytes)).runShellCommand("x"))
    }

    @Test(timeout = 10_000)
    fun silentStream_failsInsteadOfLookingLikeEmptyOutput() {
        val error = assertThrows(IOException::class.java) {
            runBlocking { ops(SilentStream(), idleTimeoutMs = 100).runShellCommand("x") }
        }
        assertEquals("The other device stopped responding.", error.message)
    }

    @Test(timeout = 10_000)
    fun cancellingACommandOnASilentStream_closesItAndEnds() = runBlocking {
        val stream = SilentStream()
        val job = launch(Dispatchers.IO) { ops(stream).runShellCommand("x") }
        stream.reading.await()
        job.cancelAndJoin()
        assertTrue(stream.isClosed)
    }

    @Test(timeout = 20_000)
    fun uploadLongerThanTheIdleTimeout_isNotCutOff() = runBlocking {
        val stream = SlowUploadStream(writes = 8, writeMs = 250)
        val input = ByteArrayInputStream(ByteArray(8 * 4096))
        val output = ops(stream, idleTimeoutMs = 1_000).runShellCommandWithInput("x", input)
        assertEquals("Success", output)
    }
}
