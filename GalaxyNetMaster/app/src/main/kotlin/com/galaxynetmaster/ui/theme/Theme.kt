package com.galaxynetmaster.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// ====================================================================
// GalaxyNetMaster Obsidian Cyber-Precision Theme System
// Designed for AMOLED / One UI 5.1 / Pro Hardware Utility
// ====================================================================

// Backgrounds & Surfaces
val DarkBg = Color(0xFF0B0F19)           // Deep space obsidian background
val DarkPanel = Color(0xFF111827)        // Slate 900 panel & top bar
val DarkCard = Color(0xFF1E293B)         // Slate 800 primary card
val DarkCardElevated = Color(0xFF243044) // Slate 750 elevated / hovered card
val DarkCardBorder = Color(0xFF334155)   // Hairline subtle card border
val DarkInputBg = Color(0xFF0F172A)      // Deep input field background
val DarkCardBg = Color(0xFF1A2236)       // Slightly elevated card background for metric tiles

// Vibrant Tech Accents
val AccentCyan = Color(0xFF00E5FF)       // Vibrant 5G Tech Cyan
val AccentBlue = Color(0xFF38BDF8)       // Electric Sky Blue 400
val BlueAccent = Color(0xFF0EA5E9)       // Sky Blue 500 (Gateway, Networking)
val AccentPurple = Color(0xFF818CF8)     // Modern Indigo/Violet 400
val AccentRed = Color(0xFFF43F5E)        // Crisp Rose 500 (Root, Danger, Stop)
val Success = Color(0xFF10B981)          // Emerald 500 (Online, Connected, OK)
val Warning = Color(0xFFF59E0B)          // Amber 500 (Warning, High Temp)
val ErrorColor = Color(0xFFEF4444)       // Red 500 (Offline, Errors, Blocked)

// Text Hierarchy
val TextPrimary = Color(0xFFF8FAFC)      // Slate 50 - 100% crisp white
val TextSecondary = Color(0xFF94A3B8)    // Slate 400 - Clear high-contrast secondary
val TextTertiary = Color(0xFF64748B)     // Slate 500 - Metadata & captions

private val DarkColorScheme = darkColorScheme(
    primary = AccentBlue,
    onPrimary = Color.Black,
    primaryContainer = DarkCard,
    onPrimaryContainer = TextPrimary,
    secondary = AccentPurple,
    onSecondary = Color.White,
    secondaryContainer = DarkCardElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = AccentCyan,
    background = DarkBg,
    onBackground = TextPrimary,
    surface = DarkPanel,
    onSurface = TextPrimary,
    surfaceVariant = DarkCard,
    onSurfaceVariant = TextSecondary,
    outline = DarkCardBorder,
    error = ErrorColor
)

private val AppTypography = Typography(
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = 0.sp,
        color = TextPrimary
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp,
        color = TextPrimary
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
        color = TextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.15.sp,
        color = TextPrimary
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
        color = TextPrimary
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp,
        color = TextPrimary
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.25.sp,
        color = TextPrimary
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
        color = TextSecondary
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
        color = TextPrimary
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
        color = TextPrimary
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
        color = TextSecondary
    )
)

@Composable
fun GalaxyNetMasterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = AppTypography,
        content = content
    )
}
