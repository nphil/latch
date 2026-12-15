package net.nateshome.rootmanager.feature.root

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.IconTile
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.SelectableCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.TileTone
import net.nateshome.rootmanager.ui.icons.AppIcons

/** Loads an app's launcher icon by package; null means "none, show the neutral glyph tile". */
internal val LocalAppIcon = staticCompositionLocalOf<suspend (String) -> ImageBitmap?> { { null } }

/** An app's own icon in a circle, or until it loads (and when it has none) a quiet neutral tile. Never a letter. */
@Composable
internal fun AppIcon(packageName: String, glyph: ImageVector, selected: Boolean, size: Dp = 44.dp) {
	val load = LocalAppIcon.current
	val bitmap by produceState<ImageBitmap?>(null, packageName) { value = if (packageName.isBlank()) null else load(packageName) }
	val img = bitmap
	if (img != null) {
		Image(img, null, Modifier.size(size).clip(CircleShape))
	} else {
		IconTile(glyph, tone = if (selected) TileTone.Primary else TileTone.Neutral, size = size)
	}
}

/** An app in a list: neutral glyph, name, package, glyph badges, then [trailing] (usually a switch). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppRow(
	title: String,
	subtitle: String,
	modifier: Modifier = Modifier,
	/** The app whose launcher icon leads the row; blank shows only the [glyph]. */
	packageName: String = "",
	glyph: ImageVector = AppIcons.Root,
	badges: List<RowBadge> = emptyList(),
	selected: Boolean = false,
	onClick: () -> Unit = {},
	trailing: @Composable () -> Unit = {}
) {
	val colors = MaterialTheme.colorScheme
	SelectableCard(modifier, selected, onClick) {
		Row(
			Modifier.heightIn(min = Space.Target).padding(Space.S4),
			horizontalArrangement = Arrangement.spacedBy(Space.S4),
			verticalAlignment = Alignment.CenterVertically
		) {
			AppIcon(packageName, glyph, selected)
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
				if (subtitle.isNotBlank()) {
					Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
				if (badges.isNotEmpty()) {
					FlowRow(
						Modifier.fillMaxWidth().padding(top = Space.S1),
						horizontalArrangement = Arrangement.spacedBy(Space.S2),
						verticalArrangement = Arrangement.spacedBy(Space.S2)
					) {
						badges.forEach { StatusPill(it.kind, it.label, glyph = it.glyph ?: it.kind.glyph, labelVisible = !it.glyphOnly, compact = true) }
					}
				}
			}
			trailing()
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
