package com.eightbee.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.Screen
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.Closings
import com.eightbee.app.features.WhyAppsCloseController
import com.eightbee.app.features.WhyAppsCloseState
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun WhyAppsCloseScreen(
    controller: WhyAppsCloseController,
    activeConnection: ConnectionManager?,
    onOpen: (Screen) -> Unit,
    onBack: () -> Unit
) {
    val state by controller.state.collectAsState()
    val pickerState by controller.picker.state.collectAsState()
    val connectionState = activeConnection?.connectionState?.collectAsState()?.value
    // Keeps the list's search and scroll position while an app is open.
    val listState = rememberSaveableStateHolder()

    LaunchedEffect(activeConnection, connectionState) { controller.refresh() }
    BackHandler(enabled = state.app != null, onBack = controller::close)

    if (state.app == null) {
        listState.SaveableStateProvider("apps") {
            AppPickerContent(
                title = stringResource(R.string.tool_why_apps_close_name),
                introTitle = stringResource(R.string.closings_card_title),
                intro = stringResource(R.string.closings_card_desc),
                state = state.problem?.let { pickerState.copy(apps = null, problem = it) } ?: pickerState,
                onIncludeSystem = controller.picker::includeSystem,
                onPick = controller::open,
                onBack = onBack
            ) {
                Spacer(modifier = Modifier.height(12.dp))
                RefreshButton(state, controller::refresh)
            }
        }
    } else {
        WhyAppsCloseContent(state, onRefresh = controller::refresh, onOpen = onOpen, onBack = controller::close)
    }
}

/** Why the chosen app closed, worst first, and the tools that can help. */
@Composable
fun WhyAppsCloseContent(state: WhyAppsCloseState, onRefresh: () -> Unit, onOpen: (Screen) -> Unit, onBack: () -> Unit) {
    val app = state.app ?: return
    val closings = state.closings
    ToolScreenScaffold(title = app.name, onBack = onBack) {
        Text(
            app.packageName.wrapAfterDots(),
            modifier = Modifier.announceAs(app.name),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Always here, because screen readers announce a change to existing text more reliably than new text.
        Text(
            when {
                state.problem != null -> state.problem
                closings == null -> stringResource(R.string.closings_reading)
                closings.isEmpty() -> stringResource(R.string.closings_none)
                else -> ""
            },
            modifier = Modifier.padding(vertical = 12.dp).announceChanges(),
            style = MaterialTheme.typography.bodyMedium
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { closings?.forEach { ClosingsCard(it) } }
        Spacer(modifier = Modifier.height(12.dp))
        RefreshButton(state, onRefresh)
        HorizontalDivider(modifier = Modifier.padding(top = 24.dp, bottom = 16.dp))
        ToolSectionHeader(stringResource(R.string.closings_help_header), stringResource(R.string.closings_help_desc))
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(onClick = { onOpen(Screen.AppPermissions) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.closings_open_permissions))
        }
        OutlinedButton(onClick = { onOpen(Screen.DeveloperCheck) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.closings_open_developer))
        }
    }
}

/** Off while the phone is being read. */
@Composable
private fun RefreshButton(state: WhyAppsCloseState, onRefresh: () -> Unit) {
    FilledTonalButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth(), enabled = state.record != null || state.problem != null) {
        Text(stringResource(R.string.closings_refresh))
    }
}

@Composable
private fun ClosingsCard(found: Closings) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(found.kind.titleRes), modifier = Modifier.heading(), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    R.string.closings_last_format,
                    found.timesText.text(),
                    found.last.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
                ),
                style = MaterialTheme.typography.labelLarge
            )
            Text(stringResource(found.kind.textRes), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
