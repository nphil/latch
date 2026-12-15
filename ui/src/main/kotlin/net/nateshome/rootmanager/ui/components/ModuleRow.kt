package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.tones

/** One pill shown under a module row. */
data class RowBadge(
	val kind: StatusKind,
	/** Spoken label; shown too unless [glyphOnly]. */
	val label: String,
	val glyph: ImageVector? = null,
	val glyphOnly: Boolean = false
)

/** "5.2.2 (1571-47cdb70-main)" -> "5.2.2". Build noise in brackets never belongs in a list. */
fun shortVersion(version: String): String = version.substringBefore(" (").trim()

/**
 * A module in a list. Stateless and model-free so Magisk and Xposed modules share it.
 * [subtitle] is the short version; [description] follows it on the same single line; [badges] are
 * compact glyph facts between the two. A resting row has no container (it sits on the canvas); the
 * open row is raised by tone with a soft lift and its tile turns primary.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModuleRow(
	name: String,
	subtitle: String,
	description: String,
	enabled: Boolean,
	onEnabledChange: (Boolean) -> Unit,
	modifier: Modifier = Modifier,
	badges: List<RowBadge> = emptyList(),
	selected: Boolean = false,
	/** Non-null while picking rows: a checkbox replaces the icon and the switch is hidden. */
	checked: Boolean? = null,
	onClick: () -> Unit = {}
) {
	val colors = MaterialTheme.colorScheme
	val tones = MaterialTheme.tones
	LiftSurface(selected, tones.raised.copy(alpha = 0f), MaterialTheme.shapes.large, modifier) {
		Row(
			Modifier
				.fillMaxWidth()
				.clickable(role = if (checked != null) Role.Checkbox else Role.Button, onClick = onClick)
				.heightIn(min = 80.dp)
				.padding(horizontal = Space.S4, vertical = Space.S3),
			horizontalArrangement = Arrangement.spacedBy(Space.S4),
			verticalAlignment = Alignment.CenterVertically
		) {
			if (checked != null) {
				Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Checkbox(checked = checked, onCheckedChange = null) }
			} else {
				IconTile(AppIcons.Modules, tone = if (selected) TileTone.Primary else TileTone.Secondary)
			}
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(name, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
				// Version, badges and description share one line.
				Row(
					Modifier.fillMaxWidth(),
					horizontalArrangement = Arrangement.spacedBy(Space.S2),
					verticalAlignment = Alignment.CenterVertically
				) {
					Text(
						subtitle.ifBlank { " " }, Modifier.weight(1f, fill = false),
						style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
					)
					badges.forEach {
						StatusPill(it.kind, it.label, glyph = it.glyph ?: it.kind.glyph, labelVisible = !it.glyphOnly, compact = true)
					}
					Text(
						description.ifBlank { " " }, Modifier.weight(1f),
						style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
					)
				}
			}
			if (checked == null) {
				Switch(
					checked = enabled,
					onCheckedChange = onEnabledChange,
					modifier = Modifier.semantics { contentDescription = name }
				)
			}
		}
	}
}
