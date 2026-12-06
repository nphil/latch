package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.icons.AppIcons

@Composable
private fun RowText(title: String, caption: String?, enabled: Boolean, modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S1)) {
		Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) colors.onSurface else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
		if (caption != null) Text(caption, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
	}
}

/**
 * An on/off setting: 56 dp at least, optional leading [glyph], one-line [title]. Add a [caption]
 * only when it says something the title does not.
 */
@Composable
fun ToggleRow(
	title: String,
	checked: Boolean,
	onCheckedChange: (Boolean) -> Unit,
	modifier: Modifier = Modifier,
	glyph: ImageVector? = null,
	caption: String? = null,
	enabled: Boolean = true
) {
	Row(
		modifier
			.fillMaxWidth()
			.heightIn(min = 56.dp)
			.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
			.padding(vertical = Space.S2),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		if (glyph != null) Icon(glyph, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		RowText(title, caption, enabled, Modifier.weight(1f))
		Switch(checked = checked, onCheckedChange = null, enabled = enabled)
	}
}

/**
 * A row that opens something: 56 dp at least, optional leading [glyph], one-line [title],
 * an optional short [value] and a chevron.
 */
@Composable
fun NavRow(
	title: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	glyph: ImageVector? = null,
	value: String? = null,
	caption: String? = null,
	enabled: Boolean = true
) {
	Row(
		modifier
			.fillMaxWidth()
			.heightIn(min = 56.dp)
			.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
			.padding(vertical = Space.S2),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		if (glyph != null) Icon(glyph, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		RowText(title, caption, enabled, Modifier.weight(1f))
		if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
		Icon(AppIcons.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}
