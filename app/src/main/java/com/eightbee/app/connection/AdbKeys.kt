package com.eightbee.app.connection

import com.cgutman.adblib.AdbCrypto
import org.bouncycastle.asn1.ASN1Encodable
import org.bouncycastle.asn1.ASN1Encoding
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import java.io.File
import java.security.KeyPair
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.TimeUnit

private val keyFileLock = Any()

/**
 * Loads the app's ADB RSA key pair from [filesDir], or generates and saves a new one.
 * OTG and wireless share this key, so a target sees a single "80bee" host. The lock stops two
 * transports from each generating (and overwriting) a key on first launch.
 */
internal fun loadOrGenerateAdbCrypto(
    filesDir: File,
    onError: (String) -> Unit
): AdbCrypto? = synchronized(keyFileLock) {
    val base64 = AdbBase64Impl()
    val privateKey = File(filesDir, "private_key")
    val publicKey = File(filesDir, "public_key")

    if (privateKey.exists() && publicKey.exists()) {
        runCatching { AdbCrypto.loadAdbKeyPair(base64, privateKey, publicKey) }
            .getOrNull()
            ?.let { return@synchronized it }
    }
    try {
        AdbCrypto.generateAdbKeyPair(base64).also { it.saveAdbKeyPair(privateKey, publicKey) }
    } catch (e: Exception) {
        onError("Failed to setup crypto: ${e.message}")
        null
    }
}

/**
 * Wraps [keyPair]'s public key in a self-signed X.509 certificate for the ADB TLS handshake.
 * adbd only checks the public key against its trusted keys, so the other fields are nominal.
 */
internal fun selfSignedAdbCertificate(
    keyPair: KeyPair,
    commonName: String = "80bee",
    now: Long = System.currentTimeMillis()
): X509Certificate {
    val name = X500Name("CN=$commonName")
    val signatureAlgorithm = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)
    val tbs = V3TBSCertificateGenerator().apply {
        setSerialNumber(ASN1Integer(now))
        setIssuer(name)
        setSubject(name)
        setStartDate(Time(Date(now - TimeUnit.DAYS.toMillis(1))))
        setEndDate(Time(Date(now + TimeUnit.DAYS.toMillis(3650))))
        setSignature(signatureAlgorithm)
        setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(keyPair.public.encoded))
    }.generateTBSCertificate()

    val signature = Signature.getInstance("SHA256withRSA").run {
        initSign(keyPair.private)
        update(tbs.getEncoded(ASN1Encoding.DER))
        sign()
    }
    val der = DERSequence(arrayOf<ASN1Encodable>(tbs, signatureAlgorithm, DERBitString(signature)))
        .getEncoded(ASN1Encoding.DER)
    return CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
}
