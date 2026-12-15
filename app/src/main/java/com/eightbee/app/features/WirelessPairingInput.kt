package com.eightbee.app.features

import java.security.SecureRandom
import java.util.Random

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
 * One QR pairing attempt. The target scans [qrText], then advertises `_adb-tls-pairing._tcp` under
 * [serviceName] and accepts [password] as the pairing secret. Both stay alphanumeric because the
 * target's QR parser splits on ';' and ':'.
 */
data class QrPairing(val serviceName: String, val password: String) {
    val qrText: String get() = "WIFI:T:ADB;S:$serviceName;P:$password;;"

    companion object {
        private const val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        private const val LENGTH = 10

        fun random(random: Random = SecureRandom()): QrPairing {
            fun token() = String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })
            return QrPairing(serviceName = "80bee-${token()}", password = token())
        }
    }
}
