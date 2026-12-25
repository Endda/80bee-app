package com.eightbee.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.features.AppPickerState
import com.eightbee.app.features.PhoneApp

/** A page with the phone's apps, to choose one from. [header] goes between the introduction and the list. */
@Composable
fun AppPickerContent(
    title: String,
    introTitle: String,
    intro: String,
    state: AppPickerState,
    onIncludeSystem: (Boolean) -> Unit,
    onPick: (PhoneApp) -> Unit,
    onBack: () -> Unit,
    header: @Composable () -> Unit = {}
) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(state.apps, query) { state.apps?.filter { it.matches(query) } }

    ToolScreenScaffold(title = title, onBack = onBack, scrollable = false) {
        LazyColumn(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
            item {
                ToolIntroCard(title = introTitle, description = intro)
                header()
                Spacer(modifier = Modifier.height(24.dp))
                ToolSectionHeader(stringResource(R.string.app_picker_header))
                Spacer(modifier = Modifier.height(8.dp))
                SearchField(query, onQueryChange = { query = it }, label = stringResource(R.string.app_picker_search))
                CheckboxRow(checked = state.includesSystem, onCheckedChange = onIncludeSystem) {
                    Text(stringResource(R.string.app_picker_system))
                }
                Text(
                    text = state.problem
                        ?: shown?.let { pluralStringResource(R.plurals.app_picker_count, it.size, it.size) }
                        ?: stringResource(R.string.app_picker_reading),
                    modifier = Modifier.padding(vertical = 8.dp).announceChanges(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(shown.orEmpty(), key = { it.packageName }) { app -> AppRow(app, onClick = { onPick(app) }) }
        }
    }
}

@Composable
private fun AppRow(app: PhoneApp, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp)
    ) {
        Text(app.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        Text(
            app.packageName.wrapLongNames(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        app.note?.let {
            Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
    HorizontalDivider()
}
