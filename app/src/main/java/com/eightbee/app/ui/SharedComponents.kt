package com.eightbee.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eightbee.app.R
import com.eightbee.app.TextRes

/** The text itself, in the app's language. */
@Composable
fun TextRes.text(): String {
    val shown = args.map { if (it is TextRes) it.text() else it }
    return stringResource(messageRes, *shown.toTypedArray())
}

/** Lets screen reader users jump to this text as a heading. */
fun Modifier.heading(): Modifier = semantics { heading() }

/** Reads this text aloud when it changes, once the screen reader has finished speaking. */
fun Modifier.announceChanges(): Modifier = semantics { liveRegion = LiveRegionMode.Polite }

/**
 * Reads [title] aloud when this part of the screen appears, and again whenever [title] changes.
 * It crashes inside a button or anything else read as one item; use [announceChanges] there.
 */
fun Modifier.announceAs(title: String): Modifier = semantics { paneTitle = title }

/** The title at the top of a screen that has no app bar. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.heading(),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold
    )
}

/** Past this font scale, side-by-side buttons and one-line app bars no longer fit their text. */
private const val LARGE_FONT_SCALE = 1.3f

@Composable
internal fun isLargeFont(): Boolean = LocalDensity.current.fontScale > LARGE_FONT_SCALE

/** Equal-width buttons side by side, or stacked at large font sizes. Each button must use the modifier it's given. */
@Composable
fun ButtonRow(vararg buttons: @Composable (Modifier) -> Unit) {
    if (isLargeFont()) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEach { it(Modifier.fillMaxWidth()) }
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEach { it(Modifier.weight(1f)) }
        }
    }
}

/** Like `SpaceBetween`, but items that would end up less than 8dp apart wrap instead. */
private object SpreadApart : Arrangement.Horizontal by Arrangement.SpaceBetween {
    override val spacing = 8.dp
}

private val INNER_JOIN = Regex("(?<=\\w)[._](?=\\w)")

/** Lets a package name or error code wrap after a dot or underscore (with a zero-width space), not in the middle of a word. */
internal fun String.wrapLongNames(): String = replace(INNER_JOIN, "$0\u200B")

/** Items pushed to both ends of a line. They wrap to a second line when large text doesn't fit on one. */
@Composable
fun SpreadRow(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = SpreadApart,
        itemVerticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/** A label and its value on one line, read aloud together. */
@Composable
fun LabeledValueRow(label: String, value: String, modifier: Modifier = Modifier) {
    SpreadRow(modifier.semantics(mergeDescendants = true) {}) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

/** A checkbox with its [label]. The whole row is one control, so it's read as one and tapping anywhere toggles it. */
@Composable
fun CheckboxRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    label: @Composable ColumnScope.() -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(vertical = 4.dp),
        verticalAlignment = verticalAlignment
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp), enabled = enabled)
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f), content = label)
    }
}

/** A search box with a button to clear it. The keyboard's search key only closes the keyboard: results show while typing. */
@Composable
fun SearchField(query: String, onQueryChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    val palette = rememberConsolePalette()
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = palette.card,
            unfocusedContainerColor = palette.card,
            focusedBorderColor = palette.accentText,
            unfocusedBorderColor = palette.border,
            focusedLabelColor = palette.accentText
        ),
        label = { Text(label) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.search_clear))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
    )
}

/** Asks before doing something. */
@Composable
fun ConfirmDialog(title: String, message: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, modifier = Modifier.heading()) },
        text = { Text(message, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { Button(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/** The words of a setting's row. [note] says why it can't be changed. */
@Composable
fun SettingText(title: String, description: String?, note: String? = null) {
    Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    if (description != null) {
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** One of the values of a [ChoiceRow]. [detail] goes below its name. */
class Choice(val label: String, val isCurrent: Boolean, val detail: String? = null, val onPick: () -> Unit)

/** A setting with a list of values. Tapping anywhere on it opens the list. [valueLabel] is null if the value isn't known. */
@Composable
fun ChoiceRow(
    title: String,
    description: String,
    valueLabel: String?,
    choices: List<Choice>,
    enabled: Boolean = valueLabel != null,
    note: String? = null
) {
    var expanded by remember { mutableStateOf(false) }
    val palette = rememberConsolePalette()
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, role = Role.DropdownList) { expanded = true }
                .padding(vertical = 8.dp)
        ) {
            SettingText(title, description, note)
            if (valueLabel != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        valueLabel,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accentText
                    )
                    if (enabled) Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = palette.accentText)
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(choice.label)
                            choice.detail?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        if (!choice.isCurrent) choice.onPick()
                    },
                    modifier = Modifier.semantics { selected = choice.isCurrent },
                    trailingIcon = if (choice.isCurrent) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else null
                )
            }
        }
    }
}

