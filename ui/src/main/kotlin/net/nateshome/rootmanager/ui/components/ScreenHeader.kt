package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.draw.shadow
import net.nateshome.rootmanager.ui.theme.tones
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.icons.AppIcons

/**
 * The one title bar. Top-level screens (no [onBack]) show a large title; drill-down screens show
 * a back arrow and a smaller title. [actions] are trailing icon buttons (use [HeaderAction]).
 * Status-bar insets are handled by the shell, so this sits clear of the clock on every device.
 */
@Composable
fun ScreenHeader(
	title: String,
	modifier: Modifier = Modifier,
	onBack: (() -> Unit)? = null,
	subtitle: String? = null,
	actions: @Composable RowScope.() -> Unit = {}
) {
	// Screens sit on a Surface with the surface colour: icons follow onSurface.
	CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
	Row(
		modifier.fillMaxWidth().heightIn(min = if (onBack == null) 64.dp else Tokens.PrimaryButtonHeight),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S2)
	) {
		if (onBack != null) {
			IconButton(onClick = onBack) { Icon(AppIcons.Back, contentDescription = "Back") }
		}
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
			Text(
				title,
				Modifier.semantics { heading() },
				style = if (onBack == null) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge,
				color = MaterialTheme.colorScheme.onBackground,
				maxLines = if (onBack == null) 2 else 1,
				overflow = TextOverflow.Ellipsis
			)
			if (subtitle != null) {
				Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		actions()
	}
	}
}

/** One trailing icon action of a [ScreenHeader]: a quiet 48 dp tonal circle, named for screen readers. */
@Composable
fun HeaderAction(glyph: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit, enabled: Boolean = true) {
	val tones = MaterialTheme.tones
	IconButton(
		onClick = onClick,
		modifier = Modifier.shadow(tones.lift, CircleShape),
		enabled = enabled,
		colors = IconButtonDefaults.iconButtonColors(containerColor = tones.card, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
	) { Icon(glyph, contentDescription = description) }
}

/** Trailing-lambda form: `HeaderAction(glyph, "More", enabled = busy.not()) { open = true }`. */
@Composable
fun HeaderAction(glyph: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) =
	HeaderAction(glyph, description, onClick, enabled)

/** Old name of [ScreenHeader]. */
@Deprecated("Use ScreenHeader", ReplaceWith("ScreenHeader(title, modifier, subtitle = summary, actions = { trailing?.invoke() })"))
@Composable
fun ScreenTitle(
	title: String,
	modifier: Modifier = Modifier,
	summary: String? = null,
	trailing: (@Composable () -> Unit)? = null
) = ScreenHeader(title, modifier, subtitle = summary, actions = { trailing?.invoke() })
