@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalTextApi::class)

package xyz.draumaz.sustenance.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.materialkolor.blend.Blend
import com.materialkolor.hct.Hct
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.data.Metric
import kotlin.math.max
import kotlin.math.min

private data class FlexKey(val opsz: Int, val wdth: Int, val rond: Int, val shift: Int)
private val flexCache = HashMap<FlexKey, FontFamily>()
private val flexWeights = (100..900 step 100).toList()

private fun flexFamily(key: FlexKey): FontFamily = synchronized(flexCache) {
    flexCache.getOrPut(key) {
        FontFamily(
            flexWeights.flatMap { w ->
                listOf(FontStyle.Normal, FontStyle.Italic).map { style ->
                    Font(
                        resId = R.font.google_sans_flex,
                        weight = FontWeight(w),
                        style = style,
                        variationSettings = FontVariation.Settings(
                            FontVariation.Setting("wght", (w + key.shift).coerceIn(1, 1000).toFloat()),
                            FontVariation.Setting("wdth", key.wdth.toFloat()),
                            FontVariation.Setting("ROND", key.rond.toFloat()),
                            FontVariation.Setting("opsz", key.opsz.toFloat()),
                            FontVariation.Setting("slnt", if (style == FontStyle.Italic) -10f else 0f),
                        ),
                    )
                }
            },
        )
    }
}

private fun TextUnit.tighten(by: Float = 0.5f): TextUnit = if (isSpecified) (value - by).sp else this

/** Default chunky Google Sans Flex family (exposed for custom TextStyles). */
val GoogleSansFlexFontFamily: FontFamily by lazy {
    flexFamily(FlexKey(opsz = 16, wdth = 125, rond = 100, shift = 100))
}

/** Fully rounded chunky Google Sans Flex, for explanatory copy. */
val GoogleSansFlexRoundedFontFamily: FontFamily by lazy {
    flexFamily(FlexKey(opsz = 16, wdth = 125, rond = 100, shift = 100))
}

// Vivid Material 3 Expressive brand palettes (emerald/teal primary + energetic coral-amber tertiary).
private val BrandDark = darkColorScheme(
    primary = Color(0xFF4BE8C8),
    onPrimary = Color(0xFF00382E),
    primaryContainer = Color(0xFF005C4C),
    onPrimaryContainer = Color(0xFF8CFFEA),
    secondary = Color(0xFFA2D8CA),
    onSecondary = Color(0xFF0C372F),
    secondaryContainer = Color(0xFF234F46),
    onSecondaryContainer = Color(0xFFC2F2E4),
    tertiary = Color(0xFFFFB77C),
    onTertiary = Color(0xFF4D2600),
    tertiaryContainer = Color(0xFFE89B4C),
    onTertiaryContainer = Color(0xFF2B1400),
    background = Color(0xFF0C1412),
    onBackground = Color(0xFFE0EAE5),
    surface = Color(0xFF0C1412),
    onSurface = Color(0xFFE0EAE5),
    surfaceVariant = Color(0xFF3D4B46),
    onSurfaceVariant = Color(0xFFBCCBC4),
    surfaceContainerLowest = Color(0xFF070E0C),
    surfaceContainerLow = Color(0xFF141E1B),
    surfaceContainer = Color(0xFF192421),
    surfaceContainerHigh = Color(0xFF23302C),
    surfaceContainerHighest = Color(0xFF2E3C37),
    outline = Color(0xFF86968F),
    outlineVariant = Color(0xFF3D4B46),
)

private val BrandLight = lightColorScheme(
    primary = Color(0xFF006D5B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF70F5DA),
    onPrimaryContainer = Color(0xFF00211A),
    secondary = Color(0xFF32665B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFB5ECDD),
    onSecondaryContainer = Color(0xFF00201A),
    tertiary = Color(0xFFB55A00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD8B8),
    onTertiaryContainer = Color(0xFF361700),
    background = Color(0xFFF3FBF7),
    onBackground = Color(0xFF141D1A),
    surface = Color(0xFFF3FBF7),
    onSurface = Color(0xFF141D1A),
    surfaceVariant = Color(0xFFD7E6DF),
    onSurfaceVariant = Color(0xFF3C4B45),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFECF6F1),
    surfaceContainer = Color(0xFFE5F0EB),
    surfaceContainerHigh = Color(0xFFDDEAE4),
    surfaceContainerHighest = Color(0xFFD5E4DD),
    outline = Color(0xFF6C7C75),
    outlineVariant = Color(0xFFBCCBC4),
)

