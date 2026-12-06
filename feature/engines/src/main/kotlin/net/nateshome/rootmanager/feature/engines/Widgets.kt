package net.nateshome.rootmanager.feature.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.theme.MonoTextStyle

/** A scrolling page, centred and capped in width. [bottomBar] stays below the scrolling content. */
@Composable
internal fun PageColumn(modifier: Modifier = Modifier, bottomBar: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
	Column(modifier.fillMaxSize().contentWidth()) {
		Column(
			Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.S4),
			verticalArrangement = Arrangement.spacedBy(Space.S4)
		) { content() }
		// Pinned: the content scrolls above it, so the action is always in reach and in view.
		if (bottomBar != null) {
			Column(
				Modifier.fillMaxWidth().padding(horizontal = Space.S4).padding(top = Space.S2, bottom = Space.S3),
				verticalArrangement = Arrangement.spacedBy(Space.S1)
			) { bottomBar() }
		}
	}
}

@Composable
internal fun SubtleText(text: String, modifier: Modifier = Modifier) {
	Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Text in the monospace face, for hashes and paths. */
@Composable
internal fun MonoText(text: String, modifier: Modifier = Modifier) {
	Text(text, modifier, style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurface)
}

/** A label above a value, for the facts of the confirm page. */
@Composable
internal fun LabeledValue(label: String, modifier: Modifier = Modifier, value: @Composable () -> Unit) {
	Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
		Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		value()
	}
}

/** The first 12 hex digits of a SHA-256, enough to recognise it; the whole value sits on the package page. */
internal fun shortHash(sha256: String): String = sha256.take(12) + "\u2026"

/** "3 min ago" for a fetch time; the screens show it next to stale data. */
fun ageText(nowMillis: Long, thenMillis: Long): String {
	val minutes = ((nowMillis - thenMillis).coerceAtLeast(0) / 60_000)
	return when {
		minutes < 1 -> "just now"
		minutes < 60 -> "$minutes min ago"
		minutes < 60 * 24 -> "${minutes / 60} h ago"
		else -> "${minutes / (60 * 24)} d ago"
	}
}

/** Bytes as "11.4 MB". */
fun sizeText(bytes: Long): String = when {
	bytes <= 0 -> ""
	bytes < 1024 * 1024 -> "${bytes / 1024} KB"
	else -> "%.1f MB".format(java.util.Locale.ROOT, bytes / 1048576.0)
}
