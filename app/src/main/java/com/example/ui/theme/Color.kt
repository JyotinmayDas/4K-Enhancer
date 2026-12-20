package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Cinema Pro Studio — Obsidian Carbon & Warm Amber-Gold Accent System
val StudioAmber = Color(0xFFFF7A2F)
val StudioGold = Color(0xFFFFB547)
val StudioCoral = Color(0xFFFF5E4D)
val StudioDeepAmber = Color(0xFFD95414)
val StudioCyanScope = Color(0xFF22D3EE)
val StudioEmerald = Color(0xFF10D98E)

// Carbon Slate Dark Surfaces
val CapCutBlack = Color(0xFF08090C)
val CapCutPanel = Color(0xFF101318)
val CapCutCard = Color(0xFF161A22)
val CapCutElevated = Color(0xFF1F2530)
val CapCutHairline = Color(0xFF2A313E)

// Semantic Brand Accents (remapped app-wide for cohesive full redesign)
val CapCutAqua = StudioAmber
val CapCutCyanMid = StudioGold
val CapCutTealDeep = StudioDeepAmber
val CapCutMint = StudioGold
val CapCutDarkInk = Color(0xFF140B04)

val ObsidianVoid = CapCutBlack
val ObsidianSurface = CapCutPanel
val ObsidianCard = CapCutCard
val ObsidianCardElevated = CapCutElevated
val ObsidianBorder = CapCutHairline
val ObsidianBorderGlow = StudioAmber

val ElectricViolet = StudioAmber
val DeepViolet = StudioDeepAmber
val RoyalBlue = StudioCyanScope
val CobaltBlue = Color(0xFF1A2230)
val LuminousCyan = StudioCyanScope
val IndigoAccent = Color(0xFF252D3D)

val TextPrimary = Color(0xFFF6F7FA)
val TextSecondary = Color(0xFF9BA3B4)
val TextMuted = Color(0xFF6B7385)

val StatusSuccess = StudioEmerald
val StatusSuccessContainer = Color(0xFF093626)
val StatusError = Color(0xFFFF4D67)
val StatusErrorContainer = Color(0xFF450E1A)
val StatusWarning = Color(0xFFFFB547)
val StatusWarningContainer = Color(0xFF3E2908)

@Immutable
data class StudioColors(
    val void: Color,
    val panel: Color,
    val card: Color,
    val elevated: Color,
    val border: Color,
    val trackInactive: Color,
    val accentCyan: Color,
    val accentCyanMid: Color,
    val accentTealDeep: Color,
    val accentMint: Color,
    val accentBlue: Color,
    val cobalt: Color,
    val indigoAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val success: Color,
    val successContainer: Color,
    val error: Color,
    val errorContainer: Color,
    val warning: Color,
    val warningContainer: Color
)

val DarkStudioColors = StudioColors(
    void = CapCutBlack,
    panel = CapCutPanel,
    card = CapCutCard,
    elevated = CapCutElevated,
    border = CapCutHairline,
    trackInactive = Color(0xFF0C0F14),
    accentCyan = StudioAmber,
    accentCyanMid = StudioGold,
    accentTealDeep = StudioDeepAmber,
    accentMint = StudioEmerald,
    accentBlue = StudioCyanScope,
    cobalt = CobaltBlue,
    indigoAccent = IndigoAccent,
    textPrimary = TextPrimary,
    textSecondary = TextSecondary,
    textMuted = TextMuted,
    success = StudioEmerald,
    successContainer = StatusSuccessContainer,
    error = StatusError,
    errorContainer = StatusErrorContainer,
    warning = StatusWarning,
    warningContainer = StatusWarningContainer
)

val LightStudioColors = StudioColors(
    void = Color(0xFFF5F3EE),
    panel = Color(0xFFFFFFFF),
    card = Color(0xFFECE9E2),
    elevated = Color(0xFFE2DDD3),
    border = Color(0xFFD5CFC3),
    trackInactive = Color(0xFFDAD5CA),
    accentCyan = Color(0xFFD95414),
    accentCyanMid = Color(0xFFE6781E),
    accentTealDeep = Color(0xFFB33E0A),
    accentMint = Color(0xFF0B8A5C),
    accentBlue = Color(0xFF0B7A94),
    cobalt = Color(0xFFFAF0E6),
    indigoAccent = Color(0xFFEAE5DB),
    textPrimary = Color(0xFF14161B),
    textSecondary = Color(0xFF565C68),
    textMuted = Color(0xFF777E8C),
    success = Color(0xFF0B8A5C),
    successContainer = Color(0xFFE0F5EC),
    error = Color(0xFFC92442),
    errorContainer = Color(0xFFFDECEF),
    warning = Color(0xFFB56A00),
    warningContainer = Color(0xFFFEF3DC)
)
