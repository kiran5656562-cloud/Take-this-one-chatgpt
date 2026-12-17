package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val VexronDarkScheme = darkColorScheme(
    primary = VexronPurplePrimary,
    onPrimary = VexronBlack,
    primaryContainer = VexronPurpleContainer,
    onPrimaryContainer = VexronTextPrimary,
    secondary = VexronLavender,
    onSecondary = VexronBlack,
    secondaryContainer = VexronElevated,
    onSecondaryContainer = VexronTextPrimary,
    tertiary = VexronViolet,
    onTertiary = VexronTextPrimary,
    background = VexronBlack,
    onBackground = VexronTextPrimary,
    surface = VexronCharcoal,
    onSurface = VexronTextPrimary,
    surfaceVariant = VexronCard,
    onSurfaceVariant = VexronTextSecondary,
    outline = VexronBorder,
    error = VexronError,
    onError = VexronBlack,
    errorContainer = VexronErrorContainer,
    onErrorContainer = VexronTextPrimary
)

val VexronShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun VexronTheme(
    accentOverride: Color? = null,
    content: @Composable () -> Unit
) {
    val scheme = if (accentOverride != null) {
        VexronDarkScheme.copy(primary = accentOverride)
    } else {
        VexronDarkScheme
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = ShadowChessTypography,
        shapes = VexronShapes,
        content = content
    )
}

@Composable
fun ShadowChessTheme(
    accentOverride: Color? = null,
    content: @Composable () -> Unit
) {
    VexronTheme(accentOverride = accentOverride, content = content)
}
