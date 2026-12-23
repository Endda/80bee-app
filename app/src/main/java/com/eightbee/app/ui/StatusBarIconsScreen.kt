package com.eightbee.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.SettingPageController
import com.eightbee.app.features.SettingPageState
import com.eightbee.app.features.StatusBarIcons
import com.eightbee.app.features.TweakStep

@Composable
fun StatusBarIconsScreen(
    controller: SettingPageController<StatusBarIcons>,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    SettingPageScreen(controller, activeConnection, isExecuting) { state, enabled ->
        StatusBarIconsContent(state, enabled, onChange = controller::change, onBack = onBack)
    }
}

/** A switch for each icon, on while it's shown. */
@Composable
fun StatusBarIconsContent(
    state: SettingPageState<StatusBarIcons>,
    enabled: Boolean,
    onChange: (TweakStep) -> Unit,
    onBack: () -> Unit
) {
    SettingPageContent(
        state,
        title = stringResource(R.string.tool_status_bar_icons_name),
        introTitle = stringResource(R.string.status_icons_card_title),
        introDescription = stringResource(R.string.status_icons_card_desc),
        onBack = onBack
    ) { icons ->
        icons.offered.forEach { icon ->
            SwitchRow(
                title = stringResource(icon.titleRes),
                description = null,
                checked = icons.isShown(icon),
                onCheckedChange = { onChange(icons.step(icon, show = it)) },
                enabled = enabled
            )
        }
    }
}
