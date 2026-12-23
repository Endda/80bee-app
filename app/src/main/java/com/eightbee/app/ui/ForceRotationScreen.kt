package com.eightbee.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.ScreenRotation
import com.eightbee.app.features.SettingPageController
import com.eightbee.app.features.SettingPageState
import com.eightbee.app.features.TweakStep

@Composable
fun ForceRotationScreen(
    controller: SettingPageController<ScreenRotation>,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    SettingPageScreen(controller, activeConnection, isExecuting) { state, enabled ->
        ForceRotationContent(state, enabled, onChange = controller::change, onBack = onBack)
    }
}

@Composable
fun ForceRotationContent(
    state: SettingPageState<ScreenRotation>,
    enabled: Boolean,
    onChange: (TweakStep) -> Unit,
    onBack: () -> Unit
) {
    SettingPageContent(
        state,
        title = stringResource(R.string.tool_force_rotation_name),
        introTitle = stringResource(R.string.rotation_card_title),
        introDescription = stringResource(R.string.rotation_card_desc),
        onBack = onBack
    ) { rotation ->
        val auto = stringResource(R.string.rotation_auto)
        ChoiceRow(
            title = stringResource(R.string.rotation_direction_title),
            description = stringResource(R.string.rotation_direction_desc),
            valueLabel = rotation.direction?.let { rotation.directionNames[it] } ?: auto,
            choices = (listOf(null) + rotation.directionNames.indices).map { direction ->
                Choice(direction?.let { rotation.directionNames[it] } ?: auto, isCurrent = direction == rotation.direction) {
                    onChange(rotation.directionStep(direction))
                }
            },
            enabled = enabled
        )
        SwitchRow(
            title = stringResource(R.string.rotation_apps_title),
            description = stringResource(R.string.rotation_apps_desc),
            checked = rotation.turnsEveryApp == true,
            onCheckedChange = { onChange(rotation.everyAppStep(it)) },
            enabled = enabled && rotation.turnsEveryApp != null,
            note = if (rotation.turnsEveryApp == null) stringResource(R.string.reason_android, "12") else null
        )
    }
}
