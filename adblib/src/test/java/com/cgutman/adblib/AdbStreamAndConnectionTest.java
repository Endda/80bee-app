package com.cgutman.adblib;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class AdbStreamAndConnectionTest {

    @Test
    public void readDrainsQueuedPayloadsAfterCloseBeforeThrowingEof() throws Exception {
        AdbStream stream = new AdbStream(null, 1);
        byte[] part1 = "hello ".getBytes(StandardCharsets.UTF_8);
        byte[] part2 = "world".getBytes(StandardCharsets.UTF_8);

        stream.addPayload(part1);
        stream.addPayload(part2);
        stream.notifyClose();

        assertArrayEquals(part1, stream.read());
        assertArrayEquals(part2, stream.read());

        try {
            stream.read();
            fail("Expected IOException once readQueue is drained on closed stream");
        } catch (IOException expected) {
            assertEquals("Stream closed", expected.getMessage());
        }
    }

    @Test(timeout = 10_000)
    public void aFullQueueIsAcknowledgedOnlyOnceTheReaderCatchesUp() throws Exception {
        SilentChannel channel = new SilentChannel(false);
        AdbStream stream = new AdbStream(AdbConnection.create(channel, null), 1);
        for (int i = 1; i < AdbStream.MAX_UNREAD_PACKETS; i++) {
            assertTrue(stream.addPayload(new byte[]{(byte) i}));
        }
        assertFalse(stream.addPayload(new byte[]{(byte) AdbStream.MAX_UNREAD_PACKETS}));
        assertThrows(IOException.class, () -> stream.addPayload(new byte[1]));

        for (int i = 1; i <= AdbStream.MAX_UNREAD_PACKETS; i++) {
            assertArrayEquals(new byte[]{(byte) i}, stream.read());
            assertEquals(1, channel.sent.size());
        }
        assertEquals(AdbProtocol.CMD_OKAY, channel.sent.remove().getCommand());
        assertTrue(stream.addPayload(new byte[1]));
    }

    @Test
    public void generateOpenHandlesNonAsciiUtf8Destinations() throws Exception {
        String dest = "exec:cat '/sdcard/café_测试.img'";
        AdbMessage msg = AdbProtocol.generateOpen(7, dest);
        byte[] expected = (dest + "\u0000").getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(expected, msg.getPayload());
    }

    @Test
    public void openReturnsShortLivedStreamWithQueuedDataWhenOkayWrteClseArriveFast() throws Exception {
        PipedOutputStream deviceToHostOut = new PipedOutputStream();
        PipedInputStream deviceToHostIn = new PipedInputStream(deviceToHostOut, 8192);
        BlockingQueue<AdbMessage> sentMessages = new LinkedBlockingQueue<>();

        AdbChannel fakeChannel = new AdbChannel() {
            @Override
            public void readx(byte[] buffer, int length) throws IOException {
                int offset = 0;
                while (offset < length) {
                    int n = deviceToHostIn.read(buffer, offset, length - offset);
                    if (n < 0) throw new IOException("EOF");
                    offset += n;
                }
            }

            @Override
            public void writex(AdbMessage message) throws IOException {
                sentMessages.add(message);
                if (message.getCommand() == AdbProtocol.CMD_CNXN) {
                    writePacket(deviceToHostOut, AdbProtocol.generateMessage(
                        AdbProtocol.CMD_CNXN, AdbProtocol.CONNECT_VERSION, 4096,
                        "device::\u0000".getBytes(StandardCharsets.UTF_8)
                    ));
                } else if (message.getCommand() == AdbProtocol.CMD_OPEN) {
                    int localId = message.getArg0();
                    int remoteId = 42;
                    // Respond immediately with OKAY, WRTE, and CLSE back-to-back.
                    writePacket(deviceToHostOut, AdbProtocol.generateReady(remoteId, localId));
                    writePacket(deviceToHostOut, AdbProtocol.generateWrite(
                        remoteId, localId, "33\n".getBytes(StandardCharsets.UTF_8)
                    ));
                    writePacket(deviceToHostOut, AdbProtocol.generateClose(remoteId, localId));
                }
            }

            @Override
            public void close() throws IOException {
                deviceToHostIn.close();
                deviceToHostOut.close();
            }
        };

        AdbConnection conn = AdbConnection.create(fakeChannel, null);
        conn.connect();

        AdbStream stream = conn.open("shell:getprop ro.product.first_api_level");
        byte[] data = stream.read();
        assertEquals("33\n", new String(data, StandardCharsets.UTF_8));
        try {
            stream.read();
            fail("Expected EOF after draining");
        } catch (IOException expected) {
            assertEquals("Stream closed", expected.getMessage());
        }

        conn.close();
    }

    @Test
    public void openThrowsConnectExceptionWhenRejectedWithClse() throws Exception {
        PipedOutputStream deviceToHostOut = new PipedOutputStream();
        PipedInputStream deviceToHostIn = new PipedInputStream(deviceToHostOut, 8192);

        AdbChannel fakeChannel = new AdbChannel() {
            @Override
            public void readx(byte[] buffer, int length) throws IOException {
                int offset = 0;
                while (offset < length) {
                    int n = deviceToHostIn.read(buffer, offset, length - offset);
                    if (n < 0) throw new IOException("EOF");
                    offset += n;
                }
            }

            @Override
            public void writex(AdbMessage message) throws IOException {
                if (message.getCommand() == AdbProtocol.CMD_CNXN) {
                    writePacket(deviceToHostOut, AdbProtocol.generateMessage(
                        AdbProtocol.CMD_CNXN, AdbProtocol.CONNECT_VERSION, 4096,
                        "device::\u0000".getBytes(StandardCharsets.UTF_8)
                    ));
                } else if (message.getCommand() == AdbProtocol.CMD_OPEN) {
                    int localId = message.getArg0();
                    writePacket(deviceToHostOut, AdbProtocol.generateClose(0, localId));
                }
            }

            @Override
            public void close() throws IOException {
                deviceToHostIn.close();
                deviceToHostOut.close();
            }
        };

        AdbConnection conn = AdbConnection.create(fakeChannel, null);
        conn.connect();

        try {
            conn.open("shell:bad");
            fail("Expected ConnectException when peer rejects OPEN with CLSE");
        } catch (ConnectException expected) {
            // Expected
        } finally {
            conn.close();
        }
    }

    @Test
    public void parseAdbMessageRejectsCorruptMagicAndOversizedPayloadBeforeAllocation() throws Exception {
        byte[] badMagicHeader = ByteBuffer.allocate(AdbProtocol.ADB_HEADER_LENGTH)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0, AdbProtocol.CMD_WRTE)
            .putInt(12, Integer.MAX_VALUE)
            .putInt(20, 0x12345678)
            .array();
        try {
            AdbMessage.parseAdbMessage(channelFromBytes(badMagicHeader));
            fail("Expected IOException for corrupt ADB magic");
        } catch (IOException expected) {
            // Expected
        }

        byte[] negativeLengthHeader = ByteBuffer.allocate(AdbProtocol.ADB_HEADER_LENGTH)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0, AdbProtocol.CMD_WRTE)
            .putInt(12, -16)
            .putInt(20, AdbProtocol.CMD_WRTE ^ 0xFFFFFFFF)
            .array();
        try {
            AdbMessage.parseAdbMessage(channelFromBytes(negativeLengthHeader));
            fail("Expected IOException for negative ADB payload length");
        } catch (IOException expected) {
            // Expected
        }

        byte[] oversizedLengthHeader = ByteBuffer.allocate(AdbProtocol.ADB_HEADER_LENGTH)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0, AdbProtocol.CMD_WRTE)
            .putInt(12, AdbMessage.MAX_PAYLOAD_LENGTH + 1)
            .putInt(20, AdbProtocol.CMD_WRTE ^ 0xFFFFFFFF)
            .array();
        try {
            AdbMessage.parseAdbMessage(channelFromBytes(oversizedLengthHeader));
            fail("Expected IOException for oversized ADB payload length");
        } catch (IOException expected) {
            // Expected
        }
    }

    @Test
    public void signAdbTokenPayloadOnlySigns20ByteTokens() throws Exception {
        AdbCrypto crypto = AdbCrypto.generateAdbKeyPair(null);
        assertEquals(AdbCrypto.KEY_LENGTH_BYTES, crypto.signAdbTokenPayload(new byte[20]).length);
        assertThrows(GeneralSecurityException.class, () -> crypto.signAdbTokenPayload(null));
        for (int length : new int[]{0, 19, 21}) {
            assertThrows(GeneralSecurityException.class, () -> crypto.signAdbTokenPayload(new byte[length]));
        }
    }

    @Test(timeout = 10_000)
    public void connectGivesUpOnASilentPeer() throws Exception {
        try (AdbConnection conn = AdbConnection.create(new SilentChannel(false), null)) {
            assertThrows(SocketTimeoutException.class, () -> conn.connect(200));
        }
    }

    @Test(timeout = 10_000)
    public void openGivesUpWhenThePeerNeverAnswers() throws Exception {
        try (AdbConnection conn = AdbConnection.create(new SilentChannel(true), null)) {
            conn.connect(5_000);
            assertThrows(SocketTimeoutException.class, () -> conn.open("shell:true", 200));
        }
    }

    /** Answers CNXN if asked to, and nothing else. */
    private static class SilentChannel implements AdbChannel {
        private final BlockingQueue<Byte> incoming = new LinkedBlockingQueue<>();
        final BlockingQueue<AdbMessage> sent = new LinkedBlockingQueue<>();
        private final boolean answersConnect;

        SilentChannel(boolean answersConnect) {
            this.answersConnect = answersConnect;
        }

        @Override
        public void readx(byte[] buffer, int length) throws IOException {
            try {
                for (int i = 0; i < length; i++) buffer[i] = incoming.take();
            } catch (InterruptedException e) {
                throw new IOException(e); // close() interrupts the connection thread
            }
        }

        @Override
        public void writex(AdbMessage message) {
            sent.add(message);
            if (answersConnect && message.getCommand() == AdbProtocol.CMD_CNXN) {
                AdbMessage reply = AdbProtocol.generateMessage(AdbProtocol.CMD_CNXN, AdbProtocol.CONNECT_VERSION,
                    4096, "device::".getBytes(StandardCharsets.UTF_8));
                for (byte b : reply.getMessage()) incoming.add(b);
                for (byte b : reply.getPayload()) incoming.add(b);
            }
        }

        @Override
        public void close() {
        }
    }

    private static AdbChannel channelFromBytes(final byte[] bytes) {
        final ByteArrayInputStream in = new ByteArrayInputStream(bytes);
        return new AdbChannel() {
            @Override
            public void readx(byte[] buffer, int length) throws IOException {
                int offset = 0;
                while (offset < length) {
                    int n = in.read(buffer, offset, length - offset);
                    if (n < 0) throw new IOException("EOF");
                    offset += n;
                }
            }

            @Override
            public void writex(AdbMessage message) {
            }

            @Override
            public void close() {
            }
        };
    }

    private static void writePacket(PipedOutputStream out, AdbMessage msg) throws IOException {
        synchronized (out) {
            out.write(msg.getMessage());
            if (msg.getPayload() != null) {
                out.write(msg.getPayload());
            }
            out.flush();
        }
    }
}
