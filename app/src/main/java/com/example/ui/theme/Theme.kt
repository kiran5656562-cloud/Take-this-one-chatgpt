package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val ShadowChessDarkScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = CharcoalDeep,
    primaryContainer = EmeraldMuted,
    onPrimaryContainer = IvoryText,
    secondary = GoldAccent,
    onSecondary = CharcoalDeep,
    secondaryContainer = CharcoalElevated,
    onSecondaryContainer = IvoryText,
    tertiary = Color(0xFF64B5F6),
    background = CharcoalDeep,
    onBackground = IvoryText,
    surface = CharcoalSurface,
    onSurface = IvoryText,
    surfaceVariant = CharcoalCard,
    onSurfaceVariant = SlateTextSecondary,
    outline = CharcoalBorder,
    error = CoralError,
    onError = CharcoalDeep,
    errorContainer = CoralContainer,
    onErrorContainer = IvoryText
)

val ShadowChessShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun ShadowChessTheme(
    accentOverride: Color? = null,
    content: @Composable () -> Unit
) {
    val scheme = if (accentOverride != null) {
        ShadowChessDarkScheme.copy(primary = accentOverride)
    } else {
        ShadowChessDarkScheme
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = ShadowChessTypography,
        shapes = ShadowChessShapes,
        content = content
    )
}
