package com.eightbee.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.eightbee.app.connection.ShizukuConnectionManager
import com.eightbee.app.features.CommandRunner
import com.eightbee.app.features.DeviceTweaksController
import com.eightbee.app.features.PrefsTweakStore
import com.eightbee.app.features.TweakEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Quick Settings tile that turns this phone's Private DNS off and on. It goes through Shizuku and the undo list,
 * like the Private DNS tool. If Shizuku can't be used, or 80bee is busy with a phone, a tap opens 80bee.
 */
class PrivateDnsTileService : TileService() {
    private val scope = MainScope()
    private val shizuku = ShizukuConnectionManager(this)
    private lateinit var dns: DeviceTweaksController
    private var isListening = false

    /** The mode from before the change that's being made, as long as it takes. */
    private var changingFrom: Mode? = null

    private class Mode(val value: String?)

    override fun onCreate() {
        super.onCreate()
        val app = application as EightBeeApplication
        // Android can drop the service as soon as the panel closes, so a change that has started isn't in its scope.
        val changes = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val runner = CommandRunner(changes, connectionProvider = { shizuku }, lock = app.commandLock)
        val engine = TweakEngine(PrefsTweakStore(app), canAsk = false)
        dns = DeviceTweaksController(app, changes, connectionProvider = { shizuku }, runner, engine, showsSettings = false)
        scope.launch { runner.snackbarEvents.collect(::onChangeEnded) }
        shizuku.startListening()
    }

    override fun onDestroy() {
        shizuku.close()
        scope.cancel()
        super.onDestroy()
    }

    override fun onStartListening() {
        isListening = true
        showTile()
    }

    override fun onStopListening() {
        isListening = false
    }

    override fun onClick() {
        if (isLocked) unlockAndRun(::switchDns) else switchDns()
    }

    private fun switchDns() {
        if (changingFrom != null) return
        val mode = readMode()
        changingFrom = Mode(mode)
        showTile()
        scope.launch {
            shizuku.refresh()
            // Waiting for 80bee to finish could change the DNS long after the tap.
            val isBusy = (application as EightBeeApplication).commandLock.isLocked
            // If this tap started 80bee, it takes Shizuku a moment to answer.
            if (!isBusy && withTimeoutOrNull(SHIZUKU_WAIT_MS) { shizuku.isAvailableFlow.first { it } } != null) {
                dns.switchPrivateDns(mode, Settings.Global.getString(contentResolver, DeviceTweaksController.DNS_HOST_KEY))
            } else {
                changingFrom = null
                showTile()
                openApp()
            }
        }
    }

    private fun onChangeEnded(message: String) {
        val before = changingFrom ?: return
        changingFrom = null
        showTile()
        if (isListening && readMode() == before.value) {
            showDialog(
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(R.string.tool_private_dns_name)
                    .setMessage(message)
                    .setPositiveButton(R.string.action_close, null)
                    .create()
            )
        }
    }

    private fun readMode(): String? = Settings.Global.getString(contentResolver, DeviceTweaksController.DNS_MODE_KEY)

    private fun showTile() {
        val tile = qsTile ?: return
        val mode = readMode()
        val status = when {
            changingFrom != null -> getString(R.string.dns_tile_changing)
            mode == DeviceTweaksController.DNS_OFF -> getString(R.string.dns_tile_off)
            mode == DeviceTweaksController.DNS_HOSTNAME ->
                Settings.Global.getString(contentResolver, DeviceTweaksController.DNS_HOST_KEY)
            else -> getString(R.string.dns_tile_automatic) // also when it was never set
        }
        tile.state = if (mode == DeviceTweaksController.DNS_OFF) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = status
        } else {
            tile.label = getString(R.string.dns_tile_label_format, status)
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // the newer one needs Android 14
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private companion object {
        const val SHIZUKU_WAIT_MS = 2000L
    }
}
