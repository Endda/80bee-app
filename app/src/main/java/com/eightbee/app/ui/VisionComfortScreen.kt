package com.eightbee.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eightbee.app.BuildConfig
import com.eightbee.app.R
import com.eightbee.app.ToolCatalog
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.VisionComfortController
import com.eightbee.app.features.VisionControl
import com.eightbee.app.features.VisionState

private class VisionRow(
    val control: VisionControl,
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int
)

private class VisionSection(@param:StringRes val titleRes: Int, vararg val rows: VisionRow)

private val SECTIONS = listOf(
    VisionSection(
        R.string.vision_text_header,
        VisionRow(VisionControl.FONT_SIZE, R.string.vision_font_title, R.string.vision_font_desc),
        VisionRow(VisionControl.BOLD_TEXT, R.string.vision_bold_title, R.string.vision_bold_desc),
        VisionRow(VisionControl.HIGH_CONTRAST, R.string.vision_contrast_title, R.string.vision_contrast_desc),
        VisionRow(VisionControl.DISPLAY_SIZE, R.string.vision_display_title, R.string.vision_display_desc),
        VisionRow(VisionControl.TOUCH_AND_HOLD, R.string.vision_hold_title, R.string.vision_hold_desc)
    ),
    VisionSection(
        R.string.vision_low_vision_header,
        VisionRow(VisionControl.TALKBACK_SHORTCUT, R.string.vision_talkback_title, R.string.vision_talkback_desc),
        VisionRow(VisionControl.MAGNIFY, R.string.vision_magnify_title, R.string.vision_magnify_desc)
    ),
    VisionSection(
        R.string.vision_colors_header,
        VisionRow(VisionControl.GRAYSCALE, R.string.vision_grayscale_title, R.string.vision_grayscale_desc),
        VisionRow(VisionControl.COLOR_CORRECTION, R.string.vision_correction_title, R.string.vision_correction_desc),
        VisionRow(VisionControl.INVERT_COLORS, R.string.vision_invert_title, R.string.vision_invert_desc),
        VisionRow(VisionControl.EXTRA_DIM, R.string.vision_dim_title, R.string.vision_dim_desc)
    ),
    VisionSection(
        R.string.vision_hearing_header,
        VisionRow(VisionControl.MONO_SOUND, R.string.vision_mono_title, R.string.vision_mono_desc),
        VisionRow(VisionControl.SOUND_BALANCE, R.string.vision_balance_title, R.string.vision_balance_desc),
        VisionRow(VisionControl.SCREEN_FLASH, R.string.vision_flash_title, R.string.vision_flash_desc),
        VisionRow(VisionControl.CAMERA_LIGHT_FLASH, R.string.vision_light_title, R.string.vision_light_desc)
    ),
    VisionSection(
        R.string.vision_screen_header,
        VisionRow(VisionControl.SCREEN_TIMEOUT, R.string.vision_timeout_title, R.string.vision_timeout_desc),
        VisionRow(VisionControl.STAY_AWAKE, R.string.vision_awake_title, R.string.vision_awake_desc)
    )
)

@Composable
fun VisionComfortScreen(controller: VisionComfortController, activeConnection: ConnectionManager?, onBack: () -> Unit) {
    val state by controller.state.collectAsState()
    val connectionState = activeConnection?.connectionState?.collectAsState()?.value

    LaunchedEffect(activeConnection, connectionState) { controller.refresh() }

    VisionComfortContent(state, onChange = controller::change, onSetUpLargeText = controller::setUpLargeText, onBack = onBack)
}

@Composable
fun VisionComfortContent(
    state: Map<VisionControl, VisionState>,
    onChange: (VisionControl, String) -> Unit,
    onSetUpLargeText: () -> Unit,
    onBack: () -> Unit
) {
    ToolScreenScaffold(title = stringResource(R.string.tool_vision_comfort_name), onBack = onBack) {
        ToolIntroCard(title = stringResource(R.string.vision_card_title), description = stringResource(R.string.vision_card_desc))
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = onSetUpLargeText,
            modifier = Modifier.fillMaxWidth(),
            enabled = state[VisionControl.FONT_SIZE]?.value != null
        ) {
            Text(stringResource(R.string.vision_large_button))
        }

        SECTIONS.forEach { section ->
            HorizontalDivider(modifier = Modifier.padding(top = 24.dp, bottom = 16.dp))
            ToolSectionHeader(stringResource(section.titleRes))
            Spacer(modifier = Modifier.height(8.dp))
            section.rows
                .filter { ToolCatalog.isVisible(it.control.state, showUntested = BuildConfig.DEBUG) }
                .forEach { row -> VisionControlRow(row, state[row.control] ?: VisionState()) { onChange(row.control, it) } }
        }
    }
}

@Composable
private fun VisionControlRow(row: VisionRow, state: VisionState, onChange: (String) -> Unit) {
    val title = stringResource(row.titleRes)
    val description = stringResource(row.descriptionRes)
    val note = state.problem?.let { stringResource(it.messageRes, *it.args.toTypedArray()) }
    if (row.control.isSwitch) {
        SwitchRow(
            title = title,
            description = description,
            checked = state.isOn,
            onCheckedChange = { onChange(if (it) VisionControl.ON else VisionControl.OFF) },
            enabled = state.value != null,
            note = note
        )
    } else {
        ChoiceRow(title, description, note, state, onChange)
    }
}

/** A setting with a list of values. Tapping anywhere on it opens the list. */
@Composable
private fun ChoiceRow(title: String, description: String, note: String?, state: VisionState, onChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = state.value != null, role = Role.DropdownList) { expanded = true }
                .padding(vertical = 8.dp)
        ) {
            SettingText(title, description, note)
            if (state.value != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        state.valueLabel,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.options.orEmpty().forEach { option ->
                val isCurrent = option.value == state.value
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        expanded = false
                        if (!isCurrent) onChange(option.value)
                    },
                    modifier = Modifier.semantics { selected = isCurrent },
                    trailingIcon = if (isCurrent) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else null
                )
            }
        }
    }
}
