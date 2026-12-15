package net.nateshome.rootmanager.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.theme.AppMotion
import net.nateshome.rootmanager.ui.theme.tones

/** One filter. */
data class ChipOption(val id: String, val label: String, val glyph: ImageVector? = null)

/**
 * Filters as ONE quiet pill on a single line that scrolls sideways, with a fade at the end while more is off
 * screen. Never wraps. An on segment is raised by tone (no shadow) with a primary glyph; off segments have
 * no container. Several can be on ([selectedIds]); for a single choice, keep one id.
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
	val tones = MaterialTheme.tones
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
			.padding(end = fade)
	) {
		Row(
			Modifier.background(tones.track, CircleShape).padding(horizontal = Space.S1),
			horizontalArrangement = Arrangement.spacedBy(Space.S1),
			verticalAlignment = Alignment.CenterVertically
		) {
			options.forEach { o -> Segment(o, o.id in selectedIds) { onToggle(o.id) } }
		}
	}
}

@Composable
private fun Segment(option: ChipOption, on: Boolean, onToggle: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val tones = MaterialTheme.tones
	val fill by animateColorAsState(if (on) tones.selected else tones.selected.copy(alpha = 0f), AppMotion.effects(), label = "chip fill")
	// A 48 dp touch box around a 40 dp segment.
	val source = remember { MutableInteractionSource() }
	Row(
		Modifier
			.heightIn(min = Space.Target)
			.toggleable(value = on, interactionSource = source, indication = null, role = Role.Checkbox, onValueChange = { onToggle() })
			.padding(vertical = Space.S1),
		verticalAlignment = Alignment.CenterVertically
	) {
		Row(
			Modifier
				.heightIn(min = 40.dp)
				.clip(CircleShape)
				.background(fill)
				.indication(source, LocalIndication.current)
				.padding(horizontal = Space.S3 + 2.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			option.glyph?.let { g ->
				Icon(g, null, Modifier.size(18.dp), tint = if (on) colors.primary else colors.onSurfaceVariant)
			}
			if (option.label.isNotEmpty()) {
				Text(
					option.label,
					Modifier.padding(start = if (option.glyph != null) Space.S2 - 2.dp else 0.dp),
					style = MaterialTheme.typography.labelLarge,
					color = if (on) colors.onSurface else colors.onSurfaceVariant,
					maxLines = 1
				)
			}
		}
	}
}
