package com.pcconnector.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Light Theme: Pure Clean White
private val LightColors = lightColorScheme(
    primary = Color(0xFF0F4C81),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEAFF),
    onPrimaryContainer = Color(0xFF062544),
    secondary = Color(0xFF15803D),
    onSecondary = Color.White,
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEEF2F7),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1)
)

// Dark Theme: True Deep Black
private val BlackColors = darkColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF1A1F2B),
    onPrimaryContainer = Color(0xFFE5EEFF),
    secondary = Color(0xFF4ADE80),
    onSecondary = Color(0xFF052E16),
    background = Color(0xFF050507),
    onBackground = Color(0xFFF4F4F6),
    surface = Color(0xFF0E0E12),
    onSurface = Color(0xFFF4F4F6),
    surfaceVariant = Color(0xFF18181F),
    onSurfaceVariant = Color(0xFF9CA3AF),
    outline = Color(0xFF2B2B36)
)

// Blue Theme: Deep Ocean Navy Blue (replaces "System")
private val BlueColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF061A2E),
    primaryContainer = Color(0xFF133059),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF4ADE80),
    onSecondary = Color(0xFF052E16),
    background = Color(0xFF081529),
    onBackground = Color(0xFFF0F6FF),
    surface = Color(0xFF102544),
    onSurface = Color(0xFFF0F6FF),
    surfaceVariant = Color(0xFF17345E),
    onSurfaceVariant = Color(0xFF98BBE3),
    outline = Color(0xFF285086)
)

@Composable
fun PcConnectorTheme(
    themeMode: String,
    content: @Composable () -> Unit
) {
    val scheme = when (themeMode) {
        "light" -> LightColors
        "dark" -> BlackColors
        else -> BlueColors // "blue" (default deep ocean blue)
    }
    MaterialTheme(
        colorScheme = scheme,
        content = content
    )
}
