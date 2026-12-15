package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val RegaliaDarkScheme = darkColorScheme(
    primary = RegaliaPurplePrimary,
    onPrimary = RegaliaBlack,
    primaryContainer = RegaliaPurpleContainer,
    onPrimaryContainer = RegaliaTextPrimary,
    secondary = RegaliaLavender,
    onSecondary = RegaliaBlack,
    secondaryContainer = RegaliaElevated,
    onSecondaryContainer = RegaliaTextPrimary,
    tertiary = RegaliaViolet,
    onTertiary = RegaliaTextPrimary,
    background = RegaliaBlack,
    onBackground = RegaliaTextPrimary,
    surface = RegaliaSurface,
    onSurface = RegaliaTextPrimary,
    surfaceVariant = RegaliaCard,
    onSurfaceVariant = RegaliaTextSecondary,
    outline = RegaliaBorder,
    error = RegaliaError,
    onError = RegaliaBlack,
    errorContainer = RegaliaErrorContainer,
    onErrorContainer = RegaliaTextPrimary
)

val RegaliaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun RegaliaTheme(
    accentOverride: Color? = null,
    content: @Composable () -> Unit
) {
    val scheme = if (accentOverride != null) {
        RegaliaDarkScheme.copy(primary = accentOverride)
    } else {
        RegaliaDarkScheme
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = ShadowChessTypography,
        shapes = RegaliaShapes,
        content = content
    )
}

@Composable
fun ShadowChessTheme(
    accentOverride: Color? = null,
    content: @Composable () -> Unit
) {
    RegaliaTheme(accentOverride = accentOverride, content = content)
}