/**
 * Takes Android's live Monet [ColorScheme] and boosts the chroma of both accents and surface
 * containers along the device's actual Monet hues, so cards, menus, dialogs and navigation
 * pills stay richly saturated instead of washing out to flat grey.
 *
 * Monochrome/achromatic Monet palettes (`chroma < 8`) stay sleek monochrome rather than inventing
 * an artificial tint.
 */
internal fun vividMonetScheme(monet: ColorScheme, dark: Boolean): ColorScheme {
    val pHct = Hct.fromInt(monet.primary.toArgb())
    val sHct = Hct.fromInt(monet.secondary.toArgb())
    val tHct = Hct.fromInt(monet.tertiary.toArgb())
    if (pHct.chroma < 8.0) return if (dark) monet.unbrown() else monet

    fun hct(hue: Double, chroma: Double, tone: Double): Color =
        Color(Hct.from(hue, chroma, tone).toInt())

    val pHue = pHct.hue
    val sHue = sHct.hue
    val tHue = tHct.hue
    val pChroma = max(76.0, min(pHct.chroma * 1.5, 100.0))
    val sChroma = max(48.0, min(sHct.chroma * 1.5, 72.0))
    val tChroma = max(64.0, min(tHct.chroma * 1.5, 92.0))

    val boosted = if (dark) {
        monet.copy(
            primary = hct(pHue, pChroma, 82.0),
            onPrimary = hct(pHue, pChroma, 10.0),
            primaryContainer = hct(pHue, pChroma, 34.0),
            onPrimaryContainer = hct(pHue, pChroma, 96.0),
            primaryFixed = hct(pHue, pChroma, 90.0),
            primaryFixedDim = hct(pHue, pChroma, 82.0),
            onPrimaryFixed = hct(pHue, pChroma, 10.0),
            onPrimaryFixedVariant = hct(pHue, pChroma, 26.0),
            secondary = hct(sHue, sChroma, 82.0),
            onSecondary = hct(sHue, sChroma, 10.0),
            secondaryContainer = hct(sHue, sChroma, 30.0),
            onSecondaryContainer = hct(sHue, sChroma, 96.0),
            secondaryFixed = hct(sHue, sChroma, 90.0),
            secondaryFixedDim = hct(sHue, sChroma, 82.0),
            onSecondaryFixed = hct(sHue, sChroma, 10.0),
            tertiary = hct(tHue, tChroma, 82.0),
            onTertiary = hct(tHue, tChroma, 10.0),
            tertiaryContainer = hct(tHue, tChroma, 34.0),
            onTertiaryContainer = hct(tHue, tChroma, 96.0),
            tertiaryFixed = hct(tHue, tChroma, 90.0),
            tertiaryFixedDim = hct(tHue, tChroma, 82.0),
            onTertiaryFixed = hct(tHue, tChroma, 10.0),
            background = hct(pHue, 12.0, 4.0),
            onBackground = hct(pHue, 6.0, 97.0),
            surface = hct(pHue, 12.0, 4.0),
            onSurface = hct(pHue, 6.0, 97.0),
            surfaceDim = hct(pHue, 12.0, 4.0),
            surfaceBright = hct(pHue, 48.0, 32.0),
            surfaceVariant = hct(pHue, 42.0, 22.0),
            onSurfaceVariant = hct(pHue, 20.0, 86.0),
            surfaceTint = hct(pHue, pChroma, 82.0),
            surfaceContainerLowest = hct(pHue, 10.0, 2.0),
            surfaceContainerLow = hct(pHue, 28.0, 10.0),
            surfaceContainer = hct(pHue, 38.0, 15.0),
            surfaceContainerHigh = hct(pHue, 46.0, 21.0),
            surfaceContainerHighest = hct(pHue, 52.0, 27.0),
            outline = hct(pHue, 36.0, 68.0),
            outlineVariant = hct(pHue, 40.0, 36.0),
        )
    } else {
        monet.copy(
            primary = hct(pHue, pChroma, 36.0),
            onPrimary = Color.White,
            primaryContainer = hct(pHue, pChroma, 82.0),
            onPrimaryContainer = hct(pHue, pChroma, 8.0),
            primaryFixed = hct(pHue, pChroma, 88.0),
            primaryFixedDim = hct(pHue, pChroma, 78.0),
            onPrimaryFixed = hct(pHue, pChroma, 8.0),
            onPrimaryFixedVariant = hct(pHue, pChroma, 24.0),
            secondary = hct(sHue, sChroma, 36.0),
            onSecondary = Color.White,
            secondaryContainer = hct(sHue, sChroma, 82.0),
            onSecondaryContainer = hct(sHue, sChroma, 8.0),
            tertiary = hct(tHue, tChroma, 36.0),
            onTertiary = Color.White,
            tertiaryContainer = hct(tHue, tChroma, 82.0),
            onTertiaryContainer = hct(tHue, tChroma, 8.0),
            background = hct(pHue, 10.0, 98.0),
            onBackground = hct(pHue, 12.0, 8.0),
            surface = hct(pHue, 10.0, 98.0),
            onSurface = hct(pHue, 12.0, 8.0),
            surfaceBright = hct(pHue, 10.0, 98.0),
            surfaceDim = hct(pHue, 32.0, 82.0),
            surfaceVariant = hct(pHue, 40.0, 84.0),
            onSurfaceVariant = hct(pHue, 26.0, 24.0),
            surfaceTint = hct(pHue, pChroma, 36.0),
            surfaceContainerLowest = hct(pHue, 6.0, 100.0),
            surfaceContainerLow = hct(pHue, 26.0, 93.0),
            surfaceContainer = hct(pHue, 36.0, 88.0),
            surfaceContainerHigh = hct(pHue, 44.0, 83.0),
            surfaceContainerHighest = hct(pHue, 50.0, 78.0),
            outline = hct(pHue, 32.0, 40.0),
            outlineVariant = hct(pHue, 36.0, 66.0),
        )
    }
    return if (dark) boosted.unbrown() else boosted
}