/** A setting that is on or off. The whole row is one switch. */
@Composable
fun SwitchRow(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    note: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) { SettingText(title, description, note) }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * A progress bar while a command runs. The box stays on screen when idle, because screen readers
 * announce a change to an existing element more reliably than a new one.
 */
@Composable
fun WorkingIndicator(isWorking: Boolean, modifier: Modifier = Modifier) {
    val status = stringResource(if (isWorking) R.string.status_working else R.string.status_ready)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                contentDescription = status
            }
    ) {
        if (isWorking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolScreenScaffold(
    title: String,
    onBack: () -> Unit,
    scrollable: Boolean = true,
    backEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = rememberConsolePalette()
    Scaffold(
        containerColor = palette.background,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(title, modifier = Modifier.heading(), fontWeight = FontWeight.SemiBold) },
                    navigationIcon = {
                        IconButton(onClick = onBack, enabled = backEnabled) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = palette.background,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    // Room for a second line of title.
                    expandedHeight = TopAppBarDefaults.TopAppBarExpandedHeight * if (isLargeFont()) 2 else 1
                )
                HorizontalDivider(color = palette.border)
            }
        }
    ) { paddingValues ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .let { base ->
                if (scrollable) {
                    base.padding(16.dp).verticalScroll(rememberScrollState())
                } else {
                    base
                }
            }
        Column(modifier = modifier, content = content)
    }
}

@Composable
fun ToolIntroCard(
    title: String,
    description: String
) {
    val palette = rememberConsolePalette()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                modifier = Modifier.heading(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ToolSectionHeader(
    title: String,
    subtitle: String? = null,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Text(
        text = title.uppercase(),
        modifier = Modifier.heading(),
        style = MaterialTheme.typography.labelMedium,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (subtitle != null) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = subtitleColor
        )
    }
}

enum class ActionEmphasis {
    Primary,
    Tonal
}

class ToolAction(
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
    @param:StringRes val buttonRes: Int,
    val emphasis: ActionEmphasis = ActionEmphasis.Primary,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

/** Title/description/full-width-button blocks separated by dividers. */
@Composable
fun ToolActionList(
    actions: List<ToolAction>,
    dividerSpacing: Dp = 16.dp
) {
    actions.forEachIndexed { index, action ->
        if (index > 0) {
            HorizontalDivider(modifier = Modifier.padding(vertical = dividerSpacing))
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(action.titleRes),
                modifier = Modifier.heading(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(action.descriptionRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            val buttonModifier = Modifier.fillMaxWidth()
            val label: @Composable RowScope.() -> Unit = { Text(stringResource(action.buttonRes)) }
            when (action.emphasis) {
                ActionEmphasis.Primary -> Button(action.onClick, buttonModifier, action.enabled, content = label)
                ActionEmphasis.Tonal -> FilledTonalButton(action.onClick, buttonModifier, action.enabled, content = label)
            }
        }
    }
}

enum class AlertTone {
    Error,
    Info
}

private data class AlertColors(
    val container: Color,
    val content: Color,
    val title: Color,
    val iconTint: Color,
    val icon: ImageVector
)

@Composable
private fun alertColors(tone: AlertTone): AlertColors = when (tone) {
    AlertTone.Error -> AlertColors(
        container = MaterialTheme.colorScheme.errorContainer,
        content = MaterialTheme.colorScheme.onErrorContainer,
        title = MaterialTheme.colorScheme.error,
        iconTint = MaterialTheme.colorScheme.error,
        icon = Icons.Filled.Warning
    )
    AlertTone.Info -> AlertColors(
        container = MaterialTheme.colorScheme.secondaryContainer,
        content = MaterialTheme.colorScheme.onSecondaryContainer,
        title = MaterialTheme.colorScheme.onSecondaryContainer,
        iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
        icon = Icons.Filled.Info
    )
}

@Composable
fun AlertBanner(
    message: String,
    tone: AlertTone,
    modifier: Modifier = Modifier,
    title: String? = null,
    iconContentDescription: String? = null,
    prominent: Boolean = false
) {
    val colors = alertColors(tone)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.container,
        border = BorderStroke(1.dp, colors.title.copy(alpha = 0.22f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(if (prominent) 16.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (iconContentDescription != null) {
                Icon(
                    imageVector = colors.icon,
                    contentDescription = iconContentDescription,
                    tint = colors.iconTint
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (title != null) {
                    Text(
                        text = title,
                        style = if (prominent) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.title
                    )
                }
                Text(
                    text = message,
                    style = if (prominent) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                    color = colors.content
                )
            }
        }
    }
}
