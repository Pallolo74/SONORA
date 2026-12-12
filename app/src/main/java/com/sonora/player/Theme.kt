package com.sonora.player

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF0B7A85),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDEBEE),
    onPrimaryContainer = Color(0xFF00363B),
    background = Color(0xFFF1F4F6),
    onBackground = Color(0xFF12202B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF12202B),
    surfaceVariant = Color(0xFFE4EAEE),
    onSurfaceVariant = Color(0xFF586A77),
    outline = Color(0xFFD3DCE2),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF52CFC2),
    onPrimary = Color(0xFF06211F),
    primaryContainer = Color(0xFF0F3A40),
    onPrimaryContainer = Color(0xFFBDEFF0),
    background = Color(0xFF0E161C),
    onBackground = Color(0xFFE7EEF3),
    surface = Color(0xFF16212A),
    onSurface = Color(0xFFE7EEF3),
    surfaceVariant = Color(0xFF1F2E39),
    onSurfaceVariant = Color(0xFF8FA2B0),
    outline = Color(0xFF2A3B47),
    error = Color(0xFFFF8A80),
)

@Composable
fun SonoraTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) Dark else Light
    MaterialTheme(colorScheme = scheme) {
        // Radice con sfondo e colore del testo del tema: senza, le schermate fuori dallo Scaffold
        // (lettore e richiesta di permesso) mostrano testi e icone neri su sfondo scuro.
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = scheme.background,
            contentColor = scheme.onBackground,
            content = content,
        )
    }
}