/**
 * Dark orange/amber containers read as brown. Swap warm dark containers for their bright
 * fixed-dim tone so warm dynamic palettes stay punchy and vibrant.
 */
private fun ColorScheme.unbrown(): ColorScheme {
    val hsv = FloatArray(3)
    fun brownish(c: Color): Boolean {
        android.graphics.Color.colorToHSV(c.toArgb(), hsv)
        return hsv[0] in 20f..66f && hsv[1] > 0.18f && hsv[2] < 0.55f
    }
    var s = this
    if (brownish(primaryContainer)) s = s.copy(primaryContainer = primaryFixedDim, onPrimaryContainer = onPrimaryFixed)
    if (brownish(secondaryContainer)) s = s.copy(secondaryContainer = secondaryFixedDim, onSecondaryContainer = onSecondaryFixed)
    if (brownish(tertiaryContainer)) s = s.copy(tertiaryContainer = tertiaryFixedDim, onTertiaryContainer = onTertiaryFixed)
    return s
}

private fun buildExpressiveTypography(): Typography {
    val t = Typography()
    if (Build.VERSION.SDK_INT < 26) return t
    fun chunky(
        s: TextStyle,
        wdth: Int,
        rond: Int = 100,
        shift: Int = 100,
        weight: FontWeight? = null,
        tighten: Float = 0f,
    ): TextStyle {
        val sz = s.fontSize.value
        val opsz = if (sz >= 44f) 120 else sz.toInt().coerceIn(8, 144)
        return s.copy(
            fontFamily = flexFamily(FlexKey(opsz = opsz, wdth = wdth, rond = rond, shift = shift)),
            fontWeight = weight ?: s.fontWeight,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            letterSpacing = if (tighten > 0f) s.letterSpacing.tighten(tighten) else s.letterSpacing,
        )
    }
    // Match expressive-weather's Chunky formula across every role: wdth 118 on display,
    // wdth 125 + ROND 100 + +100 weight shift on headlines, titles, labels, and body text.
    fun display(s: TextStyle, weight: FontWeight? = null) = chunky(s, wdth = 118, rond = 100, shift = 120, weight = weight, tighten = 0.5f)
    fun headline(s: TextStyle, weight: FontWeight? = null) = chunky(s, wdth = 125, rond = 100, shift = 100, weight = weight, tighten = 0.3f)
    fun title(s: TextStyle, weight: FontWeight? = null) = chunky(s, wdth = 125, rond = 100, shift = 100, weight = weight)
    fun label(s: TextStyle, weight: FontWeight? = null) = chunky(s, wdth = 125, rond = 100, shift = 100, weight = weight)
    fun body(s: TextStyle) = chunky(s, wdth = 125, rond = 100, shift = 100)

    return Typography(
        displayLarge = display(t.displayLarge),
        displayMedium = display(t.displayMedium),
        displaySmall = display(t.displaySmall, FontWeight.Black).copy(letterSpacing = (-1).sp),
        headlineLarge = headline(t.headlineLarge, FontWeight.Black).copy(
            letterSpacing = (-1.2).sp,
            fontSize = 40.sp,
            lineHeight = 46.sp,
        ),
        headlineMedium = headline(t.headlineMedium, FontWeight.ExtraBold).copy(letterSpacing = (-0.5).sp),
        headlineSmall = headline(t.headlineSmall, FontWeight.Bold),
        titleLarge = title(t.titleLarge, FontWeight.Bold),
        titleMedium = title(t.titleMedium),
        titleSmall = title(t.titleSmall),
        bodyLarge = body(t.bodyLarge),
        bodyMedium = body(t.bodyMedium),
        bodySmall = body(t.bodySmall),
        labelLarge = label(t.labelLarge),
        labelMedium = label(t.labelMedium, FontWeight.ExtraBold).copy(letterSpacing = 0.4.sp),
        labelSmall = label(t.labelSmall),
        displayLargeEmphasized = display(t.displayLargeEmphasized),
        displayMediumEmphasized = display(t.displayMediumEmphasized),
        displaySmallEmphasized = display(t.displaySmallEmphasized),
        headlineLargeEmphasized = headline(t.headlineLargeEmphasized),
        headlineMediumEmphasized = headline(t.headlineMediumEmphasized),
        headlineSmallEmphasized = headline(t.headlineSmallEmphasized),
        titleLargeEmphasized = title(t.titleLargeEmphasized),
        titleMediumEmphasized = title(t.titleMediumEmphasized),
        titleSmallEmphasized = title(t.titleSmallEmphasized),
        bodyLargeEmphasized = body(t.bodyLargeEmphasized),
        bodyMediumEmphasized = body(t.bodyMediumEmphasized),
        bodySmallEmphasized = body(t.bodySmallEmphasized),
        labelLargeEmphasized = label(t.labelLargeEmphasized),
        labelMediumEmphasized = label(t.labelMediumEmphasized),
        labelSmallEmphasized = label(t.labelSmallEmphasized),
    )
}

