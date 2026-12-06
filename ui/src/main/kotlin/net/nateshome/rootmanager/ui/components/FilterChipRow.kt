package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** One filter. */
data class ChipOption(val id: String, val label: String, val glyph: ImageVector? = null)

/**
 * Filters on ONE line that scrolls sideways, with a fade at the end while more is off screen.
 * Never wraps. Several can be on ([selectedIds]); for a single choice, keep one id.
 */
@Composable
fun FilterChipRow(
	options: List<ChipOption>,
	selectedIds: Set<String>,
	onToggle: (String) -> Unit,
	modifier: Modifier = Modifier
) {
	val scroll = rememberScrollState()
	val fade = Space.S7
	Row(
		modifier
			.fillMaxWidth()
			.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
			.drawWithContent {
				drawContent()
				if (scroll.canScrollForward) {
					val w = fade.toPx()
					drawRect(
						Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
						topLeft = androidx.compose.ui.geometry.Offset(size.width - w, 0f),
						size = androidx.compose.ui.geometry.Size(w, size.height),
						blendMode = BlendMode.DstIn
					)
				}
			}
			.horizontalScroll(scroll)
			.padding(end = fade),
		horizontalArrangement = Arrangement.spacedBy(Space.S2),
		verticalAlignment = Alignment.CenterVertically
	) {
		options.forEach { o ->
			FilterChip(
				selected = o.id in selectedIds,
				onClick = { onToggle(o.id) },
				label = { Text(o.label, maxLines = 1) },
				leadingIcon = o.glyph?.let { g -> { Icon(g, null, Modifier.size(18.dp)) } },
				shape = Tokens.ChipShape
			)
		}
	}
}
