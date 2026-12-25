package com.eightbee.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.AppPickerState
import com.eightbee.app.features.BlockQuestion
import com.eightbee.app.features.BlockedApp
import com.eightbee.app.features.InternetBlockController
import com.eightbee.app.features.PhoneApp
import com.eightbee.app.features.SettingPageState

@Composable
fun InternetBlockScreen(
    controller: InternetBlockController,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    val state by controller.state.collectAsState()
    val pickerState by controller.picker.state.collectAsState()
    val question by controller.question.collectAsState()
    val connectionState = activeConnection?.connectionState?.collectAsState()?.value

    LaunchedEffect(activeConnection, connectionState) {
        controller.refresh()
        controller.picker.refresh()
    }

    question?.let { BlockDialog(it, onConfirm = controller::block, onDismiss = controller::dismissQuestion) }
    InternetBlockContent(
        state,
        pickerState,
        enabled = !isExecuting,
        onIncludeSystem = controller.picker::includeSystem,
        onPick = controller::pick,
        onUnblock = controller::unblock,
        onBlockAgain = controller::blockAgain,
        onBack = onBack
    )
}

/** The blocked apps, then the phone's apps to block one more. */
@Composable
fun InternetBlockContent(
    state: SettingPageState<List<BlockedApp>>,
    pickerState: AppPickerState,
    enabled: Boolean,
    onIncludeSystem: (Boolean) -> Unit,
    onPick: (PhoneApp) -> Unit,
    onUnblock: (List<BlockedApp>) -> Unit,
    onBlockAgain: () -> Unit,
    onBack: () -> Unit
) {
    AppPickerContent(
        title = stringResource(R.string.tool_internet_block_name),
        introTitle = stringResource(R.string.block_card_title),
        intro = stringResource(R.string.block_card_desc),
        state = pickerState,
        onIncludeSystem = onIncludeSystem,
        onPick = { if (enabled) onPick(it) },
        onBack = onBack
    ) {
        BlockOffer(state.content.orEmpty(), enabled, onBlockAgain, onUnblock)
        Spacer(modifier = Modifier.height(24.dp))
        ToolSectionHeader(stringResource(R.string.block_header))
        // Always here, because screen readers announce a change to existing text more reliably than new text.
        Text(
            state.status,
            modifier = Modifier.padding(vertical = 8.dp).announceChanges(),
            style = MaterialTheme.typography.bodyMedium
        )
        if (state.content?.isEmpty() == true) Text(stringResource(R.string.block_none), style = MaterialTheme.typography.bodyMedium)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            state.content?.forEach { app -> BlockedAppCard(app, enabled, onUnblock = { onUnblock(listOf(app)) }) }
        }
    }
}

/** Offers to block apps again after a restart has ended their block. Shows nothing if there are none. */
@Composable
fun BlockOffer(apps: List<BlockedApp>, enabled: Boolean, onBlockAgain: () -> Unit, onLeave: (List<BlockedApp>) -> Unit) {
    val ended = apps.filter { !it.isOn }
    if (ended.isEmpty()) return
    Column(modifier = Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AlertBanner(
            message = stringResource(R.string.block_offer_format, ended.joinToString { it.name }),
            tone = AlertTone.Info,
            title = stringResource(R.string.block_offer_title)
        )
        ButtonRow(
            { modifier -> Button(onClick = onBlockAgain, modifier = modifier, enabled = enabled) { Text(stringResource(R.string.block_again)) } },
            { modifier ->
                OutlinedButton(onClick = { onLeave(ended) }, modifier = modifier, enabled = enabled) { Text(stringResource(R.string.block_leave)) }
            }
        )
    }
}

@Composable
private fun BlockedAppCard(app: BlockedApp, enabled: Boolean, onUnblock: () -> Unit) {
    val action = stringResource(if (app.isOn) R.string.block_unblock else R.string.block_remove)
    val label = "$action ${app.name}"
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            SettingText(
                app.name,
                app.packageName.wrapLongNames(),
                note = if (app.isOn) null else stringResource(R.string.block_ended)
            )
            Spacer(modifier = Modifier.height(8.dp))
            FilledTonalButton(
                onClick = onUnblock,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
                enabled = enabled
            ) { Text(action) }
        }
    }
}

@Composable
fun BlockDialog(question: BlockQuestion, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val sharing = question.sharing.takeIf { it.isNotEmpty() }
        ?.let { stringResource(R.string.block_question_sharing_format, it.joinToString().wrapLongNames()) }
    ConfirmDialog(
        title = stringResource(R.string.block_question_format, question.app.name),
        message = listOfNotNull(stringResource(R.string.block_question_desc), sharing).joinToString("\n\n"),
        confirmLabel = stringResource(R.string.block_confirm),
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}
