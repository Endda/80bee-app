package com.eightbee.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.features.DeviceTweaksController

@Composable
fun UiAdjustmentsScreen(controller: DeviceTweaksController, onBack: () -> Unit) {
    val settings by controller.settings.collectAsState()
    var customDpiText by remember { mutableStateOf("") }

    ToolScreenScaffold(
        title = stringResource(R.string.tool_ui_adjustments_name),
        onBack = onBack
    ) {
        ToolIntroCard(
            title = stringResource(R.string.ui_adj_card_title),
            description = stringResource(R.string.ui_adj_card_desc)
        )

        Spacer(modifier = Modifier.height(24.dp))

        ToolSectionHeader(
            stringResource(R.string.ui_adj_anim_header),
            stringResource(R.string.ui_adj_anim_state_format, settings.windowAnimationScale.toString()),
            subtitleColor = MaterialTheme.colorScheme.secondary
        )
        Spacer(modifier = Modifier.height(12.dp))

        ButtonRow(
            { modifier ->
                Button(
                    onClick = { controller.setAnimationScale(0.0f) },
                    modifier = modifier
                ) {
                    Text(stringResource(R.string.ui_adj_anim_off))
                }
            },
            { modifier ->
                Button(
                    onClick = { controller.setAnimationScale(0.5f) },
                    modifier = modifier
                ) {
                    Text(stringResource(R.string.ui_adj_anim_fast))
                }
            }
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = { controller.setAnimationScale(1.0f) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.ui_adj_anim_stock))
        }

        Spacer(modifier = Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(16.dp))

        ToolSectionHeader(
            stringResource(R.string.ui_adj_dpi_header),
            stringResource(R.string.ui_adj_dpi_desc)
        )
        Spacer(modifier = Modifier.height(16.dp))

        val parsedDpi = customDpiText.trim().toIntOrNull()
        val isDpiValid = parsedDpi != null && parsedDpi in 120..800
        val showDpiError = customDpiText.isNotBlank() && !isDpiValid

        OutlinedTextField(
            value = customDpiText,
            onValueChange = { customDpiText = it },
            label = { Text(stringResource(R.string.ui_adj_dpi_label)) },
            isError = showDpiError,
            supportingText = if (showDpiError) {
                { Text(stringResource(R.string.ui_adj_dpi_error)) }
            } else null,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))

        ButtonRow(
            { modifier ->
                Button(
                    onClick = {
                        if (parsedDpi != null && isDpiValid) {
                            controller.setDisplayDensity(parsedDpi)
                        }
                    },
                    modifier = modifier,
                    enabled = isDpiValid
                ) {
                    Text(stringResource(R.string.ui_adj_dpi_apply))
                }
            },
            { modifier ->
                FilledTonalButton(
                    onClick = {
                        controller.resetDisplayDensity()
                        customDpiText = ""
                    },
                    modifier = modifier
                ) {
                    Text(stringResource(R.string.ui_adj_dpi_reset))
                }
            }
        )
    }
}
