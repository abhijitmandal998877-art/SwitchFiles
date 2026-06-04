package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Premium Charcoal & Mint Dark Theme Palette
private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF00E676), // Bright Mint
    onPrimary = Color(0xFF003314),
    primaryContainer = Color(0xFF005122),
    onPrimaryContainer = Color(0xFFB9F6CA),
    
    secondary = Color(0xFF40C4FF), // Cool Sky Blue
    onSecondary = Color(0xFF00324A),
    secondaryContainer = Color(0xFF004B6E),
    onSecondaryContainer = Color(0xFFE1F5FE),
    
    tertiary = Color(0xFFFFB74D), // Muted Gold Accord
    onTertiary = Color(0xFF4D2C00),
    tertiaryContainer = Color(0xFF7A4B00),
    onTertiaryContainer = Color(0xFFFFE0B2),
    
    background = Color(0xFF0F1115), // Deep Dark Slate/Charcoal
    onBackground = Color(0xFFE3E8EC),
    surface = Color(0xFF161A22), // Elevation Surface Card
    onSurface = Color(0xFFE3E8EC),
    surfaceVariant = Color(0xFF222831), // Multi-layer card container
    onSurfaceVariant = Color(0xFFC4CBD4),
    
    outline = Color(0xFF3F4E5F),
    error = Color(0xFFFF5252),
    onError = Color(0xFF4F0000)
)

// Clean Soft Slate & Crisp Emerald Light Theme Palette
private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF00AA5B), // Emerald Mint
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD4EDDA),
    onPrimaryContainer = Color(0xFF003314),
    
    secondary = Color(0xFF0288D1), // Active Blue
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE1F5FE),
    onSecondaryContainer = Color(0xFF01579B),
    
    tertiary = Color(0xFFE65100), // Accent Rust Orange
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE0B2),
    onTertiaryContainer = Color(0xFFE65100),
    
    background = Color(0xFFF4F6F9), // Soft Crisp Slate-White
    onBackground = Color(0xFF1A1C1E),
    surface = Color(0xFFFFFFFF), // Pure White
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFEDF1F5), // Embedded container fill
    onSurfaceVariant = Color(0xFF43474E),
    
    outline = Color(0xFF8C95A3),
    error = Color(0xFFD32F2F),
    onError = Color(0xFFFFFFFF)
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true, // Hooked directly to VM toggler
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
