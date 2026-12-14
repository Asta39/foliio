package app.folio.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * A neutral, cover-led palette in the spirit of Apple Books: the content brings the colour,
 * the chrome stays out of the way. Dynamic (wallpaper) colour is deliberately not used.
 */
@Immutable
data class FolioColors(
    val background: Color,
    val groupedBackground: Color,
    val card: Color,
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val separator: Color,
    val accent: Color,
    val glassTint: Color,
    val coverShadow: Color,
)

private val Light = FolioColors(
    background = Color(0xFFFFFFFF),
    groupedBackground = Color(0xFFF2F2F7),
    card = Color(0xFFF2F2F7),
    label = Color(0xFF000000),
    secondaryLabel = Color(0x993C3C43),
    tertiaryLabel = Color(0x4D3C3C43),
    separator = Color(0x333C3C43),
    accent = Color(0xFFE2622B),
    glassTint = Color(0xB3FFFFFF),
    coverShadow = Color(0x40000000),
)

private val Dark = FolioColors(
    background = Color(0xFF000000),
    groupedBackground = Color(0xFF1C1C1E),
    card = Color(0xFF1C1C1E),
    label = Color(0xFFFFFFFF),
    secondaryLabel = Color(0x99EBEBF5),
    tertiaryLabel = Color(0x4DEBEBF5),
    separator = Color(0x40545458),
    accent = Color(0xFFF07A45),
    glassTint = Color(0x8C1C1C1E),
    coverShadow = Color(0x80000000),
)

val LocalFolioColors = staticCompositionLocalOf { Light }

/** Whether Folio is drawing dark, which may differ from the phone when Settings → Appearance is set. */
val LocalFolioDark = staticCompositionLocalOf { false }

object Folio {
    val colors: FolioColors
        @Composable get() = LocalFolioColors.current
    val type: FolioType
        @Composable get() = LocalFolioType.current
    val isDark: Boolean
        @Composable get() = LocalFolioDark.current
}

@Composable
fun FolioTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) Dark else Light
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.accent,
            background = colors.background,
            surface = colors.background,
            surfaceContainer = colors.card,
            surfaceContainerLow = colors.card,
            surfaceContainerHigh = colors.groupedBackground,
            onBackground = colors.label,
            onSurface = colors.label,
            onSurfaceVariant = colors.secondaryLabel,
            outlineVariant = colors.separator,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            background = colors.background,
            surface = colors.background,
            surfaceContainer = colors.card,
            surfaceContainerLow = colors.card,
            surfaceContainerHigh = colors.groupedBackground,
            onBackground = colors.label,
            onSurface = colors.label,
            onSurfaceVariant = colors.secondaryLabel,
            outlineVariant = colors.separator,
        )
    }
    CompositionLocalProvider(
        LocalFolioColors provides colors,
        LocalFolioType provides FolioTypeScale,
        LocalFolioDark provides darkTheme,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
