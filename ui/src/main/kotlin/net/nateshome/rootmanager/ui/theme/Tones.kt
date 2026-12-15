package net.nateshome.rootmanager.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/**
 * The tonal steps of the Calm Lucent look, resolved from the current scheme. Only container roles are
 * used, so Material You and every fallback palette fill them. The canvas is `colorScheme.surface`.
 *
 *  - [card]: a tile or pill resting on the canvas (dark: containerHigh, light: containerLow).
 *  - [raised]: a focused or floating surface (dark: containerHighest, light: containerLowest, white).
 *  - [well]: a recess or neutral tile inside a card.
 *  - [track]: the pill that holds segments (filters, tabs); a raised segment reads clearly on it.
 *  - [selected]: the open row: [raised] with a faint primaryContainer wash.
 *
 * Depth is tone alone: no shadow, border or blur is drawn anywhere. A shadow under a translucent or
 * same-tone surface shows through as a jagged halo, so the look has none.
 */
@Immutable
class Tones(
	val card: Color,
	val raised: Color,
	val well: Color,
	val track: Color,
	val selected: Color
)

fun tonesFor(s: ColorScheme): Tones {
	val light = s.isLight()
	val raised = if (light) s.surfaceContainerLowest else s.surfaceContainerHighest
	return Tones(
		card = if (light) s.surfaceContainerLow else s.surfaceContainerHigh,
		raised = raised,
		well = if (light) s.surfaceContainerHigh else s.surfaceContainer,
		track = s.surfaceContainerHigh,
		selected = s.primaryContainer.copy(alpha = if (light) SELECTED_WASH else SELECTED_WASH_DARK).compositeOver(raised)
	)
}

/** How much primaryContainer tints the open row (light needs more to read without a shadow; dark is already bright). */
const val SELECTED_WASH = 0.35f
const val SELECTED_WASH_DARK = 0.1f

fun ColorScheme.isLight(): Boolean = surface.luminance() > 0.5f

val MaterialTheme.tones: Tones
	@Composable get() {
		val scheme = colorScheme
		return remember(scheme) { tonesFor(scheme) }
	}

/** The faint tint behind a status glyph or pill: the ink at 18%. */
const val SOFT_TINT = 0.18f

/**
 * The ink to draw text and glyphs in when they sit on their own soft tint ([SOFT_TINT]): the
 * status ink itself in dark, pulled 45% toward onSurface in light so it clears 4.5:1.
 */
fun ColorScheme.softInk(ink: Color): Color = if (isLight()) lerp(ink, onSurface, 0.45f) else ink

@Composable
fun Color.soft(): Color {
	val scheme = MaterialTheme.colorScheme
	return remember(this, scheme) { scheme.softInk(this) }
}
