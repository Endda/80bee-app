package com.eightbee.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.features.DeviceTweaksController
import com.eightbee.app.features.PrivateDnsServer

@Composable
fun DnsToggleScreen(controller: DeviceTweaksController, onBack: () -> Unit) {
    val settings by controller.settings.collectAsState()
    var customDnsHost by remember { mutableStateOf("") }

    ToolScreenScaffold(
        title = stringResource(R.string.tool_private_dns_name),
        onBack = onBack
    ) {
        ToolIntroCard(
            title = stringResource(R.string.dns_card_title),
            description = stringResource(R.string.dns_card_desc)
        )

        Spacer(modifier = Modifier.height(24.dp))

        val currentModeLabel = when (settings.privateDnsMode) {
            "off" -> stringResource(R.string.dns_mode_off)
            "opportunistic" -> stringResource(R.string.dns_mode_auto)
            "hostname" -> stringResource(R.string.dns_mode_hostname_format, settings.privateDnsHostname)
            else -> stringResource(R.string.dns_mode_unknown)
        }
        ToolSectionHeader(
            stringResource(R.string.dns_current_mode_header),
            currentModeLabel,
            subtitleColor = MaterialTheme.colorScheme.secondary
        )

        Spacer(modifier = Modifier.height(16.dp))

        ToolSectionHeader(stringResource(R.string.dns_presets_header))
        Spacer(modifier = Modifier.height(8.dp))

        ButtonRow(
            { modifier ->
                Button(
                    onClick = { controller.setPrivateDnsOff() },
                    modifier = modifier,
                    enabled = settings.privateDnsMode != "off"
                ) {
                    Text(stringResource(R.string.dns_turn_off))
                }
            },
            { modifier ->
                Button(
                    onClick = { controller.setPrivateDnsAuto() },
                    modifier = modifier,
                    enabled = settings.privateDnsMode != "opportunistic"
                ) {
                    Text(stringResource(R.string.dns_auto_mode))
                }
            }
        )

        Spacer(modifier = Modifier.height(12.dp))

        val serverButtons = PrivateDnsServer.entries.map<PrivateDnsServer, @Composable (Modifier) -> Unit> { server ->
            { modifier ->
                FilledTonalButton(
                    onClick = { controller.setPrivateDnsHostname(server.host) },
                    modifier = modifier,
                    enabled = settings.privateDnsHostname != server.host || settings.privateDnsMode != "hostname"
                ) {
                    Text(stringResource(server.labelRes))
                }
            }
        }
        ButtonRow(*serverButtons.toTypedArray())

        Spacer(modifier = Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(16.dp))

        ToolSectionHeader(
            stringResource(R.string.dns_custom_header),
            stringResource(R.string.dns_custom_desc)
        )
        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = customDnsHost,
            onValueChange = { customDnsHost = it },
            label = { Text(stringResource(R.string.dns_custom_label)) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))

        val hostIsValid = DeviceTweaksController.isValidPrivateDnsHost(customDnsHost)
        Button(
            onClick = { controller.setPrivateDnsHostname(customDnsHost) },
            modifier = Modifier.fillMaxWidth(),
            enabled = hostIsValid
        ) {
            Text(stringResource(R.string.dns_apply_custom))
        }
    }
}
