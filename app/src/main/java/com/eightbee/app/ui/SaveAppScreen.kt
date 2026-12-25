package com.eightbee.app.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.AppFiles
import com.eightbee.app.features.DocumentDestination
import com.eightbee.app.features.SaveAppController
import com.eightbee.app.features.SaveAppState
import com.eightbee.app.features.formatBytes

@Composable
fun SaveAppScreen(
    controller: SaveAppController,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    val state by controller.state.collectAsState()
    val pickerState by controller.picker.state.collectAsState()
    val connectionState = activeConnection?.connectionState?.collectAsState()?.value
    // Keeps the list's search and scroll position while an app is open.
    val listState = rememberSaveableStateHolder()
    val resolver = LocalContext.current.contentResolver
    var hasNoPicker by remember { mutableStateOf(false) }
    val chooseFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(state.files?.mimeType ?: "application/octet-stream")
    ) { uri -> if (uri != null) controller.save(DocumentDestination(resolver, uri)) }

    LaunchedEffect(activeConnection, connectionState) { controller.picker.refresh() }
    BackHandler(enabled = state.app != null, onBack = controller::close)

    val app = state.app
    if (app == null) {
        listState.SaveableStateProvider("apps") {
            AppPickerContent(
                title = stringResource(R.string.tool_save_app_name),
                introTitle = stringResource(R.string.save_app_card_title),
                intro = stringResource(R.string.save_app_card_desc),
                state = pickerState,
                onIncludeSystem = controller.picker::includeSystem,
                onPick = controller::open,
                onBack = onBack
            )
        }
    } else {
        SaveAppContent(
            state = if (hasNoPicker) state.copy(status = stringResource(R.string.save_app_no_picker)) else state,
            enabled = !isExecuting,
            onSave = { files ->
                try {
                    chooseFile.launch(files.fileName(app.packageName))
                } catch (_: ActivityNotFoundException) {
                    hasNoPicker = true
                }
            },
            onBack = controller::close
        )
    }
}

/** What will be saved of the chosen app, and how that's going. */
@Composable
fun SaveAppContent(state: SaveAppState, enabled: Boolean, onSave: (AppFiles) -> Unit, onBack: () -> Unit) {
    val app = state.app ?: return
    ToolScreenScaffold(title = app.name, onBack = onBack) {
        Text(
            app.packageName.wrapLongNames(),
            modifier = Modifier.announceAs(app.name),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        state.files?.let { files ->
            Spacer(modifier = Modifier.height(12.dp))
            Text(describe(files), style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = { onSave(files) }, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
                Text(stringResource(R.string.save_app_button))
            }
        }
        // Always here, because screen readers announce a change to existing text more reliably than new text.
        Text(
            state.status,
            modifier = Modifier.padding(vertical = 12.dp).announceChanges(),
            style = MaterialTheme.typography.bodyMedium
        )
        state.percent?.let { percent ->
            val label = stringResource(R.string.save_app_progress)
            LinearProgressIndicator(
                progress = { percent / 100f },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }
            )
        }
        if (state.files != null) {
            Text(
                stringResource(R.string.save_app_note),
                modifier = Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun describe(files: AppFiles): String {
    val size = formatBytes(files.size)
    val about = if (files.version.isEmpty()) stringResource(R.string.save_app_size_format, size)
    else stringResource(R.string.save_app_version_size_format, files.version, size)
    return if (files.isSplit) "$about ${stringResource(R.string.save_app_parts_format, files.parts.size)}" else about
}
