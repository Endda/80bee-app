package com.eightbee.app.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.features.SavedTweak
import com.eightbee.app.features.UndoController
import com.eightbee.app.features.UndoState
import com.eightbee.app.features.UndoStep

@Composable
fun UndoList(controller: UndoController, isExecuting: Boolean, modifier: Modifier = Modifier) {
    val state by controller.state.collectAsState()

    // Also when a command finishes, since it may have changed a setting.
    LaunchedEffect(isExecuting) {
        if (!isExecuting) controller.refresh()
    }

    UndoListContent(state, enabled = !isExecuting, onUndo = controller::undo, modifier)
}

@Composable
fun UndoListContent(state: UndoState, enabled: Boolean, onUndo: (List<UndoStep>) -> Unit, modifier: Modifier = Modifier) {
    val steps = state.steps.orEmpty()
    val undoable = steps.filter { it.undoable.isNotEmpty() }
    // Closes if the list changes, for example because the phone was unplugged.
    var confirmAll by remember(steps) { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(
            stringResource(R.string.undo_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Always here, because screen readers announce a change to existing text more reliably than new text.
        Text(
            state.result.orEmpty(),
            modifier = Modifier.padding(vertical = 8.dp).announceChanges(),
            style = MaterialTheme.typography.bodyMedium
        )
        if (steps.isEmpty()) {
            val emptyText = state.problem ?: if (state.steps != null) stringResource(R.string.undo_empty) else ""
            Text(emptyText, style = MaterialTheme.typography.bodyLarge)
        }
        if (undoable.size > 1) {
            OutlinedButton(onClick = { confirmAll = true }, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
                Text(stringResource(R.string.undo_all))
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            steps.forEach { step -> UndoStepCard(step, enabled, onUndo = { onUndo(listOf(step)) }) }
        }
    }

    if (confirmAll) {
        UndoAllDialog(
            count = undoable.size,
            onConfirm = {
                confirmAll = false
                onUndo(undoable)
            },
            onDismiss = { confirmAll = false }
        )
    }
}

@Composable
private fun UndoStepCard(step: UndoStep, enabled: Boolean, onUndo: () -> Unit) {
    val time = DateUtils.formatDateTime(
        LocalContext.current,
        step.time,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
    )
    val source = listOfNotNull(step.tool?.let { stringResource(it.nameRes) }, time).joinToString(", ")
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(step.label, modifier = Modifier.heading(), style = MaterialTheme.typography.titleMedium)
            DetailText(source)
            step.tweaks.forEach { DetailText(describe(it)) }
            if (step.tweaks.any { it.pending }) ProblemText(stringResource(R.string.undo_interrupted))
            if (step.undoable.size < step.tweaks.size) ProblemText(stringResource(R.string.undo_unknown_old_value))
            if (step.undoable.isNotEmpty()) {
                val description = stringResource(R.string.undo_step_format, step.label)
                FilledTonalButton(
                    onClick = onUndo,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
                    enabled = enabled
                ) {
                    Text(stringResource(R.string.undo_step))
                }
            }
        }
    }
}

@Composable
private fun DetailText(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ProblemText(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

@Composable
private fun describe(tweak: SavedTweak): String = stringResource(
    R.string.undo_setting_format,
    tweak.setting.id.substringAfterLast('/'),
    tweak.old?.let { describeValue(it.text) } ?: stringResource(R.string.undo_value_unknown),
    describeValue(tweak.value)
)

@Composable
private fun describeValue(value: String?): String = when (value) {
    null -> stringResource(R.string.undo_value_default)
    "" -> stringResource(R.string.undo_value_empty)
    else -> value
}

@Composable
private fun UndoAllDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.undo_all_title_format, count), modifier = Modifier.heading()) },
        text = { Text(stringResource(R.string.undo_all_body)) },
        confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.undo_all)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}
