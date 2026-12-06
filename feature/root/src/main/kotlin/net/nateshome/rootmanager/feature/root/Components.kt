package net.nateshome.rootmanager.feature.root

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

/** An app in a list: neutral glyph, name, package, glyph badges, then [trailing] (usually a switch). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppRow(
	title: String,
	subtitle: String,
	modifier: Modifier = Modifier,
	glyph: ImageVector = AppIcons.Root,
	badges: List<RowBadge> = emptyList(),
	selected: Boolean = false,
	onClick: () -> Unit = {},
	trailing: @Composable () -> Unit = {}
) {
	val colors = MaterialTheme.colorScheme
	Surface(
		modifier.fillMaxWidth(),
		shape = MaterialTheme.shapes.large,
		color = if (selected) colors.secondaryContainer else colors.surfaceContainer,
		border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f))
	) {
		Row(
			Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = Space.Target).padding(Space.S4),
			horizontalArrangement = Arrangement.spacedBy(Space.S4),
			verticalAlignment = Alignment.CenterVertically
		) {
			Surface(shape = CircleShape, color = colors.primaryContainer, modifier = Modifier.size(44.dp)) {
				Box(contentAlignment = Alignment.Center) {
					Icon(glyph, null, Modifier.size(22.dp), tint = colors.onPrimaryContainer)
				}
			}
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
				if (subtitle.isNotBlank()) {
					Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
				if (badges.isNotEmpty()) {
					FlowRow(
						Modifier.fillMaxWidth().padding(top = Space.S1),
						horizontalArrangement = Arrangement.spacedBy(Space.S2),
						verticalArrangement = Arrangement.spacedBy(Space.S2)
					) {
						badges.forEach { StatusPill(it.kind, it.label, glyph = it.glyph ?: it.kind.glyph, labelVisible = !it.glyphOnly) }
					}
				}
			}
			trailing()
		}
	}
}

/** Title with a back arrow (when [onBack] is given) and trailing actions. */
@Composable
internal fun BackHeader(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
	Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
		if (onBack != null) IconButton(onClick = onBack, Modifier.size(Space.Target)) { Icon(AppIcons.Back, "Back") }
		Text(
			title, Modifier.weight(1f).padding(start = if (onBack == null) 0.dp else Space.S1),
			style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground
		)
		trailing()
	}
}

/** A glyph-only action with a spoken label. 48dp. */
@Composable
internal fun GlyphButton(glyph: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
	IconButton(onClick = onClick, modifier.size(Space.Target)) { Icon(glyph, description, Modifier.size(24.dp)) }
}

@Composable
internal fun SwitchRow(
	title: String,
	checked: Boolean,
	onCheckedChange: (Boolean) -> Unit,
	modifier: Modifier = Modifier,
	hint: String? = null
) {
	Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
			Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
			if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		Switch(checked = checked, onCheckedChange = onCheckedChange)
	}
}

/** One-of-several choice as chips under a title. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun <T> ChoiceRow(
	title: String,
	options: List<Pair<T, String>>,
	selected: T?,
	onSelect: (T) -> Unit,
	modifier: Modifier = Modifier
) {
	Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
		Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			options.forEach { (value, label) ->
				FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(label) }, modifier = Modifier.heightIn(min = Space.Target))
			}
		}
	}
}

@Composable
internal fun SearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
	OutlinedTextField(
		value = query,
		onValueChange = onQueryChange,
		modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
		singleLine = true,
		placeholder = { Text("Search") },
		leadingIcon = { Icon(AppIcons.Discover, null, Modifier.size(20.dp)) },
		trailingIcon = if (query.isEmpty()) null else ({
			IconButton(onClick = { onQueryChange("") }) { Icon(AppIcons.Close, "Clear search", Modifier.size(20.dp)) }
		}),
		shape = MaterialTheme.shapes.large,
		keyboardOptions = KeyboardOptions.Default
	)
}

/** A line of facts under a title in the cards of detail and settings. */
@Composable
internal fun SubtleText(text: String, modifier: Modifier = Modifier) {
	Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
