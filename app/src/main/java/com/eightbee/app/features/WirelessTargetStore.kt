package com.eightbee.app.features

import android.content.Context
import androidx.core.content.edit

/** The phone we last connected to over Wireless debugging, for one-tap reconnect. */
data class WirelessTarget(val host: String, val port: Int, val name: String)

interface WirelessTargetStore {
    fun load(): WirelessTarget?
    fun save(target: WirelessTarget)
}

class PrefsWirelessTargetStore(context: Context) : WirelessTargetStore {
    private val prefs = context.getSharedPreferences("wireless_target", Context.MODE_PRIVATE)

    override fun load(): WirelessTarget? {
        val host = prefs.getString(KEY_HOST, null) ?: return null
        return WirelessTarget(host, prefs.getInt(KEY_PORT, 0), prefs.getString(KEY_NAME, null) ?: host)
    }

    override fun save(target: WirelessTarget) {
        prefs.edit {
            putString(KEY_HOST, target.host)
            putInt(KEY_PORT, target.port)
            putString(KEY_NAME, target.name)
        }
    }

    private companion object {
        const val KEY_HOST = "host"
        const val KEY_PORT = "port"
        const val KEY_NAME = "name"
    }
}
