package com.eightbee.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = HoneyGold,
    onPrimary = OnHoneyGold,
    primaryContainer = ConsoleGoldContainerDark,
    onPrimaryContainer = HoneyGold,
    secondary = ConsoleOnSurfaceDark,
    onSecondary = ConsoleBgDark,
    secondaryContainer = ConsoleCardHighestDark,
    onSecondaryContainer = ConsoleOnSurfaceDark,
    background = ConsoleBgDark,
    onBackground = ConsoleOnSurfaceDark,
    surface = ConsoleBgDark,
    onSurface = ConsoleOnSurfaceDark,
    surfaceVariant = ConsoleCardHighDark,
    onSurfaceVariant = ConsoleOnSurfaceVariantDark,
    surfaceContainerLowest = ConsoleBgDark,
    surfaceContainerLow = ConsoleCardDark,
    surfaceContainer = ConsoleCardDark,
    surfaceContainerHigh = ConsoleCardHighDark,
    surfaceContainerHighest = ConsoleCardHighestDark,
    outline = ConsoleOutlineDark,
    outlineVariant = ConsoleBorderDark,
    error = ConsoleErrorDark,
    onError = ConsoleOnErrorDark,
    errorContainer = ConsoleErrorContainerDark,
    onErrorContainer = ConsoleOnErrorContainerDark
)

private val LightColorScheme = lightColorScheme(
    primary = HoneyGold,
    onPrimary = OnHoneyGold,
    primaryContainer = ConsoleGoldContainerLight,
    onPrimaryContainer = ConsoleOnGoldContainerLight,
    secondary = ConsoleOnSurfaceLight,
    onSecondary = ConsoleBgLight,
    secondaryContainer = ConsoleCardHighLight,
    onSecondaryContainer = ConsoleOnSurfaceLight,
    background = ConsoleBgLight,
    onBackground = ConsoleOnSurfaceLight,
    surface = ConsoleBgLight,
    onSurface = ConsoleOnSurfaceLight,
    surfaceVariant = ConsoleCardHighLight,
    onSurfaceVariant = ConsoleOnSurfaceVariantLight,
    surfaceContainerLowest = ConsoleBgLight,
    surfaceContainerLow = ConsoleCardLight,
    surfaceContainer = ConsoleCardLight,
    surfaceContainerHigh = ConsoleCardHighLight,
    surfaceContainerHighest = ConsoleCardHighestLight,
    outline = ConsoleOutlineLight,
    outlineVariant = ConsoleBorderLight,
    error = ConsoleErrorLight,
    errorContainer = ConsoleErrorContainerLight,
    onErrorContainer = ConsoleOnErrorContainerLight
)

@Composable
fun EightBeeAppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Material You dynamic color is deferred; see plans/future-work.md.
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window.statusBarColor = colorScheme.background.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = colorScheme.background.toArgb()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
