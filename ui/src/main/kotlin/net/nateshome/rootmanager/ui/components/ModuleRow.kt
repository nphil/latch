package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
 * [subtitle] is the short version; [description] shows on one line; [badges] are glyph facts.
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
	Surface(
		modifier.fillMaxWidth(),
		shape = MaterialTheme.shapes.large,
		color = if (selected) colors.secondaryContainer else colors.surfaceContainer,
		border = if (selected) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f))
	) {
		Row(
			Modifier
				.fillMaxWidth()
				.clickable(role = if (checked != null) Role.Checkbox else Role.Button, onClick = onClick)
				.heightIn(min = 112.dp)
				.padding(Space.S4),
			horizontalArrangement = Arrangement.spacedBy(Space.S4),
			verticalAlignment = Alignment.CenterVertically
		) {
			if (checked != null) {
				Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Checkbox(checked = checked, onCheckedChange = null) }
			} else {
				Surface(shape = CircleShape, color = colors.primaryContainer, modifier = Modifier.size(44.dp)) {
					Box(contentAlignment = Alignment.Center) {
						Icon(AppIcons.Modules, null, Modifier.size(22.dp), tint = colors.onPrimaryContainer)
					}
				}
			}
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(name, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
				// Version and badges share one line of fixed height, so every row is the same height.
				Row(
					Modifier.fillMaxWidth().heightIn(min = Tokens.ChipHeight),
					horizontalArrangement = Arrangement.spacedBy(Space.S2),
					verticalAlignment = Alignment.CenterVertically
				) {
					Text(
						subtitle.ifBlank { " " }, Modifier.weight(1f, fill = false),
						style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
					)
					badges.forEach {
						StatusPill(it.kind, it.label, glyph = it.glyph ?: it.kind.glyph, labelVisible = !it.glyphOnly)
					}
				}
				Text(description.ifBlank { " " }, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
