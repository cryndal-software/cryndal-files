/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R

val PlusJakartaSansFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

val SpaceGroteskFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Medium),
    Font(R.font.space_grotesk, FontWeight.SemiBold),
    Font(R.font.space_grotesk, FontWeight.Bold)
)

val JetBrainsMonoFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium)
)

@Immutable
data class CryndalPalette(
    val bg: Color,
    val card: Color,
    val cardSel: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val sectionHeader: Color,
    val navIcon: Color,
    val iconDefault: Color,
    val teal: Color,
    val tealDark: Color,
    val blue: Color,
    val orange: Color,
    val beige: Color,
    val green: Color,
    val red: Color,
    val lightBlue: Color,
    val grayBlue: Color,
    val tan: Color,
    val progressTrack: Color,
    val progressFill: Color,
    val scrim: Color,
    val isDark: Boolean,
    val cardElevated: Color = card,
    val cardBorder: Color = divider.copy(alpha = 0.55f),
    val accentCyan: Color = teal,
    val heroStart: Color = Color(0xFF0A2A3B),
    val heroEnd: Color = Color(0xFF006D6F)
)

val LightPalette = CryndalPalette(
    bg = Color(0xFFF3F6FA),
    card = Color(0xFFFFFFFF),
    cardSel = Color(0xFFD8F3EE),
    divider = Color(0xFFE0E7EF),
    textPrimary = Color(0xFF0F1B26),
    textSecondary = Color(0xFF56687A),
    sectionHeader = Color(0xFF6B7F93),
    navIcon = Color(0xFF516375),
    iconDefault = Color(0xFF1F2F3F),
    teal = Color(0xFF009B8A),
    tealDark = Color(0xFF00796B),
    blue = Color(0xFF3B6EF5),
    orange = Color(0xFFF58216),
    beige = Color(0xFF8D7B68),
    green = Color(0xFF1BA963),
    red = Color(0xFFE53E54),
    lightBlue = Color(0xFF0EA5E9),
    grayBlue = Color(0xFF64748B),
    tan = Color(0xFF9C8472),
    progressTrack = Color(0xFFE2E8F0),
    progressFill = Color(0xFF009B8A),
    scrim = Color(0x73000000),
    isDark = false,
    cardElevated = Color(0xFFFFFFFF),
    cardBorder = Color(0xFFE3EAF2),
    accentCyan = Color(0xFF00B8A9),
    heroStart = Color(0xFF0C243C),
    heroEnd = Color(0xFF007D77)
)

val DarkPalette = CryndalPalette(
    bg = Color(0xFF0A1118),
    card = Color(0xFF121C26),
    cardSel = Color(0xFF183135),
    divider = Color(0xFF213040),
    textPrimary = Color(0xFFF0F6FC),
    textSecondary = Color(0xFF8FA3B8),
    sectionHeader = Color(0xFF6B8196),
    navIcon = Color(0xFF7D93A8),
    iconDefault = Color(0xFFDCE7F2),
    teal = Color(0xFF19D3BE),
    tealDark = Color(0xFF0FB0A0),
    blue = Color(0xFF5B8CFF),
    orange = Color(0xFFFFA53B),
    beige = Color(0xFFD0B8A8),
    green = Color(0xFF34D399),
    red = Color(0xFFFF5C72),
    lightBlue = Color(0xFF38BDF8),
    grayBlue = Color(0xFF94A3B8),
    tan = Color(0xFFC2A894),
    progressTrack = Color(0xFF1E2D3D),
    progressFill = Color(0xFF19D3BE),
    scrim = Color(0xA6000000),
    isDark = true,
    cardElevated = Color(0xFF182533),
    cardBorder = Color(0xFF1F3042),
    accentCyan = Color(0xFF2EE8D4),
    heroStart = Color(0xFF0D2842),
    heroEnd = Color(0xFF065F5B)
)

val LocalCryndalColors = staticCompositionLocalOf { LightPalette }

private val CryndalTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontSize = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold
    ),
    titleSmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontSize = 15.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold
    ),
    labelMedium = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp
    ),
    labelSmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp
    )
)

private val CryndalShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CryndalFilesTheme(
    themeMode: Int = 0, // 0 = follow system, 1 = light, 2 = dark
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val palette = if (darkTheme) DarkPalette else LightPalette
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.teal,
            onPrimary = Color(0xFF041C1A),
            secondary = palette.blue,
            onSecondary = Color.White,
            tertiary = palette.lightBlue,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.card,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.cardElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.divider,
            error = palette.red
        )
    } else {
        lightColorScheme(
            primary = palette.teal,
            onPrimary = Color.White,
            secondary = palette.blue,
            onSecondary = Color.White,
            tertiary = palette.lightBlue,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.card,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.cardSel,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.divider,
            error = palette.red
        )
    }

    CompositionLocalProvider(LocalCryndalColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CryndalTypography,
            shapes = CryndalShapes,
            content = content
        )
    }
}
