package com.eightbee.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.eightbee.app.R
import com.eightbee.app.connection.WirelessAdbException.Reason
import com.eightbee.app.features.WirelessController
import com.eightbee.app.features.WirelessStep
import com.eightbee.app.features.WirelessUiState
import com.eightbee.app.features.isPairingCode
import com.eightbee.app.features.parseHostPort
import com.eightbee.app.features.parsePort

/** The third connection card: pair with another phone over Wireless debugging, or reconnect to the last one. */
@Composable
fun WirelessConnectCard(controller: WirelessController, modifier: Modifier = Modifier) {
    val state by controller.state.collectAsState()
    var showPairDialog by rememberSaveable { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    val withLocalNetwork = rememberLocalNetworkGate(onDenied = { permissionDenied = true })
    val runWithPermission: (() -> Unit) -> Unit = { action ->
        permissionDenied = false
        withLocalNetwork(action)
    }
    val errorRes = if (permissionDenied) R.string.wireless_error_permission else state.error?.let(::wirelessErrorRes)
    val needsPort = state.step as? WirelessStep.NeedsConnectPort

    LaunchedEffect(needsPort) {
        if (needsPort != null) showPairDialog = false
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = stringResource(R.string.connection_wireless_title), style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = stringResource(R.string.connection_wireless_desc))
            state.lastTarget?.let { target ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.connection_wireless_last, target.name, target.host),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (!showPairDialog && needsPort == null) {
                WirelessProgress(state)
                errorRes?.let { WirelessError(it) }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.lastTarget != null) {
                    Button(onClick = { runWithPermission(controller::reconnect) }, enabled = !state.isBusy) {
                        Text(stringResource(R.string.action_reconnect))
                    }
                }
                OutlinedButton(
                    onClick = {
                        permissionDenied = false
                        showPairDialog = true
                    },
                    enabled = !state.isBusy
                ) {
                    Text(stringResource(R.string.action_pair_device))
                }
            }
        }
    }

    if (showPairDialog) {
        PairDialog(
            state = state,
            errorRes = errorRes,
            onPair = { host, port, code -> runWithPermission { controller.pair(host, port, code) } },
            onDismiss = {
                controller.cancel()
                showPairDialog = false
            }
        )
    }
    needsPort?.let { step ->
        ConnectPortDialog(
            state = state,
            errorRes = errorRes,
            onConnect = { port -> runWithPermission { controller.connect(step.host, port) } },
            onDismiss = controller::cancel
        )
    }
}

@Composable
private fun PairDialog(
    state: WirelessUiState,
    @StringRes errorRes: Int?,
    onPair: (host: String, port: Int, code: String) -> Unit,
    onDismiss: () -> Unit
) {
    var address by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    val hostPort = parseHostPort(address)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wireless_pair_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.wireless_pair_steps))
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it.trim() },
                    label = { Text(stringResource(R.string.wireless_field_address)) },
                    placeholder = { Text(stringResource(R.string.wireless_field_address_hint)) },
                    singleLine = true,
                    enabled = !state.isBusy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { input -> code = input.filter { it in '0'..'9' }.take(6) },
                    label = { Text(stringResource(R.string.wireless_field_code)) },
                    singleLine = true,
                    enabled = !state.isBusy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
                WirelessProgress(state)
                errorRes?.let { WirelessError(it) }
            }
        },
        confirmButton = {
            Button(
                onClick = { hostPort?.let { (host, port) -> onPair(host, port, code) } },
                enabled = hostPort != null && isPairingCode(code) && !state.isBusy
            ) {
                Text(stringResource(R.string.action_pair))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun ConnectPortDialog(
    state: WirelessUiState,
    @StringRes errorRes: Int?,
    onConnect: (port: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var portText by rememberSaveable { mutableStateOf("") }
    // Accept the full "IP:port" too, since that's how the target shows it.
    val port = parsePort(portText) ?: parseHostPort(portText)?.second

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wireless_port_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                errorRes?.let { WirelessError(it) }
                Text(stringResource(R.string.wireless_port_body))
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.trim() },
                    label = { Text(stringResource(R.string.wireless_field_port)) },
                    singleLine = true,
                    enabled = !state.isBusy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                WirelessProgress(state)
            }
        },
        confirmButton = {
            Button(onClick = { port?.let(onConnect) }, enabled = port != null && !state.isBusy) {
                Text(stringResource(R.string.action_connect))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun WirelessProgress(state: WirelessUiState) {
    val statusRes = when (state.step) {
        WirelessStep.Pairing -> R.string.wireless_status_pairing
        WirelessStep.FindingPort -> R.string.wireless_status_finding_port
        WirelessStep.Connecting -> R.string.wireless_status_connecting
        else -> return
    }
    Row(
        modifier = Modifier.padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(stringResource(statusRes), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun WirelessError(@StringRes textRes: Int) {
    Text(
        text = stringResource(textRes),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@StringRes
private fun wirelessErrorRes(reason: Reason): Int = when (reason) {
    Reason.NO_KEY -> R.string.wireless_error_no_key
    Reason.PAIRING_FAILED -> R.string.wireless_error_pairing_failed
    Reason.PAIRING_REQUIRED -> R.string.wireless_error_pairing_required
    Reason.TIMED_OUT -> R.string.wireless_error_timed_out
    Reason.CONNECT_FAILED, Reason.NOT_CONNECTED -> R.string.wireless_error_connect_failed
}

/**
 * Android 17 blocks LAN sockets for apps targeting it until ACCESS_LOCAL_NETWORK (Nearby devices) is
 * granted. Returns a function that runs an action once the permission is in place.
 */
@Composable
private fun rememberLocalNetworkGate(onDenied: () -> Unit): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val currentOnDenied by rememberUpdatedState(onDenied)
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pending
        pending = null
        if (granted) action?.invoke() else currentOnDenied()
    }
    return { action ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pending = action
            launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else {
            action()
        }
    }
}
