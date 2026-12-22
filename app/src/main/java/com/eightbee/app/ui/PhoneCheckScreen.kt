package com.eightbee.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.CheckAction
import com.eightbee.app.features.CheckFinding
import com.eightbee.app.features.CheckQuestion
import com.eightbee.app.features.CheckResult
import com.eightbee.app.features.PhoneCheck
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PhoneCheckState
import com.eightbee.app.features.isShellReady

@Composable
fun UsedPhoneCheckScreen(
    controller: PhoneCheckController,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    PhoneCheckScreen(controller, activeConnection, isExecuting) { state, enabled ->
        PhoneCheckContent(
            title = stringResource(R.string.tool_used_phone_check_name),
            introTitle = stringResource(R.string.used_phone_card_title),
            intro = stringResource(R.string.used_phone_card_desc),
            state = state,
            enabled = enabled,
            onStart = controller::start,
            onAction = controller::perform,
            onBack = onBack
        )
    }
}

/** Gives [content] the page's results, and whether its checks can run now. */
@Composable
internal fun PhoneCheckScreen(
    controller: PhoneCheckController,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    content: @Composable (PhoneCheckState, Boolean) -> Unit
) {
    val state by controller.state.collectAsState()
    // Read again whenever the connection changes
    val isConnected = activeConnection?.connectionState?.collectAsState()?.value.let { activeConnection?.isShellReady == true }
    content(state, isConnected && !isExecuting)
}

/** A page of checks: what it does, a button to run them, and a card for each result. [note] goes above the button. */
@Composable
fun PhoneCheckContent(
    title: String,
    introTitle: String,
    intro: String,
    state: PhoneCheckState,
    enabled: Boolean,
    onStart: () -> Unit,
    onAction: (PhoneCheck, CheckAction) -> Unit,
    onBack: () -> Unit,
    note: @Composable () -> Unit = {}
) {
    // Belongs to these results: with another phone's, or newer ones, the question is gone.
    var asking by remember(state) { mutableStateOf<Pair<PhoneCheck, CheckAction>?>(null) }
    asking?.let { (check, action) ->
        action.question?.let { question ->
            CheckQuestionDialog(
                question,
                onConfirm = {
                    asking = null
                    onAction(check, action)
                },
                onDismiss = { asking = null }
            )
        }
    }
    ToolScreenScaffold(title = title, onBack = onBack) {
        ToolIntroCard(title = introTitle, description = intro)
        note()
        Spacer(modifier = Modifier.height(12.dp))
        Button(onClick = onStart, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
            Text(stringResource(R.string.check_run))
        }
        // Always here, because screen readers announce a change to existing text more reliably than new text.
        Text(
            state.status,
            modifier = Modifier.padding(vertical = 12.dp).announceChanges(),
            style = MaterialTheme.typography.bodyMedium
        )
        if (state.findings.isNotEmpty()) {
            ToolSectionHeader(stringResource(R.string.check_results_header))
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.findings.forEach { (check, finding) ->
                    FindingCard(check, finding, enabled) { action ->
                        if (action.question == null) onAction(check, action) else asking = check to action
                    }
                }
            }
        }
    }
}

private val INNER_DOT = Regex("(?<=\\w)\\.(?=\\w)")

/** Lets a long package name wrap after a dot (with an invisible zero-width space) instead of in the middle of a word. */
internal fun String.wrapAfterDots(): String = replace(INNER_DOT, ".\u200B")

@Composable
private fun CheckQuestionDialog(question: CheckQuestion, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(question.title.text().wrapAfterDots(), modifier = Modifier.heading()) },
        text = { Text(question.message.text(), modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.check_turn_off)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
private fun FindingCard(check: PhoneCheck, finding: CheckFinding, enabled: Boolean, onAction: (CheckAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (icon, color) = when (finding.result) {
        CheckResult.BAD -> Icons.Filled.Warning to colors.error
        CheckResult.WARN -> Icons.Filled.Warning to colors.tertiary
        CheckResult.UNKNOWN -> Icons.Filled.Info to colors.onSurfaceVariant
        CheckResult.GOOD -> Icons.Filled.CheckCircle to colors.primary
    }
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, contentDescription = null, tint = color)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(check.titleRes), modifier = Modifier.heading(), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(finding.result.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = color
                )
                Text(finding.summary.text(), style = MaterialTheme.typography.bodyMedium)
                finding.details.forEach {
                    Text(it.text().wrapAfterDots(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                finding.actions.forEach { action ->
                    FilledTonalButton(onClick = { onAction(action) }, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
                        Text(action.label.text().wrapAfterDots(), textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}
