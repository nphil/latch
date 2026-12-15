package net.nateshome.rootmanager.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * Whether glyphs carry a visible word (Settings > Appearance > Show labels). On by default. With it on, the
 * rail and bottom bar name every place, header actions are labelled buttons, and glyph-only pills show their
 * word. With it off the look is glyphs alone, each named by a tooltip on long-press or hover ([LabelTip]).
 * Every primitive takes its word from the `contentDescription` it already has, so screens pass nothing extra.
 */
val LocalShowLabels = staticCompositionLocalOf { true }

/** A glyph-only control's name as a tooltip (long-press, hover or keyboard focus). Used when labels are off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelTip(text: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
	TooltipBox(
		positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
		tooltip = { PlainTooltip { Text(text) } },
		state = rememberTooltipState(),
		modifier = modifier,
		content = content
	)
}
