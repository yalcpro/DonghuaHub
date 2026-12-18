package cu.donghuahub.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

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
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDCC2),
    onPrimaryContainer = Color(0xFF3A1A00),
    secondary = Color(0xFF5B45B5),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE5DEFF),
    onSecondaryContainer = Color(0xFF1F1147),
    background = Color(0xFFFFFBFF),
    onBackground = Color(0xFF1D1A22),
    surface = Color(0xFFFFFBFF),
    onSurface = Color(0xFF1D1A22),
    surfaceVariant = Color(0xFFE8E0EB),
    onSurfaceVariant = Color(0xFF4A454E),
)

object ThemeMode {
    const val SYSTEM = "SYSTEM"
    const val LIGHT = "LIGHT"
    const val DARK = "DARK"
}

/** Tema: "SYSTEM" | "LIGHT" | "DARK" y, en Android 12+, colores dinámicos (Material You). */
@Composable
fun DonghuaTheme(mode: String = ThemeMode.SYSTEM, dynamic: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        else -> isSystemInDarkTheme()
    }
    val ctx = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
