// 80bee: a peer that goes quiet must not block us forever, and one that skips TLS must be refused (not from upstream).

package io.github.muntashirakon.adb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.os.Build;

import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

public class SilentPeerTest {
    private static final String LOCALHOST = "127.0.0.1";
    private static final int UPLOAD_BYTES = 64 * 1024 * 1024;

    @Test(timeout = 10_000)
    public void pairingGivesUpOnASilentPeer() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName(LOCALHOST));
             PairingConnectionCtx pairing = new PairingConnectionCtx(LOCALHOST, server.getLocalPort(),
                     "123456".getBytes(StandardCharsets.UTF_8), AdbTlsTest.newKeyPair("client"), "test")) {
            assertThrows(IOException.class, () -> pairing.start(200));
        }
    }

    @Test(timeout = 10_000)
    public void openGivesUpWhenThePeerNeverAnswers() throws Exception {
        try (FakePeer peer = new FakePeer(OnOpen.IGNORE); AdbConnection connection = peer.connect()) {
            assertThrows(SocketTimeoutException.class, () -> connection.open("shell:true", 200));
        }
    }

    @Test(timeout = 10_000)
    public void closingAStreamFreesAWriteThePeerStoppedReading() throws Exception {
        try (FakePeer peer = new FakePeer(OnOpen.ACCEPT_THEN_STOP_READING); AdbConnection connection = peer.connect()) {
            connection.mWriteLockTimeoutMs = 200;
            AdbStream stream = connection.open("shell:cat", 5_000);
            FutureTask<Void> upload = startWrite(stream, UPLOAD_BYTES);
            // Far more than the socket buffers hold, so it is still blocked by now.
            assertThrows(TimeoutException.class, () -> upload.get(1, TimeUnit.SECONDS));

            assertThrows(SocketTimeoutException.class, stream::close);
            assertFailsWithIOException(upload);
        }
    }

    @Test(timeout = 10_000)
    public void aWriteEndsWhenThePeerClosesWithDataStillUnread() throws Exception {
        try (FakePeer peer = new FakePeer(OnOpen.IGNORE); AdbConnection connection = peer.connect()) {
            AdbStream stream = new AdbStream(connection, 1);
            stream.addPayload(new byte[]{1});
            FutureTask<Void> write = startWrite(stream, 1);
            // No OKAY has arrived, so it is waiting for one.
            assertThrows(TimeoutException.class, () -> write.get(200, TimeUnit.MILLISECONDS));

            stream.notifyClose(true);
            assertFailsWithIOException(write);

            byte[] buffer = new byte[16];
            assertEquals(1, stream.read(buffer, 0, buffer.length));
            assertEquals(1, buffer[0]);
        }
    }

    @Test(timeout = 10_000)
    public void openSucceedsWhenThePeerAcceptsAndClosesAtOnce() throws Exception {
        try (FakePeer peer = new FakePeer(OnOpen.ACCEPT_THEN_CLOSE); AdbConnection connection = peer.connect()) {
            for (int i = 0; i < 200; i++) {
                AdbStream stream = connection.open("shell:true", 5_000);
                assertEquals("Stream closed.",
                        assertThrows(IOException.class, () -> readToEnd(stream)).getMessage());
            }
        }
    }

    @Test(timeout = 10_000)
    public void dataQueuedBeforeThePeerClosedIsReadToTheEnd() throws Exception {
        try (FakePeer peer = new FakePeer(OnOpen.IGNORE); AdbConnection connection = peer.connect()) {
            AdbStream stream = new AdbStream(connection, 1);
            stream.addPayload(new byte[]{1});
            stream.addPayload(new byte[]{2});
            stream.notifyClose(true);

            byte[] buffer = new byte[16];
            assertEquals(1, stream.read(buffer, 0, buffer.length));
            assertEquals(1, buffer[0]);
            assertEquals(1, stream.read(buffer, 0, buffer.length));
            assertEquals(2, buffer[0]);
            assertEquals(-1, stream.read(buffer, 0, buffer.length));
            assertTrue(stream.isClosed());
        }
    }

    @Test(timeout = 10_000)
    public void aSlowReaderMakesThePeerPause() throws Exception {
        try (FakePeer peer = new FakePeer(OnOpen.SEND_ONE_PER_OKAY); AdbConnection connection = peer.connect()) {
            AdbStream stream = connection.open("shell:cat", 5_000);
            while (peer.packetsSent.get() < AdbStream.MAX_UNREAD_PACKETS) Thread.sleep(10);
            Thread.sleep(200);
            assertEquals(AdbStream.MAX_UNREAD_PACKETS, peer.packetsSent.get());

            byte[] buffer = new byte[16];
            for (int i = 0; i < 5 * AdbStream.MAX_UNREAD_PACKETS; i++) {
                assertEquals(1, stream.read(buffer, 0, buffer.length));
                assertEquals(i, buffer[0]);
            }
        }
    }

    @Test(timeout = 10_000)
    public void aPeerThatIgnoresThePauseIsDisconnected() throws Exception {
        try (FakePeer peer = new FakePeer(OnOpen.FLOOD); AdbConnection connection = peer.connect()) {
            connection.open("shell:cat", 5_000);
            while (connection.isConnectionEstablished()) Thread.sleep(10);
        }
    }

    @Test(timeout = 10_000)
    public void wirelessDebuggingRefusesAPeerThatSkipsTls() throws Exception {
        try (FakePeer peer = new FakePeer(OnOpen.IGNORE); AdbConnection connection = peer.create(Build.VERSION_CODES.R)) {
            assertThrows(IOException.class, () -> connection.connect(5, TimeUnit.SECONDS, true));
            assertFalse(connection.isConnectionEstablished());
        }
    }

    @Test(timeout = 10_000)
    public void wirelessDebuggingSignsNothingWithoutTls() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName(LOCALHOST));
             AdbConnection connection = AdbConnection.create(LOCALHOST, server.getLocalPort(),
                     AdbTlsTest.newKeyPair("client"), Build.VERSION_CODES.R);
             Socket socket = server.accept()) {
            // Queued before connect(), so it is the first thing the connection thread reads.
            socket.getOutputStream().write(AdbProtocol.generateAuth(AdbProtocol.ADB_AUTH_TOKEN, new byte[20]));
            assertThrows(IOException.class, () -> connection.connect(5, TimeUnit.SECONDS, true));
            connection.close();
            AdbProtocol.Message first = AdbProtocol.Message.parse(socket.getInputStream(),
                    AdbProtocol.A_VERSION_MIN, 4096);
            assertEquals(AdbProtocol.A_CNXN, first.command);
            assertEquals(-1, socket.getInputStream().read());
        }
    }

    private static FutureTask<Void> startWrite(AdbStream stream, int length) {
        FutureTask<Void> write = new FutureTask<>(() -> {
            stream.write(new byte[length], 0, length);
            return null;
        });
        Thread writer = new Thread(write);
        writer.setDaemon(true);
        writer.start();
        return write;
    }

    private static void assertFailsWithIOException(FutureTask<Void> write) {
        Throwable cause = assertThrows(ExecutionException.class, () -> write.get(5, TimeUnit.SECONDS)).getCause();
        assertTrue(String.valueOf(cause), cause instanceof IOException);
    }

    private static void readToEnd(AdbStream stream) throws IOException {
        byte[] buffer = new byte[16];
        while (true) {
            stream.read(buffer, 0, buffer.length);
        }
    }

    private enum OnOpen { IGNORE, ACCEPT_THEN_CLOSE, ACCEPT_THEN_STOP_READING, SEND_ONE_PER_OKAY, FLOOD }

    /** Accepts the connection, then treats each OPEN as {@link OnOpen} says. */
    private static final class FakePeer implements AutoCloseable {
        private final ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName(LOCALHOST));
        final AtomicInteger packetsSent = new AtomicInteger();

        FakePeer(OnOpen onOpen) throws IOException {
            Thread thread = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    socket.setTcpNoDelay(true);
                    while (true) {
                        AdbProtocol.Message msg = AdbProtocol.Message.parse(socket.getInputStream(),
                                AdbProtocol.A_VERSION_MIN, 4096);
                        if (msg.command == AdbProtocol.A_CNXN) {
                            socket.getOutputStream().write(AdbProtocol.generateMessage(AdbProtocol.A_CNXN,
                                    AdbProtocol.A_VERSION_MIN, 4096, "device::".getBytes(StandardCharsets.UTF_8)));
                        } else if (msg.command == AdbProtocol.A_OPEN && onOpen != OnOpen.IGNORE) {
                            socket.getOutputStream().write(AdbProtocol.generateReady(42, msg.arg0));
                            if (onOpen == OnOpen.ACCEPT_THEN_STOP_READING) {
                                Thread.sleep(Long.MAX_VALUE);
                            }
                            if (onOpen == OnOpen.ACCEPT_THEN_CLOSE) {
                                socket.getOutputStream().write(AdbProtocol.generateClose(42, msg.arg0));
                            } else {
                                do {
                                    sendPacketNumber(socket, msg.arg0);
                                } while (onOpen == OnOpen.FLOOD);
                            }
                        } else if (msg.command == AdbProtocol.A_OKAY) {
                            sendPacketNumber(socket, msg.arg0);
                        }
                    }
                } catch (IOException | InterruptedException ignored) {
                    // The test closed the connection
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        private void sendPacketNumber(Socket socket, int streamId) throws IOException {
            byte[] payload = {(byte) packetsSent.getAndIncrement()};
            socket.getOutputStream().write(AdbProtocol.generateWrite(42, streamId, payload, 0, payload.length));
        }

        AdbConnection create(int api) throws Exception {
            return AdbConnection.create(LOCALHOST, server.getLocalPort(), AdbTlsTest.newKeyPair("client"), api);
        }

        /** Connects as to a phone older than Android 11, which doesn't use TLS. */
        AdbConnection connect() throws Exception {
            AdbConnection connection = create(Build.VERSION_CODES.BASE);
            assertTrue(connection.connect(5, TimeUnit.SECONDS, true));
            return connection;
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }
}
