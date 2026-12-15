package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.icons.AppIcons

/**
 * Nothing here yet: a 48 dp glyph on a soft 96 dp tile, one line, one optional action. [body] only when it carries
 * information the title does not.
 */
@Composable
fun EmptyState(
	title: String,
	body: String = "",
	modifier: Modifier = Modifier,
	icon: ImageVector = AppIcons.Modules,
	actionLabel: String? = null,
	onAction: () -> Unit = {}
) {
	CenteredMessage(modifier, icon, TileTone.Secondary, title, body) {
		if (actionLabel != null) ActionButton(actionLabel, onAction)
	}
}

/** Something failed. Says what, once, and offers Retry. */
@Composable
fun ErrorState(
	message: String,
	modifier: Modifier = Modifier,
	title: String = "Could not load",
	onRetry: (() -> Unit)? = null
) {
	CenteredMessage(modifier, AppIcons.Warning, null, title, message) {
		if (onRetry != null) ActionButton("Retry", onRetry, glyph = AppIcons.Refresh)
	}
}

/** First load in flight. */
@Composable
fun LoadingState(label: String, modifier: Modifier = Modifier) {
	Column(
		modifier.fillMaxWidth().padding(Space.S7),
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		CircularProgressIndicator()
		Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}

@Composable
private fun CenteredMessage(
	modifier: Modifier,
	icon: ImageVector,
	tone: TileTone?,
	title: String,
	body: String,
	action: @Composable () -> Unit
) {
	Box(modifier.fillMaxWidth().padding(Space.S6), contentAlignment = Alignment.Center) {
		Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			if (tone != null) {
				IconTile(icon, tone = tone, size = Tokens.EmptyTile, glyphSize = Tokens.EmptyGlyph)
			} else {
				val c = MaterialTheme.colorScheme
				Tile(icon, Modifier, c.errorContainer.copy(alpha = TILE_WASH), c.onErrorContainer, Tokens.EmptyTile, CircleShape, Tokens.EmptyGlyph)
			}
			Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
			if (body.isNotBlank()) {
				Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
			}
			action()
		}
	}
}
