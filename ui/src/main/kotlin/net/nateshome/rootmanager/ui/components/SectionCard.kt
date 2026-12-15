package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import net.nateshome.rootmanager.ui.theme.tones
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A group on the card tone, titled when [title] is given. Content never touches the edge ([Space.S5] inset).
 * No outline: the tone (plus a soft light-mode lift) is the only depth. [glyph] puts a small coloured glyph
 * before the title; [glyphTint] defaults to the accent.
 */
@Composable
fun SectionCard(
	title: String? = null,
	modifier: Modifier = Modifier,
	trailing: (@Composable () -> Unit)? = null,
	glyph: ImageVector? = null,
	glyphTint: Color = MaterialTheme.colorScheme.primary,
	content: @Composable () -> Unit
) {
	val tones = MaterialTheme.tones
	Surface(
		modifier.fillMaxWidth(),
		shape = Tokens.CardShape,
		color = tones.card,
		shadowElevation = tones.lift
	) {
		Column(Modifier.padding(Space.S5), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
			if (title != null || trailing != null) {
				Row(Modifier.fillMaxWidth().heightIn(min = Tokens.ChipHeight), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
					if (glyph != null) Icon(glyph, null, Modifier.size(20.dp), tint = glyphTint)
					Text(
						title.orEmpty(),
						Modifier.weight(1f).semantics { if (title != null) heading() },
						style = MaterialTheme.typography.titleMedium,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
					trailing?.invoke()
				}
			}
			content()
		}
	}
}
