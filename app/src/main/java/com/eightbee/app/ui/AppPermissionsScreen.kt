package com.eightbee.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.AppAction
import com.eightbee.app.features.AppPermissionsController
import com.eightbee.app.features.AppPermissionsState

private const val BRAND_GUIDES_URL = "https://dontkillmyapp.com/"

@Composable
fun AppPermissionsScreen(
    controller: AppPermissionsController,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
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
                title = stringResource(R.string.tool_app_permissions_name),
                introTitle = stringResource(R.string.app_permissions_card_title),
                intro = stringResource(R.string.app_permissions_card_desc),
                state = pickerState,
                onIncludeSystem = controller.picker::includeSystem,
                onPick = controller::open,
                onBack = onBack
            )
        }
    } else {
        AppPermissionsContent(state, enabled = !isExecuting, onChange = controller::change, onBack = controller::close)
    }
}

/** The chosen app's switches. Special permissions are asked about before they're given. */
@Composable
fun AppPermissionsContent(
    state: AppPermissionsState,
    enabled: Boolean,
    onChange: (Collection<AppAction>, Boolean) -> Unit,
    onBack: () -> Unit
) {
    val app = state.app ?: return
    var asking by remember(app) { mutableStateOf(emptyList<AppAction>()) }
    if (asking.isNotEmpty()) {
        AllowDialog(
            app.name,
            asking,
            onConfirm = {
                onChange(asking, true)
                asking = emptyList()
            },
            onDismiss = { asking = emptyList() }
        )
    }

    ToolScreenScaffold(title = app.name, onBack = onBack) {
        Text(
            app.packageName.wrapAfterDots(),
            modifier = Modifier.announceAs(app.name),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Always here, because screen readers announce a change to existing text more reliably than new text.
        Text(
            state.status,
            modifier = Modifier.padding(vertical = 12.dp).announceChanges(),
            style = MaterialTheme.typography.bodyMedium
        )
        state.actions?.let { actions ->
            val (special, keepRunning) = actions.toList().partition { (action) -> action.isSpecial }
            KeepRunningSection(keepRunning.toMap(), enabled, onChange)
            HorizontalDivider(modifier = Modifier.padding(top = 24.dp, bottom = 16.dp))
            SpecialSection(app.name, special.toMap(), state.needed, enabled, onAllow = { asking = it }, onTurnOff = { onChange(listOf(it), false) })
        }
    }
}

@Composable
private fun KeepRunningSection(
    actions: Map<AppAction, Boolean>,
    enabled: Boolean,
    onChange: (Collection<AppAction>, Boolean) -> Unit
) {
    val uriHandler = LocalUriHandler.current
    ToolSectionHeader(stringResource(R.string.app_keep_header), stringResource(R.string.app_keep_desc))
    TextButton(onClick = { uriHandler.openUri(BRAND_GUIDES_URL) }) { Text(stringResource(R.string.app_keep_brands)) }
    actions.forEach { (action, isOn) ->
        SwitchRow(
            title = stringResource(action.titleRes),
            description = stringResource(action.descriptionRes),
            checked = isOn,
            onCheckedChange = { onChange(listOf(action), it) },
            enabled = enabled
        )
    }
    if (actions.size > 1) {
        SectionButton(stringResource(R.string.app_keep_all), enabled && false in actions.values) { onChange(actions.keys, true) }
    }
}

@Composable
private fun SpecialSection(
    appName: String,
    actions: Map<AppAction, Boolean>,
    needed: Set<AppAction>,
    enabled: Boolean,
    onAllow: (List<AppAction>) -> Unit,
    onTurnOff: (AppAction) -> Unit
) {
    ToolSectionHeader(
        stringResource(R.string.app_special_header),
        stringResource(if (actions.isEmpty()) R.string.app_special_none else R.string.app_special_desc)
    )
    actions.forEach { (action, isOn) ->
        val description = stringResource(action.descriptionRes)
        SwitchRow(
            title = stringResource(action.titleRes),
            description = if (action in needed) "$description\n${stringResource(R.string.app_special_needed_format, appName)}" else description,
            checked = isOn,
            onCheckedChange = { if (it) onAllow(listOf(action)) else onTurnOff(action) },
            enabled = enabled
        )
    }
    if (needed.isNotEmpty()) {
        val missing = needed.filter { actions[it] == false }
        SectionButton(stringResource(R.string.app_special_all), enabled && missing.isNotEmpty()) { onAllow(missing) }
    }
}

@Composable
private fun SectionButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Spacer(modifier = Modifier.height(8.dp))
    FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), enabled = enabled) { Text(label) }
}

@Composable
private fun AllowDialog(appName: String, actions: List<AppAction>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val single = actions.singleOrNull()
    val title = single?.questionRes?.let { stringResource(it, appName) }
        ?: stringResource(R.string.app_special_question_many_format, appName, actions.size)
    val risks = actions.map { action ->
        val description = stringResource(action.descriptionRes)
        if (action == single) description else "${stringResource(action.titleRes)}: $description"
    }
    ConfirmDialog(
        title = title,
        message = (risks + stringResource(R.string.app_special_question_note)).joinToString("\n\n"),
        confirmLabel = stringResource(R.string.app_special_allow),
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}
