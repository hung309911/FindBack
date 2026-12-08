package com.findback.app.core.ui
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color
private val Light = lightColorScheme(primary = Teal, secondary = Brand, primaryContainer = Color(0xFFE3F8F1), onPrimaryContainer = Color(0xFF006854), secondaryContainer = Color(0xFFE3F8F1), onSecondaryContainer = Teal, outlineVariant = Color(0xFFE5EDF0), surfaceTint = Teal, background = Background, surface = Color.White, onSurface = Navy, onBackground = Navy, onPrimary = Color.White, surfaceVariant = Color(0xFFF5F8FA), onSurfaceVariant = Muted, outline = Color(0xFFD6E1E7), error = Lost, surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7FBFA), surfaceContainer = Color(0xFFF1F7F5), surfaceContainerHigh = Color(0xFFEAF3EF), surfaceContainerHighest = Color(0xFFE3EDEA))
private val Dark = darkColorScheme(primary = Color(0xFF68DBBE), secondary = Brand, primaryContainer = Color(0xFF17493F), onPrimaryContainer = Color(0xFFB8F5E2), secondaryContainer = Color(0xFF17493F), onSecondaryContainer = Color(0xFFB8F5E2), outlineVariant = Color(0xFF33495A), background = Color(0xFF0D1724), surface = Color(0xFF162434), onSurface = Color(0xFFF1F6FC), onBackground = Color(0xFFF1F6FC), onPrimary = Color(0xFF00382C), surfaceVariant = Color(0xFF203244), onSurfaceVariant = Color(0xFFADBED0))
val LocalDarkTheme = staticCompositionLocalOf { false }
val LocalLanguage = staticCompositionLocalOf { "en" }
@Composable fun FindBackTheme(dark: Boolean = false, language: String = "en", content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLanguage provides language, LocalDarkTheme provides dark) { MaterialTheme(colorScheme = if (dark)Dark else Light, typography = FindBackTypography, shapes = FindBackShapes) { Surface(color = MaterialTheme.colorScheme.background, content = content) } }
}
@Composable fun tr(en: String, vi: String): String = if (LocalLanguage.current == "vi")vi else en
