package net.nateshome.rootmanager.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The tonal steps of the Calm Lucent look, resolved from the current scheme. Only container roles are
 * used, so Material You and every fallback palette fill them. The canvas is `colorScheme.surface`.
 *
 *  - [card]: a tile or pill resting on the canvas (dark: containerHigh, light: containerLow).
 *  - [raised]: a focused or floating surface (dark: containerHighest, light: containerLowest, white).
 *  - [well]: a recess or neutral tile inside a card.
 *
 * Depth is tone first. A soft shadow ([lift], [raisedLift]) is added once, never a border or a blur.
 */
@Immutable
class Tones(
	val card: Color,
	val raised: Color,
	val well: Color,
	/** Shadow under a [card]; none in dark, where tone alone separates it. */
	val lift: Dp,
	/** Shadow under a [raised] surface. */
	val raisedLift: Dp
)

fun tonesFor(s: ColorScheme): Tones =
	if (s.isLight()) Tones(card = s.surfaceContainerLow, raised = s.surfaceContainerLowest, well = s.surfaceContainerHigh, lift = 2.dp, raisedLift = 6.dp)
	else Tones(card = s.surfaceContainerHigh, raised = s.surfaceContainerHighest, well = s.surfaceContainer, lift = 0.dp, raisedLift = 3.dp)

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
