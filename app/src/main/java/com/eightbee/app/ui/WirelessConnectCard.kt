package com.eightbee.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlin.math.floor
import com.eightbee.app.R
import com.eightbee.app.connection.WirelessAdbException.Reason
import com.eightbee.app.features.WirelessController
import com.eightbee.app.features.WirelessStep
import com.eightbee.app.features.WirelessUiState
import com.eightbee.app.features.isPairingCode
import com.eightbee.app.features.parseHostPort
import com.eightbee.app.features.parsePort

/** The Wireless bento card: pair with another phone over Wireless debugging, or reconnect to the last one. */
@Composable
internal fun WirelessConnectCard(
    controller: WirelessController,
    palette: ConsolePalette,
    modifier: Modifier = Modifier
) {
    val state by controller.state.collectAsState()
    var showQrDialog by rememberSaveable { mutableStateOf(false) }
    var showPairDialog by rememberSaveable { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    val withLocalNetwork = rememberLocalNetworkGate(onDenied = { permissionDenied = true })
    val runWithPermission: (() -> Unit) -> Unit = { action ->
        permissionDenied = false
        withLocalNetwork(action)
    }
    val errorRes = if (permissionDenied) R.string.wireless_error_permission else state.error?.let(::wirelessErrorRes)
    val needsPort = state.step as? WirelessStep.NeedsConnectPort

    val startQr = {
        runWithPermission {
            showQrDialog = true
            controller.pairWithQr()
        }
    }

    LaunchedEffect(needsPort) {
        if (needsPort != null) {
            showPairDialog = false
            showQrDialog = false
        }
    }
    // A QR dialog left open from before the app connected (or was recreated) has nothing to show.
    LaunchedEffect(showQrDialog, state.step, state.error) {
        if (showQrDialog && state.step == WirelessStep.Idle && state.error == null) showQrDialog = false
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(
            width = 1.dp,
            color = if (state.isBusy) palette.accent.copy(alpha = 0.45f) else palette.border
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                WifiGlyph(
                    tint = if (state.isBusy || state.lastTarget != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    size = 22.dp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.connection_wireless_title),
                    modifier = Modifier.heading(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.connection_wireless_tag),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = state.lastTarget?.let { target ->
                        stringResource(R.string.connection_wireless_last_short, target.name, target.host)
                    } ?: stringResource(R.string.connection_wireless_desc_short),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!showPairDialog && !showQrDialog && needsPort == null) {
                    WirelessProgress(state)
                    errorRes?.let { WirelessError(it) }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (state.lastTarget != null) {
                    FilledTonalButton(
                        onClick = { runWithPermission(controller::reconnect) },
                        enabled = !state.isBusy,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.action_reconnect),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = startQr,
                        enabled = !state.isBusy,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.action_pair_device),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = startQr,
                        enabled = !state.isBusy,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.action_pair_device),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (showQrDialog) {
        QrPairDialog(
            state = state,
            errorRes = errorRes,
            onRetry = startQr,
            onUseCode = {
                controller.cancel()
                showQrDialog = false
                showPairDialog = true
            },
            onDismiss = {
                controller.cancel()
                showQrDialog = false
            }
        )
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
private fun QrPairDialog(
    state: WirelessUiState,
    @StringRes errorRes: Int?,
    onRetry: () -> Unit,
    onUseCode: () -> Unit,
    onDismiss: () -> Unit
) {
    val step = state.step
    val canRetry = step == WirelessStep.ScanTimedOut || (step == WirelessStep.Idle && errorRes != null)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wireless_qr_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (step is WirelessStep.WaitingForScan) {
                    Text(stringResource(R.string.wireless_qr_steps))
                    QrCode(step.qr.qrText, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
                WirelessProgress(state)
                if (step == WirelessStep.ScanTimedOut) WirelessError(R.string.wireless_qr_timed_out)
                errorRes?.let { WirelessError(it) }
                if (step is WirelessStep.WaitingForScan || canRetry) {
                    TextButton(onClick = onUseCode) { Text(stringResource(R.string.action_use_pairing_code)) }
                }
            }
        },
        confirmButton = {
            if (canRetry) Button(onClick = onRetry) { Text(stringResource(R.string.action_try_again)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

/** Dark modules on white whatever the theme, with a quiet zone, so the target's camera can read it. */
@Composable
private fun QrCode(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { Encoder.encode(text, ErrorCorrectionLevel.M).matrix }
    val description = stringResource(R.string.wireless_qr_image)
    Canvas(
        modifier = modifier
            .size(240.dp)
            .background(Color.White)
            .padding(24.dp)
            .semantics { contentDescription = description }
    ) {
        // Whole-pixel modules, so neighbouring squares don't leave hairline gaps.
        val cell = floor(size.minDimension / matrix.width)
        val origin = (size.minDimension - cell * matrix.width) / 2
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y).toInt() == 1) {
                    drawRect(Color.Black, Offset(origin + x * cell, origin + y * cell), Size(cell, cell))
                }
            }
        }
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
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
        is WirelessStep.WaitingForScan -> R.string.wireless_status_waiting_scan
        WirelessStep.Pairing -> R.string.wireless_status_pairing
        WirelessStep.FindingPort -> R.string.wireless_status_finding_port
        WirelessStep.Connecting -> R.string.wireless_status_connecting
        else -> return
    }
    Row(
        modifier = Modifier.padding(top = 8.dp).announceChanges(),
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
        modifier = Modifier.padding(top = 8.dp).announceChanges()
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
