package net.nateshome.rootmanager.feature.xposed

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
