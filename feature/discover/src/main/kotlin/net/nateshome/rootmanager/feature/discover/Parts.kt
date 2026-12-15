package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import net.nateshome.rootmanager.ui.components.LabelTip
import net.nateshome.rootmanager.ui.components.LocalShowLabels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.IconTile
import net.nateshome.rootmanager.ui.components.TileTone
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.tones

/** A glyph-only button at the 48 dp touch size. */
@Composable
internal fun GlyphButton(glyph: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
	val button: @Composable () -> Unit = { IconButton(onClick = onClick, modifier.size(Space.Target), enabled = enabled) { Icon(glyph, description, Modifier.size(24.dp)) } }
	if (LocalShowLabels.current) button() else LabelTip(description, content = button)
}

/** A module or repository picture: the address when allowed and shown, else a neutral glyph. */
@Composable
internal fun Picture(url: String?, fallback: ImageVector, size: Dp = 44.dp, show: Boolean = true) {
	val ok = show && url != null && Urls.parse(url, UrlPolicy.HTTPS_ONLY) != null
	if (ok) {
		AsyncImage(url, null, Modifier.size(size).clip(CircleShape).background(MaterialTheme.tones.well), contentScale = ContentScale.Crop)
	} else {
		IconTile(fallback, size = size, tone = TileTone.Primary)
	}
}

/** One label with a value beside it, for the info section. */
@Composable
internal fun InfoRow(label: String, value: String, modifier: Modifier = Modifier) {
	Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
		Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		Text(
			value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
			maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End
		)
	}
}

/** A tappable line that opens a link outside the app. */
@Composable
internal fun LinkRow(glyph: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
	Row(
		modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = Space.Target),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		Icon(glyph, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
		Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
		Icon(AppIcons.OpenOut, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}

/** A text field as a recess: the `well` tone in a pill, with no outline and no underline. */
@Composable
internal fun WellField(
	value: String,
	onChange: (String) -> Unit,
	placeholder: String,
	leading: ImageVector,
	modifier: Modifier = Modifier,
	trailing: (@Composable () -> Unit)? = null,
	keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
	val well = MaterialTheme.tones.well
	val none = Color.Transparent
	TextField(
		value, onChange, modifier.fillMaxWidth(),
		placeholder = { Text(placeholder) },
		singleLine = true,
		shape = CircleShape,
		leadingIcon = { Icon(leading, null, Modifier.size(20.dp)) },
		trailingIcon = trailing,
		keyboardOptions = keyboardOptions,
		colors = TextFieldDefaults.colors(
			focusedContainerColor = well, unfocusedContainerColor = well, disabledContainerColor = well, errorContainerColor = well,
			focusedIndicatorColor = none, unfocusedIndicatorColor = none, disabledIndicatorColor = none, errorIndicatorColor = none
		)
	)
}
