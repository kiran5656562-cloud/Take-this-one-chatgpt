package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Vexron Deep Black, Charcoal & Electric Purple Design System
val VexronBlack = Color(0xFF06050B)
val VexronCharcoal = Color(0xFF0E0D15)
val VexronCard = Color(0xFF151320)
val VexronElevated = Color(0xFF1E1A2C)
val VexronBorder = Color(0xFF31284A)
val VexronPurpleBorder = Color(0x66A855F7)

val VexronPurplePrimary = Color(0xFFA855F7)
val VexronPurpleDeep = Color(0xFF6D28D9)
val VexronPurpleContainer = Color(0xFF281945)
val VexronViolet = Color(0xFF7C3AED)
val VexronLavender = Color(0xFFC4B5FD)

val VexronTextPrimary = Color(0xFFF8F7FC)
val VexronTextSecondary = Color(0xFFA99EC4)

val VexronSuccess = Color(0xFF34D399)
val VexronWarning = Color(0xFFFBBF24)
val VexronError = Color(0xFFFF6B8B)
val VexronErrorContainer = Color(0xFF3B1524)

// Semantic aliases for shared chess components
val CharcoalDeep = VexronBlack
val CharcoalSurface = VexronCharcoal
val CharcoalCard = VexronCard
val CharcoalElevated = VexronElevated
val CharcoalBorder = VexronBorder
val EmeraldPrimary = VexronPurplePrimary
val EmeraldDark = VexronPurpleDeep
val EmeraldMuted = VexronPurpleContainer
val IvoryText = VexronTextPrimary
val SlateTextSecondary = VexronTextSecondary
val GoldAccent = VexronLavender
val CoralError = VexronError
val CoralContainer = VexronErrorContainer

val VexronBackgroundBrush = Brush.verticalGradient(
    colors = listOf(VexronBlack, Color(0xFF0C0916), VexronBlack)
)

fun vexronButtonGradient(accent: Color = VexronPurplePrimary): Brush =
    Brush.horizontalGradient(
        colors = listOf(VexronViolet, accent)
    )
