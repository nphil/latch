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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.icons.AppIcons

/** One pill shown under a module row. */
data class RowBadge(val kind: StatusKind, val label: String)

/**
 * A module in a list. Stateless and model-free so Magisk and Xposed modules share it.
 * [subtitle] is "version, author"; [badges] are short facts (Update ready, Needs reboot).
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
	onClick: () -> Unit = {}
) {
	val colors = MaterialTheme.colorScheme
	Surface(
		modifier.fillMaxWidth(),
		shape = MaterialTheme.shapes.large,
		color = if (selected) colors.secondaryContainer else colors.surfaceContainer,
		border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f))
	) {
		Row(
			Modifier
				.clickable(role = Role.Button, onClick = onClick)
				.heightIn(min = Space.Target)
				.padding(Space.Inset),
			horizontalArrangement = Arrangement.spacedBy(Space.S3),
			verticalAlignment = Alignment.Top
		) {
			Surface(shape = CircleShape, color = colors.primaryContainer, modifier = Modifier.size(40.dp)) {
				Box(contentAlignment = Alignment.Center) {
					Icon(AppIcons.Modules, null, Modifier.size(22.dp), tint = colors.onPrimaryContainer)
				}
			}
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(name, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
				Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
				if (description.isNotBlank()) {
					Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
				}
				if (badges.isNotEmpty()) {
					FlowRow(
						Modifier.fillMaxWidth().padding(top = Space.S1),
						horizontalArrangement = Arrangement.spacedBy(Space.S2),
						verticalArrangement = Arrangement.spacedBy(Space.S2)
					) { badges.forEach { StatusPill(it.kind, it.label) } }
				}
			}
			Switch(checked = enabled, onCheckedChange = onEnabledChange)
		}
	}
}
