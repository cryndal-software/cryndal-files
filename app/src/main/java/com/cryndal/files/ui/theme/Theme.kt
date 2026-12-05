/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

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
    val isDark: Boolean
)

val LightPalette = CryndalPalette(
    bg = Color(0xFFF4F5F7),
    card = Color(0xFFFFFFFF),
    cardSel = Color(0xFFD6EDEA),
    divider = Color(0xFFE2E4E8),
    textPrimary = Color(0xFF1B1B1B),
    textSecondary = Color(0xFF5D6166),
    sectionHeader = Color(0xFF80858A),
    navIcon = Color(0xFF44494E),
    iconDefault = Color(0xFF33373B),
    teal = Color(0xFF00897B),
    tealDark = Color(0xFF00796B),
    blue = Color(0xFF5C6BC0),
    orange = Color(0xFFF57C00),
    beige = Color(0xFFBCAAA4),
    green = Color(0xFF43A047),
    red = Color(0xFFE53935),
    lightBlue = Color(0xFF1E88E5),
    grayBlue = Color(0xFF78909C),
    tan = Color(0xFFA1887F),
    progressTrack = Color(0xFFE0E0E0),
    progressFill = Color(0xFF1E88E5),
    scrim = Color(0x66000000),
    isDark = false
)

val DarkPalette = CryndalPalette(
    bg = Color(0xFF1A1A1A),
    card = Color(0xFF212121),
    cardSel = Color(0xFF2A2A2A),
    divider = Color(0xFF333333),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFB0B0B0),
    sectionHeader = Color(0xFF909090),
    navIcon = Color(0xFF9E9E9E),
    iconDefault = Color(0xFFE8E8E8),
    teal = Color(0xFF26A69A),
    tealDark = Color(0xFF1ABC9C),
    blue = Color(0xFF5C6BC0),
    orange = Color(0xFFFFA726),
    beige = Color(0xFFD7CCC8),
    green = Color(0xFF66BB6A),
    red = Color(0xFFE57373),
    lightBlue = Color(0xFF64B5F6),
    grayBlue = Color(0xFF90A4AE),
    tan = Color(0xFFBCAAA4),
    progressTrack = Color(0xFF333333),
    progressFill = Color(0xFF42A5F5),
    scrim = Color(0x99000000),
    isDark = true
)

val LocalCryndalColors = staticCompositionLocalOf { LightPalette }

private val CryndalTypography = Typography(
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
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
            onPrimary = Color.White,
            secondary = palette.blue,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.card,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.cardSel,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.divider,
            error = palette.red
        )
    } else {
        lightColorScheme(
            primary = palette.teal,
            onPrimary = Color.White,
            secondary = palette.blue,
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
            content = content
        )
    }
}
