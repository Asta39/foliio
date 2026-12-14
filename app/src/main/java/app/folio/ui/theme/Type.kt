package app.folio.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Type scale modelled on Apple's text styles (Large Title 34, Body 17, Footnote 13...).
 *
 * Apple's SF Pro and New York fonts are licensed for Apple platforms only. Until open-licensed
 * fonts are bundled (planned: Inter for UI, Source Serif 4 for headings, Literata for reading,
 * all SIL OFL), headings use the system serif and everything else the system sans.
 * All sizes are in sp, so they follow the phone's font-size setting.
 */
@Immutable
data class FolioType(
    val largeTitle: TextStyle,
    val title2: TextStyle,
    val title3: TextStyle,
    val headline: TextStyle,
    val body: TextStyle,
    val subheadline: TextStyle,
    val footnote: TextStyle,
    val caption: TextStyle,
    val badge: TextStyle,
)

val SerifDisplay: FontFamily = FontFamily.Serif
val Sans: FontFamily = FontFamily.Default

val FolioTypeScale = FolioType(
    largeTitle = TextStyle(fontFamily = SerifDisplay, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 41.sp, letterSpacing = (-0.01).em),
    title2 = TextStyle(fontFamily = SerifDisplay, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    title3 = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp),
    headline = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp),
    body = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 22.sp),
    subheadline = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp),
    footnote = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    caption = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    badge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 0.04.em),
)

val LocalFolioType = staticCompositionLocalOf { FolioTypeScale }
