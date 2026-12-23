package com.eightbee.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.PhoneCheckController

@Composable
fun DeveloperCheckScreen(
    controller: PhoneCheckController,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    PhoneCheckScreen(controller, activeConnection, isExecuting) { state, enabled ->
        PhoneCheckContent(
            title = stringResource(R.string.tool_developer_check_name),
            introTitle = stringResource(R.string.developer_card_title),
            intro = stringResource(R.string.developer_card_desc),
            state = state,
            enabled = enabled,
            onStart = controller::start,
            onAction = controller::perform,
            onBack = onBack
        )
    }
}
