package net.nateshome.rootmanager.feature.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.MonoTextStyle
import net.nateshome.rootmanager.ui.theme.status

/** Widest a page grows on a tablet; the rest stays empty rather than stretching cards. */
private val PageWidth = 840.dp

/** A scrolling page, centred and capped in width. [bottomBar] stays below the scrolling content. */
@Composable
internal fun PageColumn(modifier: Modifier = Modifier, bottomBar: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
	Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
		Column(Modifier.widthIn(max = PageWidth).fillMaxSize()) {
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

@Composable
internal fun SubtleText(text: String, modifier: Modifier = Modifier) {
	Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Text in the monospace face, for hashes and paths. */
@Composable
internal fun MonoText(text: String, modifier: Modifier = Modifier) {
	Text(text, modifier, style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurface)
}

/** A line with a glyph: the warning and check notes. */
@Composable
internal fun NoteRow(kind: StatusKind, text: String, modifier: Modifier = Modifier) {
	val colors = MaterialTheme.status
	val tint = when (kind) {
		StatusKind.Ok -> colors.ok
		StatusKind.Bad -> colors.bad
		StatusKind.Warn -> colors.warn
		StatusKind.Info -> colors.info
		StatusKind.Off -> colors.off
	}
	Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = tint.copy(alpha = 0.14f)) {
		Row(
			Modifier.padding(horizontal = Space.Inset, vertical = Space.S3),
			verticalAlignment = Alignment.Top,
			horizontalArrangement = Arrangement.spacedBy(Space.S3)
		) {
			Icon(kind.glyph, null, Modifier.size(20.dp), tint = tint)
			Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
		}
	}
}

/** A label above a value, for the facts of the confirm page. */
@Composable
internal fun LabeledValue(label: String, modifier: Modifier = Modifier, value: @Composable () -> Unit) {
	Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
		Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		value()
	}
}

@Composable
internal fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, hint: String? = null) {
	Row(
		Modifier.fillMaxWidth().heightIn(min = 56.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
			Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
			if (hint != null) SubtleText(hint)
		}
		Switch(checked = checked, onCheckedChange = onCheckedChange)
	}
}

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
