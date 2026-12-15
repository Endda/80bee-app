package com.eightbee.app.connection

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor

/** One Wireless debugging service the target advertises over mDNS. [hosts] lists IPv4 addresses first. */
data class AdbService(val name: String, val hosts: List<String>, val port: Int)

/** IPv4 first, so the host we connect to and remember matches what the target shows on screen. */
internal fun ipv4First(hosts: List<String>): List<String> = hosts.sortedBy { ':' in it }

/** API 34+ can report a service before its addresses resolve, so wait for one that has a host. */
internal fun isPairingMatch(service: AdbService, name: String): Boolean =
    service.name == name && service.hosts.isNotEmpty()

/**
 * Finds the target's Wireless debugging services through NsdManager. libadb's own discovery only
 * accepts the phone's own IP, so it can't see another phone.
 */
class AdbServiceDiscovery(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)

    /** Emits each service of [type] as it resolves, until the collector stops. */
    fun services(type: String): Flow<AdbService> = callbackFlow {
        val resolver =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) serviceInfoResolver()
            else legacyResolver()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) = resolver.resolve(info)
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "Discovery of $serviceType failed to start: $errorCode")
                close()
            }
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
        // The only close handler: a channel accepts just one, so the resolver's cleanup runs here too.
        awaitClose {
            runCatching { nsd.stopServiceDiscovery(listener) }
            resolver.close()
        }
    }

    private class Resolver(val resolve: (NsdServiceInfo) -> Unit, val close: () -> Unit = {})

    /** The port the target at [host] accepts connections on, or null if it isn't seen in time. */
    suspend fun findConnectPort(host: String, timeoutMs: Long): Int? = withTimeoutOrNull(timeoutMs) {
        services(CONNECT_SERVICE).firstOrNull { host in it.hosts }?.port
    }.also { if (it == null) Log.d(TAG, "No connect service for $host within ${timeoutMs}ms") }

    /** The pairing service a target starts after scanning our QR code, or null if none appears in time. */
    suspend fun findPairingService(name: String, timeoutMs: Long): AdbService? = withTimeoutOrNull(timeoutMs) {
        services(PAIRING_SERVICE).firstOrNull { isPairingMatch(it, name) }
    }.also { if (it == null) Log.d(TAG, "No pairing service $name within ${timeoutMs}ms") }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun ProducerScope<AdbService>.serviceInfoResolver(): Resolver {
        val callbacks = mutableListOf<NsdManager.ServiceInfoCallback>()
        val direct = Executor { it.run() }
        val close = {
            synchronized(callbacks) { callbacks.forEach { runCatching { nsd.unregisterServiceInfoCallback(it) } } }
        }
        return Resolver(close = close, resolve = { found ->
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceUpdated(info: NsdServiceInfo) {
                    val hosts = ipv4First(info.hostAddresses.mapNotNull { it.hostAddress })
                    trySend(AdbService(info.serviceName, hosts, info.port))
                }
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
                override fun onServiceLost() = Unit
                override fun onServiceInfoCallbackUnregistered() = Unit
            }
            synchronized(callbacks) { callbacks += callback }
            runCatching { nsd.registerServiceInfoCallback(found, direct, callback) }
        })
    }

    /**
     * Before API 34, NsdManager resolves one service at a time, so queue them. It also gives only one
     * address, which can be IPv6, so a typed IPv4 host may not match it (the user then types the port).
     */
    @Suppress("DEPRECATION")
    private fun ProducerScope<AdbService>.legacyResolver(): Resolver {
        val pending = ArrayDeque<NsdServiceInfo>()
        var resolving = false
        lateinit var resolveNext: () -> Unit
        // A fresh listener per call: NsdManager refuses a listener that is still registered.
        fun listener() = object : NsdManager.ResolveListener {
            override fun onServiceResolved(info: NsdServiceInfo) {
                info.host?.hostAddress?.let { trySend(AdbService(info.serviceName, listOf(it), info.port)) }
                finished()
            }
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = finished()
            private fun finished() {
                synchronized(pending) { resolving = false }
                resolveNext()
            }
        }
        resolveNext = {
            val next = synchronized(pending) {
                if (resolving) null else pending.removeFirstOrNull()?.also { resolving = true }
            }
            if (next != null) nsd.resolveService(next, listener())
        }
        return Resolver(resolve = { found ->
            synchronized(pending) { pending.addLast(found) }
            resolveNext()
        })
    }

    companion object {
        private const val TAG = "AdbServiceDiscovery"
        const val CONNECT_SERVICE = "_adb-tls-connect._tcp"
        const val PAIRING_SERVICE = "_adb-tls-pairing._tcp"
    }
}
