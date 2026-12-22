package com.eightbee.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eightbee.app.R

/** Lets screen reader users jump to this text as a heading. */
fun Modifier.heading(): Modifier = semantics { heading() }

/** Reads this text aloud when it changes, once the screen reader has finished speaking. */
fun Modifier.announceChanges(): Modifier = semantics { liveRegion = LiveRegionMode.Polite }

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
private fun isLargeFont(): Boolean = LocalDensity.current.fontScale > LARGE_FONT_SCALE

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
    content: @Composable ColumnScope.() -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, modifier = Modifier.heading()) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                // Room for a second line of title.
                expandedHeight = TopAppBarDefaults.TopAppBarExpandedHeight * if (isLargeFont()) 2 else 1
            )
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
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                modifier = Modifier.heading(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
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
        title,
        modifier = Modifier.heading(),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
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
    Card(
        colors = CardDefaults.cardColors(containerColor = colors.container),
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
