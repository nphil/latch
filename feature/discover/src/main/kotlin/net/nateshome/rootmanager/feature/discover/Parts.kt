package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.status

/** A filled or tonal button with the glyph first; 52 dp tall at least. */
@Composable
internal fun ActionButton(
	label: String,
	glyph: ImageVector,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	filled: Boolean = false
) {
	val content: @Composable () -> Unit = {
		Icon(glyph, null, Modifier.size(20.dp))
		Text(label, Modifier.padding(start = Space.S2), maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
	if (filled) {
		Button(onClick = onClick, modifier.heightIn(min = 52.dp), enabled = enabled) { content() }
	} else {
		FilledTonalButton(onClick = onClick, modifier.heightIn(min = 52.dp), enabled = enabled) { content() }
	}
}

/** A glyph-only button at the 48 dp touch size. */
@Composable
internal fun GlyphButton(glyph: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
	IconButton(onClick = onClick, modifier.size(Space.Target), enabled = enabled) { Icon(glyph, description, Modifier.size(24.dp)) }
}

/** A coloured note across the width, with an optional close. */
@Composable
internal fun Banner(text: String, kind: StatusKind, modifier: Modifier = Modifier, onDismiss: (() -> Unit)? = null) {
	val colors = MaterialTheme.status
	val tint = when (kind) {
		StatusKind.Ok -> colors.ok
		StatusKind.Bad -> colors.bad
		StatusKind.Warn -> colors.warn
		StatusKind.Info -> colors.info
		StatusKind.Off -> MaterialTheme.colorScheme.onSurfaceVariant
	}
	Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = tint.copy(alpha = 0.16f)) {
		Row(
			Modifier.padding(start = Space.Inset, end = if (onDismiss != null) Space.S1 else Space.Inset).heightIn(min = 56.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3)
		) {
			Icon(kind.glyph, null, Modifier.size(20.dp), tint = tint)
			Text(text, Modifier.weight(1f).padding(vertical = Space.S3), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
			if (onDismiss != null) GlyphButton(AppIcons.Close, "Dismiss", onDismiss)
		}
	}
}

/** A module or repository picture: the address when allowed and shown, else a neutral glyph. */
@Composable
internal fun Picture(url: String?, fallback: ImageVector, size: Dp = 44.dp, show: Boolean = true) {
	val colors = MaterialTheme.colorScheme
	val ok = show && url != null && Urls.parse(url, UrlPolicy.HTTPS_ONLY) != null
	Surface(shape = CircleShape, color = colors.primaryContainer, modifier = Modifier.size(size)) {
		Box(contentAlignment = Alignment.Center) {
			if (ok) {
				AsyncImage(url, null, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
			} else {
				Icon(fallback, null, Modifier.size(size / 2), tint = colors.onPrimaryContainer)
			}
		}
	}
}

/** A card-like row that can be tapped. */
@Composable
internal fun TapCard(
	modifier: Modifier = Modifier,
	selected: Boolean = false,
	onClick: (() -> Unit)? = null,
	content: @Composable () -> Unit
) {
	val colors = MaterialTheme.colorScheme
	Surface(
		modifier.fillMaxWidth(),
		shape = MaterialTheme.shapes.large,
		color = if (selected) colors.secondaryContainer else colors.surfaceContainer,
		border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f))
	) {
		Box(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier) { content() }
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