private val ExpressiveShapesScale = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private val SchemeSpec: AnimationSpec<Color> = tween(500, easing = FastOutSlowInEasing)

@Composable
private fun Color.animatedRole(): Color = animateColorAsState(this, SchemeSpec, label = "role").value

@Composable
private fun animateColorScheme(target: ColorScheme): ColorScheme = ColorScheme(
    primary = target.primary.animatedRole(),
    onPrimary = target.onPrimary.animatedRole(),
    primaryContainer = target.primaryContainer.animatedRole(),
    onPrimaryContainer = target.onPrimaryContainer.animatedRole(),
    inversePrimary = target.inversePrimary.animatedRole(),
    secondary = target.secondary.animatedRole(),
    onSecondary = target.onSecondary.animatedRole(),
    secondaryContainer = target.secondaryContainer.animatedRole(),
    onSecondaryContainer = target.onSecondaryContainer.animatedRole(),
    tertiary = target.tertiary.animatedRole(),
    onTertiary = target.onTertiary.animatedRole(),
    tertiaryContainer = target.tertiaryContainer.animatedRole(),
    onTertiaryContainer = target.onTertiaryContainer.animatedRole(),
    background = target.background.animatedRole(),
    onBackground = target.onBackground.animatedRole(),
    surface = target.surface.animatedRole(),
    onSurface = target.onSurface.animatedRole(),
    surfaceVariant = target.surfaceVariant.animatedRole(),
    onSurfaceVariant = target.onSurfaceVariant.animatedRole(),
    surfaceTint = target.surfaceTint.animatedRole(),
    inverseSurface = target.inverseSurface.animatedRole(),
    inverseOnSurface = target.inverseOnSurface.animatedRole(),
    error = target.error.animatedRole(),
    onError = target.onError.animatedRole(),
    errorContainer = target.errorContainer.animatedRole(),
    onErrorContainer = target.onErrorContainer.animatedRole(),
    outline = target.outline.animatedRole(),
    outlineVariant = target.outlineVariant.animatedRole(),
    scrim = target.scrim.animatedRole(),
    surfaceBright = target.surfaceBright.animatedRole(),
    surfaceDim = target.surfaceDim.animatedRole(),
    surfaceContainer = target.surfaceContainer.animatedRole(),
    surfaceContainerHigh = target.surfaceContainerHigh.animatedRole(),
    surfaceContainerHighest = target.surfaceContainerHighest.animatedRole(),
    surfaceContainerLow = target.surfaceContainerLow.animatedRole(),
    surfaceContainerLowest = target.surfaceContainerLowest.animatedRole(),
    primaryFixed = target.primaryFixed.animatedRole(),
    primaryFixedDim = target.primaryFixedDim.animatedRole(),
    onPrimaryFixed = target.onPrimaryFixed.animatedRole(),
    onPrimaryFixedVariant = target.onPrimaryFixedVariant.animatedRole(),
    secondaryFixed = target.secondaryFixed.animatedRole(),
    secondaryFixedDim = target.secondaryFixedDim.animatedRole(),
    onSecondaryFixed = target.onSecondaryFixed.animatedRole(),
    onSecondaryFixedVariant = target.onSecondaryFixedVariant.animatedRole(),
    tertiaryFixed = target.tertiaryFixed.animatedRole(),
    tertiaryFixedDim = target.tertiaryFixedDim.animatedRole(),
    onTertiaryFixed = target.onTertiaryFixed.animatedRole(),
    onTertiaryFixedVariant = target.onTertiaryFixedVariant.animatedRole(),
)

