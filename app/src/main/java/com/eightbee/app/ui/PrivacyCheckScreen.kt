package com.eightbee.app.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.CheckAction
import com.eightbee.app.features.PhoneCheck
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PhoneCheckState

private const val STALKERWARE_HELP_URL = "https://stopstalkerware.org/"

@Composable
fun PrivacyCheckScreen(
    controller: PhoneCheckController,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    PhoneCheckScreen(controller, activeConnection, isExecuting) { state, enabled ->
        PrivacyCheckContent(state, enabled, controller::start, controller::perform, onBack)
    }
}

@Composable
fun PrivacyCheckContent(
    state: PhoneCheckState,
    enabled: Boolean,
    onStart: () -> Unit,
    onAction: (PhoneCheck, CheckAction) -> Unit,
    onBack: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    PhoneCheckContent(
        title = stringResource(R.string.tool_privacy_check_name),
        introTitle = stringResource(R.string.privacy_card_title),
        intro = stringResource(R.string.privacy_card_desc),
        state = state,
        enabled = enabled,
        onStart = onStart,
        onAction = onAction,
        onBack = onBack
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        AlertBanner(
            message = stringResource(R.string.privacy_safety_desc),
            tone = AlertTone.Info,
            title = stringResource(R.string.privacy_safety_title)
        )
        OutlinedButton(onClick = { uriHandler.openUri(STALKERWARE_HELP_URL) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.privacy_safety_help))
        }
    }
}
