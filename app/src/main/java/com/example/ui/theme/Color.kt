package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// REGALIA Premium Black & Electric Purple Design System
val RegaliaBlack = Color(0xFF06050A)
val RegaliaSurface = Color(0xFF0E0C15)
val RegaliaCard = Color(0xFF151221)
val RegaliaElevated = Color(0xFF1E192E)
val RegaliaBorder = Color(0xFF33264D)
val RegaliaPurpleBorder = Color(0x66A855F7)

val RegaliaPurplePrimary = Color(0xFFA855F7)
val RegaliaPurpleDeep = Color(0xFF6D28D9)
val RegaliaPurpleContainer = Color(0xFF2B184A)
val RegaliaViolet = Color(0xFF7C3AED)
val RegaliaLavender = Color(0xFFC4B5FD)

val RegaliaTextPrimary = Color(0xFFF8F7FC)
val RegaliaTextSecondary = Color(0xFFB3A5D0)

val RegaliaSuccess = Color(0xFF34D399)
val RegaliaWarning = Color(0xFFFBBF24)
val RegaliaError = Color(0xFFFF6B8B)
val RegaliaErrorContainer = Color(0xFF3B1524)

// Backward-compatible semantic aliases pointing to REGALIA palette
val CharcoalDeep = RegaliaBlack
val CharcoalSurface = RegaliaSurface
val CharcoalCard = RegaliaCard
val CharcoalElevated = RegaliaElevated
val CharcoalBorder = RegaliaBorder
val EmeraldPrimary = RegaliaPurplePrimary
val EmeraldDark = RegaliaPurpleDeep
val EmeraldMuted = RegaliaPurpleContainer
val IvoryText = RegaliaTextPrimary
val SlateTextSecondary = RegaliaTextSecondary
val GoldAccent = RegaliaLavender
val CoralError = RegaliaError
val CoralContainer = RegaliaErrorContainer

val RegaliaBackgroundBrush = Brush.verticalGradient(
    colors = listOf(RegaliaBlack, Color(0xFF0C0816), RegaliaBlack)
)

fun regaliaButtonGradient(accent: Color = RegaliaPurplePrimary): Brush =
    Brush.horizontalGradient(
        colors = listOf(RegaliaViolet, accent)
    )