/** Active Monet primary color when Dynamic Color is enabled, or null on the fixed brand theme. */
val LocalMonetSeed = staticCompositionLocalOf<Color?> { null }

/**
 * Gently harmonizes a semantic color toward the active Monet palette (Material's [Blend.harmonize]
 * shifts hue up to 15° while preserving distinctiveness, plus a slight chroma lift so macro bars
 * sit naturally beside vivid Monet cards). Returns [this] unchanged when Dynamic Color is off.
 */
@Composable
fun Color.harmonizedWithMonet(): Color {
    val seed = LocalMonetSeed.current ?: return this
    return remember(this, seed) {
        val blended = Blend.harmonize(this.toArgb(), seed.toArgb())
        val hct = Hct.fromInt(blended)
        Color(Hct.from(hct.hue, (hct.chroma + 8.0).coerceAtMost(64.0), hct.tone).toInt())
    }
}

/** Semantic accent for [this] metric, subtly harmonized with the active Monet palette. */
@Composable
fun Metric.harmonizedAccent(): Color = accent.harmonizedWithMonet()

@Composable
fun SustenanceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val useMonet = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val target = remember(darkTheme, useMonet, configuration) {
        // Follow Android's actual Monet palette (like Kestrel) rather than raw WallpaperManager
        // primaryColor, then boost surface/container chroma so cards and menus stay vivid.
        if (useMonet) {
            val monet = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            vividMonetScheme(monet, darkTheme)
        } else if (darkTheme) {
            BrandDark.unbrown()
        } else {
            BrandLight
        }
    }
    val colors = animateColorScheme(target)
    val typography = remember { buildExpressiveTypography() }
    val monetSeed = if (useMonet) colors.primary else null
    CompositionLocalProvider(LocalMonetSeed provides monetSeed) {
        MaterialExpressiveTheme(
            colorScheme = colors,
            typography = typography,
            shapes = ExpressiveShapesScale,
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}
