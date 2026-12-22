package com.eightbee.app.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.eightbee.app.R
import com.eightbee.app.features.NoUndoQuestion

@Composable
fun NoUndoDialog(question: NoUndoQuestion) {
    val bodyRes = if (question.canRead) R.string.no_undo_cannot_save_format else R.string.no_undo_cannot_read_format
    AlertDialog(
        onDismissRequest = { question.answer(changeAnyway = false) },
        title = { Text(stringResource(R.string.no_undo_title), modifier = Modifier.heading()) },
        text = { Text(stringResource(bodyRes, question.label), modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            Button(
                onClick = { question.answer(changeAnyway = true) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(R.string.no_undo_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = { question.answer(changeAnyway = false) }) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
