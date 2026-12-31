package dev.mseok.harugarden.ui

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mseok.harugarden.R
import kotlinx.coroutines.flow.map

/**
 * The colours of one season. The page, the leaves and the blossoms change with the sky above the garden.
 * [leaf] is for actions, [petal] for what is done. Neither is ever used for medicine, which has [MedColors].
 */
@Immutable
data class GardenColors(
    val page: Color, val row: Color, val sunk: Color, val line: Color, val outline: Color, val ink: Color, val inkSoft: Color,
    val leaf: Color, val onLeaf: Color, val leafSoft: Color, val onLeafSoft: Color,
    val petal: Color, val onPetal: Color, val petalSoft: Color, val onPetalSoft: Color,
    /** The sky at the top of screens without a garden. */
    val tint: Color,
    val dark: Boolean,
)

/** Blue means medicine, in every season, and nothing else. */
@Immutable
data class MedColors(val med: Color, val onMed: Color, val medSoft: Color, val onMedSoft: Color)

private fun colors(dark: Boolean, vararg c: Long) = c.map { Color(0xFF000000 or it) }.let {
    GardenColors(it[0], it[1], it[2], it[3], it[4], it[5], it[6], it[7], it[8], it[9], it[10], it[11], it[12], it[13], it[14], it[15], dark)
}

/** Winter, spring, summer, autumn. Every pair used for text has a contrast of at least 4.5, checked by ContrastTest. */
val LightSeasons = listOf(
    colors(false, 0xF0F0F8, 0xFDFDFF, 0xE5E5EE, 0xD8D8E1, 0x7F7F89, 0x20202B, 0x5B5B66, 0x1B674C, 0xFFFFFF, 0xCEEBDD, 0x0C3C2B, 0xC02C5A, 0xFFFFFF, 0xFFDFE3, 0x6B1A31, 0xCCE2F2),
    colors(false, 0xEEF3E9, 0xFCFEFB, 0xE3E9DC, 0xD6DCCF, 0x7C8375, 0x1F2419, 0x595E53, 0x266B30, 0xFFFFFF, 0xCFECD0, 0x113D17, 0xAE3E94, 0xFFFFFF, 0xFADFF1, 0x5F2151, 0xCEE8EC),
    colors(false, 0xE7F5F1, 0xFBFEFD, 0xDAEAE6, 0xCDDDD9, 0x738580, 0x162522, 0x51605C, 0x116543, 0xFFFFFF, 0xCDECDA, 0x083D27, 0xBB4E12, 0xFFFFFF, 0xFDE1D6, 0x652809, 0xB3E0EE),
    colors(false, 0xF7F0E4, 0xFEFDFA, 0xEDE5D7, 0xE0D8CA, 0x887F70, 0x282114, 0x635B4E, 0x475E27, 0xFFFFFF, 0xDCE8CF, 0x2A3815, 0xB73D75, 0xFFFFFF, 0xFDDEE9, 0x64213F, 0xCFE0E2),
)
val DarkSeasons = listOf(
    colors(true, 0x101014, 0x1F1F23, 0x17171B, 0x36363C, 0x7F7F89, 0xECECF0, 0xB0B0B8, 0x85D0AF, 0x002115, 0x1C4233, 0xCEEDDE, 0xFA89A0, 0x350614, 0x582430, 0xFFDADF, 0x16233A),
    colors(true, 0x0F110C, 0x1D211A, 0x161812, 0x343830, 0x7C8375, 0xEBEEE8, 0xAEB3A9, 0x89D38E, 0x002205, 0x1F4322, 0xCFEED0, 0xE78FCE, 0x2E0A26, 0x502845, 0xF8DAEE, 0x16233A),
    colors(true, 0x0B1210, 0x19211F, 0x111917, 0x2F3937, 0x738580, 0xE7EFED, 0xA7B4B1, 0x82D2A8, 0x012112, 0x1A422F, 0xCDEEDB, 0xEF9873, 0x310E01, 0x532C1A, 0xFBDDD1, 0x16233A),
    colors(true, 0x13100A, 0x231F17, 0x1A1710, 0x3B362D, 0x887F70, 0xF0ECE6, 0xB7B0A4, 0xADC98B, 0x141F03, 0x313E21, 0xDDEACF, 0xEF8FB4, 0x310A1C, 0x532739, 0xFCDAE5, 0x16233A),
)
val LightMed = MedColors(Color(0xFF2A5B9A), Color.White, Color(0xFFD1E5FC), Color(0xFF142E50))
val DarkMed = MedColors(Color(0xFF8BBFF6), Color(0xFF071B33), Color(0xFF1F3655), Color(0xFFD9EAFC))

/** The same months as the sky in the garden: 0 = winter, 1 = spring, 2 = summer, 3 = autumn. */
fun seasonIndex(month: Int): Int = month % 12 / 3
fun seasonColors(month: Int, dark: Boolean): GardenColors = (if (dark) DarkSeasons else LightSeasons)[seasonIndex(month)]

