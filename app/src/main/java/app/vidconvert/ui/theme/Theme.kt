package app.vidconvert.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

private val Violet = Color(0xFF7C4DFF)
private val VioletDark = Color(0xFF4B2A9A)
private val Amber = Color(0xFFFF9330)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFCFB4FF),
    onPrimary = Color(0xFF3A1D6E),
    primaryContainer = VioletDark,
    onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Amber,
    onSecondary = Color(0xFF3A1E00),
    secondaryContainer = Color(0xFF5B3000),
    onSecondaryContainer = Color(0xFFFFDCC2),
    background = Color(0xFF121016),
    onBackground = Color(0xFFE7E0EC),
    surface = Color(0xFF16131C),
    onSurface = Color(0xFFE7E0EC),
    surfaceVariant = Color(0xFF2A2533),
    onSurfaceVariant = Color(0xFFCBC2D6),
    error = Color(0xFFFFB4AB)
)

private val LightScheme = lightColorScheme(
    primary = Violet,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEADDFF),
    onPrimaryContainer = Color(0xFF250B5E),
    secondary = Color(0xFFB85C00),
    onSecondary = Color.White,
    background = Color(0xFFFDFAFF),
    surface = Color(0xFFFDFAFF),
    surfaceVariant = Color(0xFFE9E0F0)
)

val MonoStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkScheme
        else -> LightScheme
    }
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}
