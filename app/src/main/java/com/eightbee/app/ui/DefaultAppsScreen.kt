package com.eightbee.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.DefaultRole
import com.eightbee.app.features.PhoneApp
import com.eightbee.app.features.RoleState
import com.eightbee.app.features.SettingPageController
import com.eightbee.app.features.SettingPageState
import com.eightbee.app.features.TweakStep

@Composable
fun DefaultAppsScreen(
    controller: SettingPageController<List<RoleState>>,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    SettingPageScreen(controller, activeConnection, isExecuting) { state, enabled ->
        DefaultAppsContent(state, enabled, onChange = controller::change, onBack = onBack)
    }
}

/** The phone's roles, each with a list of apps. It asks before an app gets a role that shows it private things. */
@Composable
fun DefaultAppsContent(
    state: SettingPageState<List<RoleState>>,
    enabled: Boolean,
    onChange: (TweakStep) -> Unit,
    onBack: () -> Unit
) {
    // Belongs to these roles: with another phone's, the question is gone.
    var asking by remember(state.content) { mutableStateOf<Pair<RoleState, PhoneApp>?>(null) }
    asking?.let { (shown, app) ->
        TrustDialog(
            shown.role,
            app,
            onConfirm = {
                asking = null
                onChange(shown.step(app))
            },
            onDismiss = { asking = null }
        )
    }

    SettingPageContent(
        state,
        title = stringResource(R.string.tool_default_apps_name),
        introTitle = stringResource(R.string.default_apps_card_title),
        introDescription = stringResource(R.string.default_apps_card_desc),
        onBack = onBack
    ) { roles ->
        roles.forEach { shown ->
            RoleRow(shown, enabled) { app ->
                if (app != null && shown.role.questionRes != null) asking = shown to app else onChange(shown.step(app))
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
