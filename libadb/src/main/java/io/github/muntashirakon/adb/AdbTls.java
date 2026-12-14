// SPDX-License-Identifier: GPL-3.0-or-later OR Apache-2.0
// 80bee, 2026-12-14: new file. Replaces upstream SslUtils (Conscrypt) with Bouncy Castle's pure-Java TLS client.

package io.github.muntashirakon.adb;

import androidx.annotation.NonNull;

import org.bouncycastle.crypto.util.PrivateKeyFactory;
import org.bouncycastle.tls.Certificate;
import org.bouncycastle.tls.CertificateEntry;
import org.bouncycastle.tls.CertificateRequest;
import org.bouncycastle.tls.DefaultTlsClient;
import org.bouncycastle.tls.ProtocolVersion;
import org.bouncycastle.tls.SignatureAndHashAlgorithm;
import org.bouncycastle.tls.TlsAuthentication;
import org.bouncycastle.tls.TlsClientProtocol;
import org.bouncycastle.tls.TlsCredentials;
import org.bouncycastle.tls.TlsServerCertificate;
import org.bouncycastle.tls.crypto.TlsCryptoParameters;
import org.bouncycastle.tls.crypto.impl.bc.BcDefaultTlsCredentialedSigner;
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.security.cert.CertificateEncodingException;
import java.util.Vector;

/**
 * TLS 1.3 client for ADB, on Bouncy Castle's lightweight crypto. It needs no native library and no hidden
 * platform API, so it works on every Android version, and it exposes the RFC 8446 keying-material exporter
 * that pairing needs.
 * <p>
 * The server certificate is not checked: adbd uses a self-signed certificate, and trust comes from pairing
 * (the SPAKE2 password binds the exported keying material) and from adbd checking our key.
 */
final class AdbTls {
    private AdbTls() {
    }

    /** Runs the handshake over {@code in}/{@code out}, presenting {@code keyPair} as the client certificate. */
    @NonNull
    static Connection connect(@NonNull InputStream in, @NonNull OutputStream out, @NonNull KeyPair keyPair)
            throws IOException {
        TlsClientProtocol protocol = new TlsClientProtocol(in, out);
        AdbTlsClient client = new AdbTlsClient(new BcTlsCrypto(new SecureRandom()), keyPair);
        protocol.connect(client);
        return new Connection(protocol, client);
    }

    static final class Connection {
        private final TlsClientProtocol mProtocol;
        private final AdbTlsClient mClient;

        private Connection(TlsClientProtocol protocol, AdbTlsClient client) {
            mProtocol = protocol;
            mClient = client;
        }

        @NonNull
        InputStream getInputStream() {
            return mProtocol.getInputStream();
        }

        @NonNull
        OutputStream getOutputStream() {
            return mProtocol.getOutputStream();
        }

        /**
         * The pairing keying material: the RFC 8446 section 7.5 exporter for {@link PairingConnectionCtx#EXPORTED_KEY_LABEL}
         * with no context, as adbd computes it with BoringSSL's SSL_export_keying_material.
         */
        @NonNull
        byte[] getPairingKeyMaterial() {
            return mClient.mPairingKeyMaterial.clone();
        }
    }

    private static final class AdbTlsClient extends DefaultTlsClient {
        private final BcTlsCrypto mCrypto;
        private final KeyPair mKeyPair;
        private byte[] mPairingKeyMaterial;

        AdbTlsClient(BcTlsCrypto crypto, KeyPair keyPair) {
            super(crypto);
            mCrypto = crypto;
            mKeyPair = keyPair;
        }

        @Override
        protected ProtocolVersion[] getSupportedVersions() {
            // adbd only accepts TLS 1.3.
            return ProtocolVersion.TLSv13.only();
        }

        @Override
        public void notifyHandshakeComplete() throws IOException {
            super.notifyHandshakeComplete();
            // Bouncy Castle only allows exporting here, before it clears the session secrets. Only pairing uses
            // the result, but it costs one HKDF, so every handshake computes it.
            mPairingKeyMaterial = context.exportKeyingMaterial(PairingConnectionCtx.EXPORTED_KEY_LABEL, null,
                    PairingConnectionCtx.EXPORT_KEY_SIZE);
        }

        @Override
        public TlsAuthentication getAuthentication() {
            return new TlsAuthentication() {
                @Override
                public void notifyServerCertificate(TlsServerCertificate serverCertificate) {
                    // Accept adbd's self-signed certificate; see the class comment.
                }

                @Override
                public TlsCredentials getClientCredentials(CertificateRequest request) throws IOException {
                    return clientCredentials(request);
                }
            };
        }

        private TlsCredentials clientCredentials(CertificateRequest request) throws IOException {
            SignatureAndHashAlgorithm algorithm = SignatureAndHashAlgorithm.rsa_pss_rsae_sha256;
            Vector<?> offered = request.getSupportedSignatureAlgorithms();
            if (offered != null && !offered.contains(algorithm)) {
                throw new IOException("Server does not accept RSA-PSS SHA-256 client signatures");
            }
            byte[] encoded;
            try {
                encoded = mKeyPair.getCertificate().getEncoded();
            } catch (CertificateEncodingException e) {
                throw new IOException(e);
            }
            CertificateEntry entry = new CertificateEntry(mCrypto.createCertificate(encoded), null);
            Certificate chain = new Certificate(request.getCertificateRequestContext(), new CertificateEntry[]{entry});
            return new BcDefaultTlsCredentialedSigner(new TlsCryptoParameters(context), mCrypto,
                    PrivateKeyFactory.createKey(mKeyPair.getPrivateKey().getEncoded()), chain, algorithm);
        }
    }
}
