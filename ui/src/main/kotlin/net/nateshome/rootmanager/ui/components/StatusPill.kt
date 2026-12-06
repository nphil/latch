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
import net.nateshome.rootmanager.ui.theme.StatusColors
import net.nateshome.rootmanager.ui.theme.status

/** What a pill reports. Each kind has its own glyph, so colour is never the only signal. */
enum class StatusKind(val glyph: ImageVector) {
	Ok(AppIcons.Check),
	Bad(AppIcons.Close),
	Warn(AppIcons.Warning),
	Info(AppIcons.Info),
	Off(AppIcons.Dash)
}

private fun StatusColors.container(kind: StatusKind): Color = when (kind) {
	StatusKind.Ok -> ok
	StatusKind.Bad -> bad
	StatusKind.Warn -> warn
	StatusKind.Info -> info
	StatusKind.Off -> off
}

private fun StatusColors.onContainer(kind: StatusKind): Color = when (kind) {
	StatusKind.Ok -> onOk
	StatusKind.Bad -> onBad
	StatusKind.Warn -> onWarn
	StatusKind.Info -> onInfo
	StatusKind.Off -> onOff
}

/**
 * Glyph, then a short word. Grows with its text (never a fixed height). Pass [glyph] for a
 * more specific symbol, [labelVisible] = false for a glyph-only pill; [description] is what a
 * screen reader says (defaults to the label).
 */
@Composable
fun StatusPill(
	kind: StatusKind,
	label: String,
	modifier: Modifier = Modifier,
	glyph: ImageVector = kind.glyph,
	labelVisible: Boolean = true,
	description: String = label
) {
	val colors = MaterialTheme.status
	Row(
		modifier
			.heightIn(min = Tokens.ChipHeight)
			.background(colors.container(kind), Tokens.ChipShape)
			.padding(horizontal = if (labelVisible) Space.S3 else Space.S2, vertical = Space.S1)
			.semantics(mergeDescendants = true) {
				contentDescription = description
			},
		verticalAlignment = Alignment.CenterVertically
	) {
		Icon(glyph, contentDescription = null, Modifier.size(18.dp), tint = colors.onContainer(kind))
		if (labelVisible) {
			Text(
				label,
				Modifier.padding(start = Space.S1),
				style = MaterialTheme.typography.labelLarge,
				color = colors.onContainer(kind),
				maxLines = 1
			)
		}
	}
}
