package com.eightbee.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager
import com.eightbee.app.features.CustomColors
import com.eightbee.app.features.NamedColor
import com.eightbee.app.features.PaletteStyle
import com.eightbee.app.features.SettingPageController
import com.eightbee.app.features.SettingPageState
import com.eightbee.app.features.TweakStep

@Composable
fun CustomColorsScreen(
    controller: SettingPageController<CustomColors>,
    activeConnection: ConnectionManager?,
    isExecuting: Boolean,
    onBack: () -> Unit
) {
    SettingPageScreen(controller, activeConnection, isExecuting) { state, enabled ->
        CustomColorsContent(state, enabled, onChange = controller::change, onBack = onBack)
    }
}

@Composable
fun CustomColorsContent(
    state: SettingPageState<CustomColors>,
    enabled: Boolean,
    onChange: (TweakStep) -> Unit,
    onBack: () -> Unit
) {
    SettingPageContent(
        state,
        title = stringResource(R.string.tool_custom_colors_name),
        introTitle = stringResource(R.string.colors_card_title),
        introDescription = stringResource(R.string.colors_card_desc),
        onBack = onBack
    ) { colors -> ColorControls(colors, enabled, onChange) }
}

/** What's chosen here only reaches the phone with the button. */
@Composable
private fun ColorControls(colors: CustomColors, enabled: Boolean, onChange: (TweakStep) -> Unit) {
    var code by rememberSaveable(colors) { mutableStateOf(colors.color ?: NamedColor.BLUE.hex) }
    var style by rememberSaveable(colors) { mutableStateOf(colors.style) }
    val isColor = CustomColors.isColor(code)

    Text(
        if (colors.isChosen) stringResource(R.string.colors_now_format, colors.color.orEmpty()) else stringResource(R.string.colors_now_wallpaper),
        style = MaterialTheme.typography.bodyMedium
    )
    ChoiceRow(
        title = stringResource(R.string.colors_color_title),
        description = stringResource(R.string.colors_color_desc),
        valueLabel = NamedColor.entries.find { it.hex == code }?.label ?: stringResource(R.string.colors_own),
        choices = NamedColor.entries.map { named -> Choice(named.label, isCurrent = named.hex == code) { code = named.hex } },
        enabled = enabled
    )
    OutlinedTextField(
        value = code,
        onValueChange = { text -> code = text.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(6) },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(stringResource(R.string.colors_code_label)) },
        supportingText = { Text(stringResource(R.string.colors_code_help)) },
        prefix = { Text("#") },
        trailingIcon = { if (isColor) ColorSample(code) },
        isError = !isColor,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Done
        )
    )
    ChoiceRow(
        title = stringResource(R.string.colors_style_title),
        description = stringResource(R.string.colors_style_desc),
        valueLabel = style.label,
        choices = PaletteStyle.entries.map { option -> Choice(option.label, isCurrent = option == style) { style = option } },
        enabled = enabled
    )
    Spacer(modifier = Modifier.height(8.dp))
    ButtonRow(
        { modifier ->
            Button(onClick = { onChange(colors.step(code, style)) }, modifier = modifier, enabled = enabled && isColor) {
                Text(stringResource(R.string.colors_use))
            }
        },
        { modifier ->
            OutlinedButton(onClick = { onChange(colors.wallpaperStep()) }, modifier = modifier, enabled = enabled) {
                Text(stringResource(R.string.colors_use_wallpaper))
            }
        }
    )
}

@Composable
private fun ColorSample(code: String) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .background(Color(0xFF000000 or code.toLong(16)), CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
    )
}
