package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.icons.AppIcons

/**
 * The one title bar. Top-level screens (no [onBack]) show a large title; drill-down screens show
 * a back arrow and a smaller title. [actions] are trailing buttons (use [HeaderAction]).
 * With [LocalShowLabels] on (the default) actions are labelled tonal buttons and the back arrow reads "Back";
 * when the labelled actions would crowd the title they fold into one labelled "More" menu. With labels off
 * they are the flat glyph circles, each named by a tooltip.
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
	val showLabels = LocalShowLabels.current
	val sink = remember { HeaderSink() }
	val minHeight = if (onBack == null) 64.dp else Tokens.PrimaryButtonHeight
	// Screens sit on a Surface with the surface colour: icons follow onSurface.
	CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
		SubcomposeLayout(modifier.fillMaxWidth().heightIn(min = minHeight)) { c ->
			val gap = Space.S2.roundToPx()
			val loose = Constraints()
			val back = if (onBack == null) null else subcompose("back") { BackButton(onBack, showLabels) }.first().measure(loose)
			val backW = if (back == null) 0 else back.width + gap
			// The title always keeps this much; actions that would eat into it fold away.
			val reserve = minOf(200.dp.roundToPx(), (c.maxWidth * 0.45f).toInt())
			val room = c.maxWidth - backW - gap - reserve
			val acts = if (!showLabels) {
				subcompose("icons") { HeaderRow(HeaderMode.Icons, actions) }.map { it.measure(loose) }
			} else {
				val labelled = subcompose("labelled") { HeaderRow(HeaderMode.Labelled, actions) }.map { it.measure(loose) }
				if (labelled.sumOf { it.width } <= room) labelled else {
					subcompose("collect") { CompositionLocalProvider(LocalHeaderSink provides sink) { HeaderRow(HeaderMode.Collect, actions) } }
					if (sink.items.isEmpty()) emptyList()
					else subcompose("more") { OverflowButton(sink) }.map { it.measure(loose) }
				}
			}
			val actW = acts.sumOf { it.width }
			val titleW = (c.maxWidth - backW - actW - if (acts.isEmpty()) 0 else gap).coerceAtLeast(0)
			val titleP = subcompose("title") { TitleBlock(title, subtitle, onBack == null) }.first().measure(Constraints(maxWidth = titleW))
			val h = maxOf(c.minHeight, back?.height ?: 0, titleP.height, acts.maxOfOrNull { it.height } ?: 0)
			layout(c.maxWidth, h) {
				back?.place(0, (h - back.height) / 2)
				titleP.place(backW, (h - titleP.height) / 2)
				var x = c.maxWidth - actW
				acts.forEach { it.place(x, (h - it.height) / 2); x += it.width }
			}
		}
	}
}

@Composable
private fun TitleBlock(title: String, subtitle: String?, large: Boolean) {
	Column(verticalArrangement = Arrangement.spacedBy(Space.S1)) {
		Text(
			title,
			Modifier.semantics { heading() },
			style = if (large) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge,
			color = MaterialTheme.colorScheme.onBackground,
			maxLines = if (large) 2 else 1,
			overflow = TextOverflow.Ellipsis
		)
		if (subtitle != null) {
			Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

@Composable
private fun BackButton(onBack: () -> Unit, showLabels: Boolean) {
	if (showLabels) {
		Row(
			Modifier.heightIn(min = Tokens.ButtonHeight).clip(CircleShape).clickable(role = Role.Button, onClick = onBack).padding(start = Space.S3, end = Space.S4),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S2)
		) {
			Icon(AppIcons.Back, contentDescription = null, Modifier.size(24.dp))
			Text("Back", style = MaterialTheme.typography.labelLarge)
		}
	} else {
		LabelTip("Back") { IconButton(onClick = onBack) { Icon(AppIcons.Back, contentDescription = "Back") } }
	}
}

/** How [HeaderAction]s draw: flat glyph circles, labelled tonal buttons, or not at all (they only register for the "More" menu). */
private enum class HeaderMode { Icons, Labelled, Collect }

private val LocalHeaderMode = compositionLocalOf { HeaderMode.Icons }

private class HeaderSpec(val glyph: ImageVector, val label: String, val onClick: State<() -> Unit>, val enabled: State<Boolean>)

private class HeaderSink { val items = mutableStateListOf<HeaderSpec>() }

private val LocalHeaderSink = compositionLocalOf<HeaderSink?> { null }

@Composable
private fun HeaderRow(mode: HeaderMode, actions: @Composable RowScope.() -> Unit) {
	CompositionLocalProvider(LocalHeaderMode provides mode) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) { actions() }
	}
}

@Composable
private fun OverflowButton(sink: HeaderSink) {
	var open by remember { mutableStateOf(false) }
	Box {
		ActionButton("More", { open = true }, glyph = AppIcons.More)
		DropdownMenu(open, { open = false }) {
			sink.items.forEach { a ->
				DropdownMenuItem(
					text = { Text(a.label) },
					leadingIcon = { Icon(a.glyph, contentDescription = null) },
					enabled = a.enabled.value,
					onClick = { open = false; a.onClick.value() }
				)
			}
		}
	}
}

/**
 * One trailing action of a [ScreenHeader]. [description] is its name: it is the visible label of the tonal button
 * when labels are on, the screen-reader name and tooltip of the flat 48 dp glyph circle when they are off (no shadow either way).
 */
@Composable
fun HeaderAction(glyph: ImageVector, description: String, onClick: () -> Unit, enabled: Boolean = true) {
	when (LocalHeaderMode.current) {
		HeaderMode.Collect -> {
			val sink = LocalHeaderSink.current ?: return
			val click = rememberUpdatedState(onClick)
			val on = rememberUpdatedState(enabled)
			DisposableEffect(glyph, description) {
				val spec = HeaderSpec(glyph, description, click, on)
				sink.items.add(spec)
				onDispose { sink.items.remove(spec) }
			}
		}
		HeaderMode.Labelled -> ActionButton(description, onClick, glyph = glyph, enabled = enabled)
		HeaderMode.Icons -> {
			val colors = MaterialTheme.colorScheme
			LabelTip(description) {
				IconButton(
					onClick = onClick,
					enabled = enabled,
					colors = IconButtonDefaults.iconButtonColors(
						containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurfaceVariant,
						disabledContainerColor = colors.surfaceContainerHigh.copy(alpha = 0.5f), disabledContentColor = colors.onSurface.copy(alpha = 0.38f)
					)
				) { Icon(glyph, contentDescription = description) }
			}
		}
	}
}

/** Trailing-lambda form: `HeaderAction(glyph, "More", enabled = busy.not()) { open = true }`. */
@Composable
fun HeaderAction(glyph: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) =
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
