package com.eightbee.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.DefaultAppsController
import com.eightbee.app.features.DefaultAppsState
import com.eightbee.app.features.DefaultRole
import com.eightbee.app.features.PhoneApp
import com.eightbee.app.features.RoleState

@Composable
fun DefaultAppsScreen(
    controller: DefaultAppsController,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    val state by controller.state.collectAsState()
    val connectionState = activeConnection?.connectionState?.collectAsState()?.value

    LaunchedEffect(activeConnection, connectionState) { controller.refresh() }

    DefaultAppsContent(state, enabled = !isExecuting, onChoose = controller::choose, onBack = onBack)
}

/** The phone's roles, each with a list of apps. It asks before an app gets a role that shows it private things. */
@Composable
fun DefaultAppsContent(
    state: DefaultAppsState,
    enabled: Boolean,
    onChoose: (DefaultRole, PhoneApp?) -> Unit,
    onBack: () -> Unit
) {
    // Belongs to these roles: with another phone's, the question is gone.
    var asking by remember(state.roles) { mutableStateOf<Pair<DefaultRole, PhoneApp>?>(null) }
    asking?.let { (role, app) ->
        TrustDialog(
            role,
            app,
            onConfirm = {
                asking = null
                onChoose(role, app)
            },
            onDismiss = { asking = null }
        )
    }

    ToolScreenScaffold(title = stringResource(R.string.tool_default_apps_name), onBack = onBack) {
        ToolIntroCard(title = stringResource(R.string.default_apps_card_title), description = stringResource(R.string.default_apps_card_desc))
        // Always here, because screen readers announce a change to existing text more reliably than new text.
        Text(
            state.status,
            modifier = Modifier.padding(vertical = 12.dp).announceChanges(),
            style = MaterialTheme.typography.bodyMedium
        )
        state.roles.orEmpty().forEach { shown ->
            RoleRow(shown, enabled) { app ->
                if (app != null && shown.role.questionRes != null) asking = shown.role to app else onChoose(shown.role, app)
            }
        }
    }
}

@Composable
private fun RoleRow(state: RoleState, enabled: Boolean, onPick: (PhoneApp?) -> Unit) {
    val none = stringResource(R.string.default_apps_none)
    val description = stringResource(state.role.descriptionRes)
    val hasChoice = state.choices.size > 1
    ChoiceRow(
        title = stringResource(state.role.titleRes),
        description = if (hasChoice) description else "$description\n${stringResource(R.string.default_apps_only_one)}",
        valueLabel = state.current?.name ?: none,
        choices = state.choices.map { app ->
            Choice(app?.name ?: none, isCurrent = app == state.current, detail = app?.packageName?.wrapAfterDots()) { onPick(app) }
        },
        enabled = enabled && hasChoice
    )
}

@Composable
private fun TrustDialog(role: DefaultRole, app: PhoneApp, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val risk = role.riskRes?.let { stringResource(it) }
    ConfirmDialog(
        title = role.questionRes?.let { stringResource(it, app.name) }.orEmpty(),
        message = listOfNotNull(risk, stringResource(R.string.default_apps_question_note)).joinToString("\n\n"),
        confirmLabel = stringResource(R.string.default_apps_use),
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}
