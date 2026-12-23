package com.eightbee.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.CheckAction
import com.eightbee.app.features.PhoneCheck
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PhoneCheckState

@Composable
fun PlayRepairScreen(
    controller: PhoneCheckController,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onOpenClearCaches: () -> Unit,
    onBack: () -> Unit
) {
    PhoneCheckScreen(controller, activeConnection, isExecuting) { state, enabled ->
        PlayRepairContent(state, enabled, controller::start, controller::perform, onOpenClearCaches, onBack)
    }
}

@Composable
fun PlayRepairContent(
    state: PhoneCheckState,
    enabled: Boolean,
    onStart: () -> Unit,
    onAction: (PhoneCheck, CheckAction) -> Unit,
    onOpenClearCaches: () -> Unit,
    onBack: () -> Unit
) {
    PhoneCheckContent(
        title = stringResource(R.string.tool_play_repair_name),
        introTitle = stringResource(R.string.play_repair_card_title),
        intro = stringResource(R.string.play_repair_card_desc),
        state = state,
        enabled = enabled,
        onStart = onStart,
        onAction = onAction,
        onBack = onBack,
        footer = {
            HorizontalDivider(modifier = Modifier.padding(top = 24.dp, bottom = 16.dp))
            ToolSectionHeader(stringResource(R.string.play_repair_caches_header), stringResource(R.string.play_repair_caches_desc))
            OutlinedButton(onClick = onOpenClearCaches, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.play_repair_caches_open))
            }
        }
    )
}
