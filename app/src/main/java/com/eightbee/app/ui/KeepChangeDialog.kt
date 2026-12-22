package com.eightbee.app.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.eightbee.app.R
import com.eightbee.app.features.KeepQuestion

@Composable
fun KeepChangeDialog(question: KeepQuestion) {
    val seconds by question.secondsLeft.collectAsState()
    AlertDialog(
        onDismissRequest = { question.answer(keep = false) },
        title = { Text(stringResource(R.string.keep_change_title), modifier = Modifier.heading()) },
        text = {
            Text(
                pluralStringResource(R.plurals.keep_change_message, seconds, seconds),
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            Button(onClick = { question.answer(keep = true) }) { Text(stringResource(R.string.keep_change_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = { question.answer(keep = false) }) { Text(stringResource(R.string.keep_change_undo)) }
        },
        // A stray tap shouldn't answer.
        properties = DialogProperties(dismissOnClickOutside = false)
    )
}
