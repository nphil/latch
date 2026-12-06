package net.nateshome.rootmanager.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import net.nateshome.rootmanager.core.Brand

enum class ThemeMode { SYSTEM, LIGHT, DARK }


val LocalStatusColors: ProvidableCompositionLocal<StatusColors> =
	staticCompositionLocalOf { StatusColors.Dark }

/** Status palette for the current light or dark state. */
val MaterialTheme.status: StatusColors
	@Composable get() = LocalStatusColors.current

/** Gradient stops of the ambient wash every screen sits on. */
val LocalBackdropColors: ProvidableCompositionLocal<List<Color>> =
	staticCompositionLocalOf { emptyList() }

/**
 * Material 3 theme in the Expressive style: round shapes, bold weights and springy motion
 * ([AppMotion]). The pinned material3 1.4.0 keeps the official Expressive APIs internal, so
 * the style is built from public pieces. Material You is on by default (API 31+); with it
 * off, or below API 31, the scheme comes from [paletteId]: the brand palette
 * derived from [seedColor], or one of the HomeLabber palettes.
 */
@Composable
fun AppTheme(
	themeMode: ThemeMode = ThemeMode.SYSTEM,
	dynamicColor: Boolean = true,
	paletteId: String = DEFAULT_PALETTE_ID,
	seedColor: Color = Color(Brand.seedColor),
	content: @Composable () -> Unit
) {
	val dark = when (themeMode) {
		ThemeMode.SYSTEM -> isSystemInDarkTheme()
		ThemeMode.LIGHT -> false
		ThemeMode.DARK -> true
	}
	val context = LocalContext.current
	val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

	val scheme: ColorScheme = remember(dark, useDynamic, paletteId, seedColor, context) {
		if (useDynamic) {
			if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
		} else {
			val spec = paletteById(paletteId, seedColor).let { if (dark) it.dark else it.light }
			if (dark) spec.toDarkScheme() else spec.toLightScheme()
		}
	}

	val backdrop: List<Color> = remember(scheme, useDynamic, paletteId, seedColor, dark) {
		if (useDynamic) {
			listOf(
				lerp(scheme.background, scheme.primaryContainer, if (dark) 0.35f else 0.55f).copy(alpha = 1f),
				lerp(scheme.background, scheme.tertiaryContainer, if (dark) 0.12f else 0.25f).copy(alpha = 1f),
				scheme.background
			)
		} else {
			backdropColors(paletteById(paletteId, seedColor).let { if (dark) it.dark else it.light }, dark)
		}
	}

	CompositionLocalProvider(
		LocalStatusColors provides if (dark) StatusColors.Dark else StatusColors.Light,
		LocalBackdropColors provides backdrop
	) {
		MaterialTheme(
			colorScheme = scheme,
			typography = AppTypography,
			shapes = AppShapes,
			content = content
		)
	}
}
