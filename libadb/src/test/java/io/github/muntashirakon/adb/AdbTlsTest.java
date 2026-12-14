// 80bee: tests for AdbTls (not from upstream).

package io.github.muntashirakon.adb;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.bouncycastle.asn1.ASN1Encodable;
import org.bouncycastle.asn1.ASN1Encoding;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.DERBitString;
import org.bouncycastle.asn1.DERNull;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.asn1.x509.TBSCertificate;
import org.bouncycastle.asn1.x509.Time;
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator;
import org.bouncycastle.crypto.util.PrivateKeyFactory;
import org.bouncycastle.tls.Certificate;
import org.bouncycastle.tls.CertificateEntry;
import org.bouncycastle.tls.CertificateRequest;
import org.bouncycastle.tls.DefaultTlsServer;
import org.bouncycastle.tls.ProtocolVersion;
import org.bouncycastle.tls.SignatureAndHashAlgorithm;
import org.bouncycastle.tls.TlsCredentials;
import org.bouncycastle.tls.TlsServerProtocol;
import org.bouncycastle.tls.TlsUtils;
import org.bouncycastle.tls.crypto.TlsCryptoParameters;
import org.bouncycastle.tls.crypto.impl.bc.BcDefaultTlsCredentialedSigner;
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto;
import org.junit.Test;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.Vector;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public class AdbTlsTest {
    private static final int ROUNDS = 200;

    @Test
    public void handshakesWithJdkTls13ServerAndPresentsClientCertificate() throws Exception {
        KeyPair client = newKeyPair("client");
        KeyPair server = newKeyPair("server");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (SSLServerSocket listener = jdkServer(server, false)) {
            Future<X509Certificate> serverSide = pool.submit(() -> {
                try (SSLSocket s = (SSLSocket) listener.accept()) {
                    s.startHandshake();
                    assertEquals("TLSv1.3", s.getSession().getProtocol());
                    // Echo every 4-byte message back.
                    DataInputStream in = new DataInputStream(s.getInputStream());
                    byte[] buf = new byte[4];
                    for (int i = 0; i < ROUNDS; i++) {
                        in.readFully(buf);
                        s.getOutputStream().write(buf);
                    }
                    return (X509Certificate) s.getSession().getPeerCertificates()[0];
                }
            });
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort())) {
                AdbTls.Connection tls = AdbTls.connect(socket.getInputStream(), socket.getOutputStream(), client);
                // Read on one thread while writing on another, as AdbConnection does.
                Future<Integer> reader = pool.submit(readCount(tls.getInputStream(), ROUNDS * 4));
                OutputStream out = tls.getOutputStream();
                for (int i = 0; i < ROUNDS; i++) {
                    out.write("ping".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                }
                assertEquals(Integer.valueOf(ROUNDS * 4), reader.get(10, TimeUnit.SECONDS));
            }
            assertEquals(client.getCertificate(), serverSide.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void rejectedClientCertificateFailsBeforeAnyData() throws Exception {
        KeyPair client = newKeyPair("client");
        KeyPair server = newKeyPair("server");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (SSLServerSocket listener = jdkServer(server, true)) {
            pool.submit(() -> {
                try (SSLSocket s = (SSLSocket) listener.accept()) {
                    s.startHandshake();
                } catch (IOException expected) {
                    // The server rejects our certificate, like adbd with an unpaired key.
                }
                return null;
            });
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort())) {
                // In TLS 1.3 the client may finish its side first, so the alert can arrive on the first read.
                AdbTls.Connection tls = AdbTls.connect(socket.getInputStream(), socket.getOutputStream(), client);
                tls.getInputStream().read();
                fail("Expected the server to reject the handshake");
            } catch (IOException expected) {
                // A fatal alert, or a reset when the server closes first. AdbConnection maps either one,
                // after STLS and before CNXN, to AdbPairingRequiredException.
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void exportedKeyingMaterialMatchesServer() throws Exception {
        KeyPair client = newKeyPair("client");
        KeyPair server = newKeyPair("server");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<byte[]> serverSide = pool.submit(() -> {
                try (Socket s = listener.accept()) {
                    TlsServerProtocol protocol = new TlsServerProtocol(s.getInputStream(), s.getOutputStream());
                    BcServer bcServer = new BcServer(server);
                    protocol.accept(bcServer);
                    byte[] material = bcServer.mMaterial;
                    protocol.getInputStream().read(); // wait for the client to finish
                    return material;
                }
            });
            byte[] clientMaterial;
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort())) {
                AdbTls.Connection tls = AdbTls.connect(socket.getInputStream(), socket.getOutputStream(), client);
                clientMaterial = tls.getPairingKeyMaterial();
                tls.getOutputStream().write(0);
            }
            assertEquals(PairingConnectionCtx.EXPORT_KEY_SIZE, clientMaterial.length);
            assertArrayEquals(serverSide.get(10, TimeUnit.SECONDS), clientMaterial);
        } finally {
            pool.shutdownNow();
        }
    }

    private static Callable<Integer> readCount(InputStream in, int expected) {
        return () -> {
            byte[] buf = new byte[64];
            int total = 0;
            while (total < expected) {
                int n = in.read(buf);
                if (n < 0) break;
                total += n;
            }
            return total;
        };
    }

    /** TLS 1.3 server from the JDK's own provider, requiring a client certificate. */
    private static SSLServerSocket jdkServer(KeyPair server, boolean rejectClient) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry("server", server.getPrivateKey(), new char[0],
                new java.security.cert.Certificate[]{server.getCertificate()});
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, new char[0]);
        TrustManager trust = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (rejectClient) throw new CertificateException("unknown key");
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
        SSLContext ctx = SSLContext.getInstance("TLSv1.3");
        ctx.init(kmf.getKeyManagers(), new TrustManager[]{trust}, new SecureRandom());
        SSLServerSocket listener = (SSLServerSocket) ctx.getServerSocketFactory()
                .createServerSocket(0, 1, InetAddress.getLoopbackAddress());
        listener.setEnabledProtocols(new String[]{"TLSv1.3"});
        listener.setNeedClientAuth(true);
        return listener;
    }

    /** Bouncy Castle TLS 1.3 server, used to read the exporter from the other side. */
    private static final class BcServer extends DefaultTlsServer {
        private final KeyPair mKeyPair;

        BcServer(KeyPair keyPair) {
            super(new BcTlsCrypto(new SecureRandom()));
            mKeyPair = keyPair;
        }

        @Override
        protected ProtocolVersion[] getSupportedVersions() {
            return ProtocolVersion.TLSv13.only();
        }

        @Override
        public TlsCredentials getCredentials() throws IOException {
            BcTlsCrypto crypto = (BcTlsCrypto) getCrypto();
            try {
                Certificate chain = new Certificate(TlsUtils.EMPTY_BYTES, new CertificateEntry[]{
                        new CertificateEntry(crypto.createCertificate(mKeyPair.getCertificate().getEncoded()), null)});
                return new BcDefaultTlsCredentialedSigner(new TlsCryptoParameters(context), crypto,
                        PrivateKeyFactory.createKey(mKeyPair.getPrivateKey().getEncoded()), chain,
                        SignatureAndHashAlgorithm.rsa_pss_rsae_sha256);
            } catch (java.security.cert.CertificateEncodingException e) {
                throw new IOException(e);
            }
        }

        @Override
        public CertificateRequest getCertificateRequest() throws IOException {
            Vector<SignatureAndHashAlgorithm> algorithms = new Vector<>();
            algorithms.add(SignatureAndHashAlgorithm.rsa_pss_rsae_sha256);
            return new CertificateRequest(TlsUtils.EMPTY_BYTES, algorithms, null, null);
        }

        @Override
        public void notifyClientCertificate(Certificate clientCertificate) {
            assertTrue(clientCertificate.getLength() > 0);
        }

        byte[] mMaterial;

        @Override
        public void notifyHandshakeComplete() throws IOException {
            super.notifyHandshakeComplete();
            // Empty context: RFC 8446 treats it the same as none, and it checks the client's null handling.
            mMaterial = context.exportKeyingMaterial(PairingConnectionCtx.EXPORTED_KEY_LABEL, new byte[0],
                    PairingConnectionCtx.EXPORT_KEY_SIZE);
        }
    }

    private static KeyPair newKeyPair(String commonName) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        java.security.KeyPair pair = generator.generateKeyPair();
        X500Name name = new X500Name("CN=" + commonName);
        AlgorithmIdentifier algorithm = new AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption,
                DERNull.INSTANCE);
        long now = System.currentTimeMillis();
        V3TBSCertificateGenerator tbsGenerator = new V3TBSCertificateGenerator();
        tbsGenerator.setSerialNumber(new ASN1Integer(now));
        tbsGenerator.setIssuer(name);
        tbsGenerator.setSubject(name);
        tbsGenerator.setStartDate(new Time(new Date(now - 86_400_000L)));
        tbsGenerator.setEndDate(new Time(new Date(now + 86_400_000L)));
        tbsGenerator.setSignature(algorithm);
        tbsGenerator.setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(pair.getPublic().getEncoded()));
        TBSCertificate tbs = tbsGenerator.generateTBSCertificate();
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(pair.getPrivate());
        signer.update(tbs.getEncoded(ASN1Encoding.DER));
        byte[] der = new DERSequence(new ASN1Encodable[]{tbs, algorithm, new DERBitString(signer.sign())})
                .getEncoded(ASN1Encoding.DER);
        X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new java.io.ByteArrayInputStream(der));
        return new KeyPair(pair.getPrivate(), certificate);
    }
}
