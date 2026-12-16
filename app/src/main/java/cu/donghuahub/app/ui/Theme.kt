package cu.donghuahub.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(
    primary = Color(0xFFFF8A3D),
    onPrimary = Color(0xFF2B1300),
    primaryContainer = Color(0xFF5A2B00),
    onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFFB9A7FF),
    onSecondary = Color(0xFF1F1147),
    secondaryContainer = Color(0xFF362A66),
    onSecondaryContainer = Color(0xFFE5DEFF),
    background = Color(0xFF0F0B1A),
    onBackground = Color(0xFFE8E1F5),
    surface = Color(0xFF16102A),
    onSurface = Color(0xFFE8E1F5),
    surfaceVariant = Color(0xFF2A2142),
    onSurfaceVariant = Color(0xFFC9C0DC),
    error = Color(0xFFFF6B6B),
)

private val Light = lightColorScheme(
    primary = Color(0xFFB34700),
    secondary = Color(0xFF5B45B5),
)

/** Tema oscuro por defecto (como pide el diseño); el claro solo si se activa en el código. */
@Composable
fun DonghuaTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
