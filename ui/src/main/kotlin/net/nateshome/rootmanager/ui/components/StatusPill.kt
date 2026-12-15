package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.SOFT_TINT
import net.nateshome.rootmanager.ui.theme.StatusColors
import net.nateshome.rootmanager.ui.theme.soft
import net.nateshome.rootmanager.ui.theme.status

/** What a pill reports. Each kind has its own glyph, so colour is never the only signal. */
enum class StatusKind(val glyph: ImageVector) {
	Ok(AppIcons.Check),
	Bad(AppIcons.Close),
	Warn(AppIcons.Warning),
	Info(AppIcons.Info),
	Off(AppIcons.Dash)
}

private fun StatusColors.ink(kind: StatusKind): Color = when (kind) {
	StatusKind.Ok -> ok
	StatusKind.Bad -> bad
	StatusKind.Warn -> warn
	StatusKind.Info -> info
	StatusKind.Off -> off
}

/** The status ink for [kind], on its own: glyphs and text that sit straight on a surface (never on a tint). */
@Composable
fun StatusKind.ink(): Color = MaterialTheme.status.ink(this)

/**
 * Glyph, then a short word, on a soft tint of the status colour (18%). Grows with its text (never a fixed
 * height). Pass [glyph] for a more specific symbol, [labelVisible] = false for a glyph-only pill (it shows its word anyway while
 * [LocalShowLabels] is on, which is the default); [description]
 * is what a screen reader says (defaults to the label). [compact] is the 24 dp pill that sits inside a row.
 */
@Composable
fun StatusPill(
	kind: StatusKind,
	label: String,
	modifier: Modifier = Modifier,
	glyph: ImageVector = kind.glyph,
	labelVisible: Boolean = true,
	description: String = label,
	compact: Boolean = false
) {
	val ink = kind.ink()
	val soft = ink.soft()
	// With labels on, a glyph-only pill still says its word; with them off it is the glyph, named by a tooltip.
	val labelVisible = labelVisible || LocalShowLabels.current
	val pill: @Composable () -> Unit = {
		Row(
			modifier
				.heightIn(min = if (compact) 24.dp else Tokens.ChipHeight)
				.background(ink.copy(alpha = SOFT_TINT), Tokens.ChipShape)
				.padding(horizontal = if (labelVisible) Space.S3 else Space.S2, vertical = Space.S1)
				.semantics(mergeDescendants = true) {
					contentDescription = description
				},
			verticalAlignment = Alignment.CenterVertically
		) {
			Icon(glyph, contentDescription = null, Modifier.size(if (compact) 16.dp else 18.dp), tint = soft)
			if (labelVisible) {
				Text(
					label,
					Modifier.padding(start = Space.S1),
					style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
					color = soft,
					maxLines = 1
				)
			}
		}
	}
	if (labelVisible) pill() else LabelTip(description, content = pill)
}
