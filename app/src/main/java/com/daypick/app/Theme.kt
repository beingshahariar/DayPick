package com.daypick.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.materialkolor.dynamiccolor.DynamicColor
import com.materialkolor.dynamiccolor.MaterialDynamicColors
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.*

val Palettes = listOf("Monochrome", "Neutral", "Tonal Spot", "Vibrant", "Expressive", "Content", "Fidelity", "Rainbow", "Fruit Salad")

fun colors(seed: Int, style: String, dark: Boolean): ColorScheme {
    val hct = Hct.fromInt(seed)
    val scheme = when (style) {
        "Monochrome" -> SchemeMonochrome(hct, dark, 0.0)
        "Neutral" -> SchemeNeutral(hct, dark, 0.0)
        "Vibrant" -> SchemeVibrant(hct, dark, 0.0)
        "Expressive" -> SchemeExpressive(hct, dark, 0.0)
        "Content" -> SchemeContent(hct, dark, 0.0)
        "Fidelity" -> SchemeFidelity(hct, dark, 0.0)
        "Rainbow" -> SchemeRainbow(hct, dark, 0.0)
        "Fruit Salad" -> SchemeFruitSalad(hct, dark, 0.0)
        else -> SchemeTonalSpot(hct, dark, 0.0)
    }
    val roles = MaterialDynamicColors()
    fun color(role: DynamicColor) = Color(role.getArgb(scheme))
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = color(roles.primary()), onPrimary = color(roles.onPrimary()),
        primaryContainer = color(roles.primaryContainer()), onPrimaryContainer = color(roles.onPrimaryContainer()),
        secondary = color(roles.secondary()), onSecondary = color(roles.onSecondary()),
        secondaryContainer = color(roles.secondaryContainer()), onSecondaryContainer = color(roles.onSecondaryContainer()),
        tertiary = color(roles.tertiary()), onTertiary = color(roles.onTertiary()),
        tertiaryContainer = color(roles.tertiaryContainer()), onTertiaryContainer = color(roles.onTertiaryContainer()),
        surface = color(roles.surface()), onSurface = color(roles.onSurface()),
        background = color(roles.surface()), onBackground = color(roles.onSurface()),
        surfaceVariant = color(roles.surfaceVariant()), onSurfaceVariant = color(roles.onSurfaceVariant()),
        surfaceContainer = color(roles.surfaceContainer()), surfaceContainerLow = color(roles.surfaceContainerLow()),
        surfaceContainerHigh = color(roles.surfaceContainerHigh()),
        surfaceContainerHighest = color(roles.surfaceContainerHighest()),
        surfaceContainerLowest = color(roles.surfaceContainerLowest()),
        surfaceBright = color(roles.surfaceBright()), surfaceDim = color(roles.surfaceDim()),
        outline = color(roles.outline()), outlineVariant = color(roles.outlineVariant()),
        inverseSurface = color(roles.inverseSurface()), inverseOnSurface = color(roles.inverseOnSurface()),
        inversePrimary = color(roles.inversePrimary()), surfaceTint = color(roles.primary())
    )
}

internal fun softenDarkTonalSurfaces(scheme: ColorScheme, dark: Boolean, amoled: Boolean): ColorScheme {
    if (!dark) return scheme
    if (amoled) {
        return scheme.copy(
            surface = Color.Black,
            background = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = lerp(Color.Black, scheme.surfaceContainer, 0.45f)
        )
    }
    // Lift near-black dark mode surfaces into soft, slightly elevated Material You tonal layers.
    val softSurface = lerp(scheme.surfaceContainer, scheme.primaryContainer, 0.06f)
    val softLow = lerp(scheme.surfaceContainer, scheme.surfaceContainerHigh, 0.35f)
    val softContainer = lerp(scheme.surfaceContainerHigh, scheme.primaryContainer, 0.05f)
    val softHigh = lerp(scheme.surfaceContainerHigh, scheme.surfaceContainerHighest, 0.6f)
    val softHighest = lerp(scheme.surfaceContainerHighest, scheme.surfaceBright, 0.14f)
    return scheme.copy(
        surface = softSurface,
        background = softSurface,
        surfaceDim = scheme.surface,
        surfaceContainerLowest = scheme.surface,
        surfaceContainerLow = softLow,
        surfaceContainer = softContainer,
        surfaceContainerHigh = softHigh,
        surfaceContainerHighest = softHighest
    )
}

val LocalOptions = staticCompositionLocalOf { Options() }

@Composable
fun DayTheme(options: Options, content: @Composable () -> Unit) {
    val dark = when (options["theme"]) {
        "Dark" -> true
        "Light" -> false
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    SideEffect {
        val activity = context as? androidx.activity.ComponentActivity
        if (activity != null) {
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                if (activity is MainActivity) isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val native = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val seed = if (options.enabled("dynamic")) context.getColor(android.R.color.system_accent1_500)
        else ("FF" + options["seed"]).toLongOrNull(16)?.toInt() ?: Color(0xff297c82).toArgb()
    val scheme = remember(native.primary, seed, dark, options) {
        val resolved = if (options.enabled("dynamic") && options["palette"] == "Tonal Spot") native
            else colors(seed, options["palette"], dark)
        softenDarkTonalSurfaces(resolved, dark, options.enabled("black"))
    }
    val systemReduced = remember(context) { Motion.isSystemReduced(context) }
    val time = Motion.duration(Motion.THEME_TRANSITION_MS, options, systemReduced)
    val surface by animateColorAsState(scheme.surface, tween(time), label = "Surface tone")
    val surfaceContainerLow by animateColorAsState(scheme.surfaceContainerLow, tween(time), label = "Surface low tone")
    val surfaceContainer by animateColorAsState(scheme.surfaceContainer, tween(time), label = "Surface container tone")
    val surfaceContainerHigh by animateColorAsState(scheme.surfaceContainerHigh, tween(time), label = "Surface high tone")
    val primary by animateColorAsState(scheme.primary, tween(time), label = "Accent tone")
    val primaryContainer by animateColorAsState(scheme.primaryContainer, tween(time), label = "Primary container tone")
    val density = LocalDensity.current
    val shape = RoundedCornerShape(options.number("corner").dp)
    CompositionLocalProvider(LocalOptions provides options,
        LocalDensity provides Density(density.density, density.fontScale * options.number("font") / 100f)) {
        MaterialTheme(
            colorScheme = scheme.copy(
                surface = surface,
                background = surface,
                surfaceContainerLow = surfaceContainerLow,
                surfaceContainer = surfaceContainer,
                surfaceContainerHigh = surfaceContainerHigh,
                primary = primary,
                primaryContainer = primaryContainer
            ),
            shapes = Shapes(medium = shape, large = shape, extraLarge = shape),
            content = content
        )
    }
}