private fun GardenColors.scheme(): ColorScheme = if (dark) darkColorScheme(
    primary = leaf, onPrimary = onLeaf, primaryContainer = leafSoft, onPrimaryContainer = onLeafSoft,
    secondary = leaf, onSecondary = onLeaf, secondaryContainer = leafSoft, onSecondaryContainer = onLeafSoft,
    tertiary = petal, onTertiary = onPetal, tertiaryContainer = petalSoft, onTertiaryContainer = onPetalSoft,
    error = Color(0xFFF97165), onError = Color(0xFF2F0404), errorContainer = Color(0xFF612421), onErrorContainer = Color(0xFFFCE1DF),
    background = page, onBackground = ink, surface = page, onSurface = ink, surfaceVariant = sunk, onSurfaceVariant = inkSoft, outline = outline, outlineVariant = line,
    surfaceContainerLowest = row, surfaceContainerLow = row, surfaceContainer = row, surfaceContainerHigh = row, surfaceContainerHighest = sunk,
) else lightColorScheme(
    primary = leaf, onPrimary = onLeaf, primaryContainer = leafSoft, onPrimaryContainer = onLeafSoft,
    secondary = leaf, onSecondary = onLeaf, secondaryContainer = leafSoft, onSecondaryContainer = onLeafSoft,
    tertiary = petal, onTertiary = onPetal, tertiaryContainer = petalSoft, onTertiaryContainer = onPetalSoft,
    error = Color(0xFFB32322), onError = Color.White, errorContainer = Color(0xFFFBDCDA), onErrorContainer = Color(0xFF6F1916),
    background = page, onBackground = ink, surface = page, onSurface = ink, surfaceVariant = sunk, onSurfaceVariant = inkSoft, outline = outline, outlineVariant = line,
    surfaceContainerLowest = row, surfaceContainerLow = row, surfaceContainer = row, surfaceContainerHigh = row, surfaceContainerHighest = sunk,
)

private val Korean = LocaleList("ko-KR")
/** Keeps Korean words whole at the end of a line, where the phone supports it and whatever its own language is. */
private val WholeWords = LineBreak(LineBreak.Strategy.HighQuality, LineBreak.Strictness.Normal, LineBreak.WordBreak.Phrase)

/** Pretendard under another name, as its licence asks for a changed copy. Hangul, Latin and digits share one design. */
@OptIn(ExperimentalTextApi::class)
val HaruSans = FontFamily(listOf(400, 500, 600, 700, 800).map { Font(R.font.haru_sans, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })

private fun style(size: TextUnit, weight: Int, tracking: TextUnit, line: TextUnit) =
    TextStyle(fontFamily = HaruSans, fontSize = size, fontWeight = FontWeight(weight), letterSpacing = tracking, lineHeight = line, lineBreak = WholeWords, localeList = Korean)

private val Type = Typography(
    displayLarge = style(96.sp, 800, (-3.8).sp, 100.sp).tabular, // The count in a workout.
    displayMedium = style(56.sp, 800, (-2).sp, 62.sp).tabular,
    displaySmall = style(40.sp, 800, (-1.2).sp, 48.sp),
    headlineLarge = style(28.sp, 700, (-0.6).sp, 38.sp), // The one sentence a screen leads with.
    headlineMedium = style(26.sp, 700, (-0.6).sp, 34.sp),
    headlineSmall = style(22.sp, 700, (-0.3).sp, 28.sp).tabular, // The time a pill was taken.
    titleLarge = style(20.sp, 700, (-0.4).sp, 28.sp),
    titleMedium = style(17.sp, 600, (-0.25).sp, 24.sp), // The name in a row.
    titleSmall = style(15.sp, 600, (-0.2).sp, 22.sp),
    bodyLarge = style(16.sp, 400, (-0.1).sp, 24.sp),
    bodyMedium = style(15.sp, 400, (-0.1).sp, 22.sp),
    bodySmall = style(14.sp, 400, (-0.1).sp, 20.sp), // The second line in a row.
    labelLarge = style(15.sp, 700, (-0.1).sp, 20.sp),
    labelMedium = style(13.sp, 600, 0.sp, 18.sp),
    labelSmall = style(12.sp, 600, 0.sp, 16.sp),
)

/** Digits that keep their width, for counters and clocks. */
val TextStyle.tabular: TextStyle get() = copy(fontFeatureSettings = "tnum")

/** The shape of row [index] in a connected group of [count]: round outside, almost straight where it touches the next. */
fun groupShape(index: Int, count: Int): Shape {
    val top = if (index == 0) 22.dp else 6.dp
    val bottom = if (index == count - 1) 22.dp else 6.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

private val LocalGardenColors = staticCompositionLocalOf { LightSeasons[1] }
private val LocalMed = staticCompositionLocalOf { LightMed }

val gardenColors: GardenColors @Composable @ReadOnlyComposable get() = LocalGardenColors.current
val medColors: MedColors @Composable @ReadOnlyComposable get() = LocalMed.current

@Composable
fun GardenTheme(month: Int, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = seasonColors(month, dark)
    CompositionLocalProvider(LocalGardenColors provides colors, LocalMed provides if (dark) DarkMed else LightMed) {
        MaterialTheme(
            colorScheme = remember(colors) { colors.scheme() },
            typography = Type,
            shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(22.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp)),
            content = content,
        )
    }
}
