package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.soft
import net.nateshome.rootmanager.ui.theme.status
import net.nateshome.rootmanager.ui.theme.tones

/** How serious a banner is: plain news, something to watch, something that stops work. */
enum class BannerKind(val glyph: ImageVector) {
	Info(AppIcons.Info),
	Caution(AppIcons.Warning),
	Blocked(AppIcons.Close)
}

/**
 * The one notice strip. Info is the card tone with an info-blue glyph, Caution the warning family (amber, outside the Material scheme), Blocked errorContainer.
 * The optional action is a tonal button of at least 48 dp.
 */
@Composable
fun Banner(
	message: String,
	modifier: Modifier = Modifier,
	kind: BannerKind = BannerKind.Info,
	glyph: ImageVector = kind.glyph,
	actionLabel: String? = null,
	onAction: () -> Unit = {}
) {
	val colors = MaterialTheme.colorScheme
	val tones = MaterialTheme.tones
	val (container, content) = when (kind) {
		BannerKind.Info -> tones.card to colors.onSurface
		BannerKind.Caution -> MaterialTheme.status.warnContainer to MaterialTheme.status.onWarnContainer
		BannerKind.Blocked -> colors.errorContainer to colors.onErrorContainer
	}
	val tint = if (kind == BannerKind.Info) MaterialTheme.status.info.soft() else content
	Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = container, contentColor = content, shadowElevation = if (kind == BannerKind.Info) tones.lift else 0.dp) {
		Row(
			Modifier.padding(horizontal = Space.Inset, vertical = Space.S3),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3)
		) {
			Icon(glyph, null, Modifier.size(22.dp), tint = tint)
			Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
			if (actionLabel != null) {
				FilledTonalButton(
					onClick = onAction,
					modifier = Modifier.heightIn(min = Tokens.ButtonHeight),
					shape = Tokens.ButtonShape,
					colors = ButtonDefaults.filledTonalButtonColors(containerColor = content.copy(alpha = 0.14f), contentColor = content),
					contentPadding = ButtonDefaults.ButtonWithIconContentPadding
				) { Text(actionLabel) }
			}
		}
	}
}

/** Old data stays on screen with this above it. [ageText] is words ("14 min ago"). */
@Composable
fun StaleBanner(ageText: String, modifier: Modifier = Modifier, onRefresh: (() -> Unit)? = null) {
	Banner(ageText, modifier, BannerKind.Caution, glyph = AppIcons.Clock, actionLabel = if (onRefresh != null) "Refresh" else null, onAction = { onRefresh?.invoke() })
}
