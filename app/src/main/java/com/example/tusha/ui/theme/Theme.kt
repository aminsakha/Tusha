package com.example.tusha.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

val Lime = Color(0xFFBFF274)
val Leaf = Color(0xFFD4EF9E)
val Sky = Color(0xFF3BC2FD)
val Sun = Color(0xFFF2ED74)
val Magenta = Color(0xFFD80065)
val Ink = Color(0xFF19291F)
val Moss = Color(0xFF294536)
val Paper = Color(0xFFF7F8EF)

private val lightColors = lightColorScheme(
    primary = Moss, onPrimary = Color.White, primaryContainer = Lime, onPrimaryContainer = Ink,
    secondary = Color(0xFF4A6042), onSecondary = Color.White,
    secondaryContainer = Leaf, onSecondaryContainer = Ink,
    tertiary = Color(0xFF005C77), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC6EDFF), onTertiaryContainer = Color(0xFF003547),
    background = Paper, onBackground = Ink,
    surface = Paper, onSurface = Ink,
    surfaceVariant = Color(0xFFE8EDDF), onSurfaceVariant = Color(0xFF46554A),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF0F3E8),
    surfaceContainer = Color(0xFFE9EFE2), surfaceContainerHigh = Color(0xFFE1E9D9),
    surfaceContainerHighest = Color(0xFFDCE6D7),
    outline = Color(0xFF6D7C6E), outlineVariant = Color(0xFFD0DBCC),
    error = Color(0xFFA40049), onError = Color.White, errorContainer = Color(0xFFFFDCE7),
)

private val darkColors = darkColorScheme(
    primary = Lime, onPrimary = Ink, primaryContainer = Moss, onPrimaryContainer = Leaf,
    secondary = Color(0xFFBCD1AE), onSecondary = Color(0xFF25351F),
    secondaryContainer = Color(0xFF354D32), onSecondaryContainer = Color(0xFFDCE9D6),
    tertiary = Color(0xFF95CEE5), onTertiary = Color(0xFF003544),
    tertiaryContainer = Color(0xFF214D5C), onTertiaryContainer = Color(0xFFCEECF8),
    background = Color(0xFF121A15), onBackground = Color(0xFFE7EFE5),
    surface = Color(0xFF121A15), onSurface = Color(0xFFE7EFE5),
    surfaceVariant = Color(0xFF344238), onSurfaceVariant = Color(0xFFBECABF),
    surfaceContainerLowest = Color(0xFF151E18), surfaceContainerLow = Color(0xFF1A251E),
    surfaceContainer = Color(0xFF202D24), surfaceContainerHigh = Color(0xFF26362B),
    surfaceContainerHighest = Color(0xFF314437),
    outline = Color(0xFF839386), outlineVariant = Color(0xFF48584D),
    error = Color(0xFFFFB0C7), onError = Color(0xFF590026),
    errorContainer = Color(0xFF5F1732), onErrorContainer = Color(0xFFFFDCE7),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TushaTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = if (isSystemInDarkTheme()) darkColors else lightColors, typography = TushaTypography,
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp)),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
    }
}
