package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.theme.tones

/** Which role family tints a tile. All are container roles, so Material You recolours them. */
enum class TileTone { Primary, Secondary, Tertiary, Neutral }

/** A glyph on a soft, low-emphasis disc (the container role at 60%). Decorative: no description. */
@Composable
fun IconTile(
	glyph: ImageVector,
	modifier: Modifier = Modifier,
	tone: TileTone = TileTone.Secondary,
	size: Dp = 44.dp,
	shape: Shape = CircleShape,
	glyphSize: Dp = size / 2
) {
	val c = MaterialTheme.colorScheme
	val tones = MaterialTheme.tones
	val (fill, ink) = when (tone) {
		TileTone.Primary -> c.primaryContainer.copy(alpha = TILE_WASH) to c.onPrimaryContainer
		TileTone.Secondary -> c.secondaryContainer.copy(alpha = TILE_WASH) to c.onSecondaryContainer
		TileTone.Tertiary -> c.tertiaryContainer.copy(alpha = TILE_WASH) to c.onTertiaryContainer
		TileTone.Neutral -> tones.well to c.onSurfaceVariant
	}
	Tile(glyph, modifier, fill, ink, size, shape, glyphSize)
}

/** The strength of a tinted tile or wash: a container role at this alpha over what is behind it. */
const val TILE_WASH = 0.6f

@Composable
internal fun Tile(glyph: ImageVector, modifier: Modifier, fill: Color, ink: Color, size: Dp, shape: Shape, glyphSize: Dp) {
	Box(modifier.size(size).background(fill, shape), Alignment.Center) {
		Icon(glyph, null, Modifier.size(glyphSize), tint = ink)
	}
}
