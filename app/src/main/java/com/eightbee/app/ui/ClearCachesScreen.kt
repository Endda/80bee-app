package com.eightbee.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.ClearCachesController
import com.eightbee.app.features.ClearCachesState
import com.eightbee.app.features.formatBytes
import com.eightbee.app.features.isShellReady

@Composable
fun ClearCachesScreen(
    controller: ClearCachesController,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    val state by controller.state.collectAsState()
    val connectionState = activeConnection?.connectionState?.collectAsState()?.value

    LaunchedEffect(activeConnection, connectionState) { controller.refresh() }

    ClearCachesContent(state, enabled = activeConnection?.isShellReady == true && !isExecuting, onClear = controller::clear, onBack = onBack)
}

@Composable
fun ClearCachesContent(state: ClearCachesState, enabled: Boolean, onClear: () -> Unit, onBack: () -> Unit) {
    ToolScreenScaffold(title = stringResource(R.string.tool_clear_caches_name), onBack = onBack) {
        ToolIntroCard(title = stringResource(R.string.clear_caches_card_title), description = stringResource(R.string.clear_caches_card_desc))
        Text(
            state.space?.let { stringResource(R.string.clear_caches_space_format, formatBytes(it.free), formatBytes(it.total)) }.orEmpty(),
            modifier = Modifier.padding(vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium
        )
        Button(onClick = onClear, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
            Text(stringResource(R.string.clear_caches_button))
        }
        // Always here, because screen readers announce a change to existing text more reliably than new text.
        Text(
            state.status,
            modifier = Modifier.padding(vertical = 12.dp).announceChanges(),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}
