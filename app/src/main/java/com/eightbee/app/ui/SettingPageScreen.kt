package com.eightbee.app.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.SettingPageController
import com.eightbee.app.features.SettingPageState

/** Reads the phone when the page opens or the connection changes. [content] is usually a [SettingPageContent]. */
@Composable
fun <T : Any> SettingPageScreen(
    controller: SettingPageController<T>,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    content: @Composable (state: SettingPageState<T>, enabled: Boolean) -> Unit
) {
    val state by controller.state.collectAsState()
    val connectionState = activeConnection?.connectionState?.collectAsState()?.value

    LaunchedEffect(activeConnection, connectionState) { controller.refresh() }

    content(state, !isExecuting)
}

/** An introduction, a status line, and the [controls] once the phone has been read. */
@Composable
fun <T : Any> SettingPageContent(
    state: SettingPageState<T>,
    title: String,
    introTitle: String,
    introDescription: String,
    onBack: () -> Unit,
    controls: @Composable ColumnScope.(T) -> Unit
) {
    ToolScreenScaffold(title = title, onBack = onBack) {
        ToolIntroCard(title = introTitle, description = introDescription)
        // Always here, because screen readers announce a change to existing text more reliably than new text.
        Text(
            state.status,
            modifier = Modifier.padding(vertical = 12.dp).announceChanges(),
            style = MaterialTheme.typography.bodyMedium
        )
        state.content?.let { controls(it) }
    }
}
