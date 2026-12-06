package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.status

/** Nothing here yet: a glyph, one line, one optional action. */
@Composable
fun EmptyState(
	title: String,
	body: String,
	modifier: Modifier = Modifier,
	icon: ImageVector = AppIcons.Modules,
	actionLabel: String? = null,
	onAction: () -> Unit = {}
) {
	CenteredMessage(modifier, icon, MaterialTheme.colorScheme.onSurfaceVariant, title, body) {
		if (actionLabel != null) FilledTonalButton(onClick = onAction, Modifier.heightIn(min = 52.dp)) { Text(actionLabel) }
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
	CenteredMessage(modifier, AppIcons.Warning, MaterialTheme.status.bad, title, message) {
		if (onRetry != null) FilledTonalButton(onClick = onRetry, Modifier.heightIn(min = 52.dp)) { Icon(AppIcons.Refresh, null, Modifier.size(20.dp)); Text("Retry", Modifier.padding(start = Space.S2)) }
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

/**
 * Old data stays on screen with a slim notice above it. [ageText] is already
 * words ("14 min ago"); the data is real, just not fresh.
 */
@Composable
fun StaleBanner(ageText: String, modifier: Modifier = Modifier, onRefresh: (() -> Unit)? = null) {
	Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.status.warn.copy(alpha = 0.16f)) {
		Row(
			Modifier.padding(start = Space.Inset, end = Space.S2, top = Space.S1, bottom = Space.S1),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3)
		) {
			Icon(AppIcons.Clock, "Last checked", Modifier.size(18.dp), tint = MaterialTheme.status.warn)
			Text(
				"$ageText",
				Modifier.weight(1f),
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurface
			)
			if (onRefresh != null) TextButton(onClick = onRefresh) { Text("Refresh") }
		}
	}
}

@Composable
private fun CenteredMessage(
	modifier: Modifier,
	icon: ImageVector,
	tint: androidx.compose.ui.graphics.Color,
	title: String,
	body: String,
	action: @Composable () -> Unit
) {
	Box(modifier.fillMaxWidth().padding(Space.S6), contentAlignment = Alignment.Center) {
		Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			Icon(icon, null, Modifier.size(40.dp), tint = tint)
			Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
			if (body.isNotBlank()) {
				Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
			}
			action()
		}
	}
}
