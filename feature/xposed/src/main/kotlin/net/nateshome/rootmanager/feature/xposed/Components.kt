package net.nateshome.rootmanager.feature.xposed

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.status

/** Loads an app's launcher icon; null means "none, show the neutral glyph". */
fun interface IconLoader {
	suspend fun load(packageName: String): ImageBitmap?
}

/** An app's own icon, or a neutral glyph (never a letter). */
@Composable
internal fun AppAvatar(packageName: String, icons: IconLoader, modifier: Modifier = Modifier, size: Dp = 44.dp, glyph: ImageVector = AppIcons.Modules) {
	val bitmap by produceState<ImageBitmap?>(null, packageName) { value = icons.load(packageName) }
	val colors = MaterialTheme.colorScheme
	val img = bitmap
	if (img != null) {
		Image(img, null, modifier.size(size).clip(CircleShape))
	} else {
		Surface(modifier.size(size), shape = CircleShape, color = colors.primaryContainer) {
			Box(contentAlignment = Alignment.Center) {
				Icon(glyph, null, Modifier.size(size / 2), tint = colors.onPrimaryContainer)
			}
		}
	}
}

@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
	OutlinedTextField(
		value = query,
		onValueChange = onQuery,
		modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
		singleLine = true,
		shape = MaterialTheme.shapes.large,
		placeholder = { Text("Search") },
		leadingIcon = { Icon(AppIcons.Discover, "Search") },
		trailingIcon = {
			if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }, Modifier.size(Space.Target)) { Icon(AppIcons.Close, "Clear search") }
		},
	)
}

/** One line of news (an error or a result) with a dismiss glyph. */
@Composable
internal fun MessageBar(text: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
	Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
		Row(
			Modifier.padding(start = Space.Inset, end = Space.S1, top = Space.S1, bottom = Space.S1),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3),
		) {
			Icon(AppIcons.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
			Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
			IconButton(onClick = onDismiss, Modifier.size(Space.Target)) { Icon(AppIcons.Close, "Dismiss") }
		}
	}
}

/** Shown while a write waits for a soft reboot. [onReboot] null hides the button. */
@Composable
internal fun RebootBanner(onReboot: (() -> Unit)?, modifier: Modifier = Modifier) {
	val warn = MaterialTheme.status.warn
	Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = warn.copy(alpha = 0.16f)) {
		Row(
			Modifier.padding(horizontal = Space.Inset, vertical = Space.S2),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3),
		) {
			Icon(AppIcons.Warning, "Changes wait for a soft reboot", Modifier.size(22.dp), tint = warn)
			Text("Soft reboot to apply", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
			if (onReboot != null) {
				FilledTonalButton(onClick = onReboot, Modifier.heightIn(min = 52.dp)) {
					Icon(AppIcons.Power, null, Modifier.size(20.dp))
					Text("Reboot", Modifier.padding(start = Space.S2))
				}
			}
		}
	}
}
