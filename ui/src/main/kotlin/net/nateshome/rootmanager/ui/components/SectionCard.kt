package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** A group on a container surface, titled when [title] is given. Content never touches the edge ([Space.Inset]). */
@Composable
fun SectionCard(
	title: String? = null,
	modifier: Modifier = Modifier,
	trailing: (@Composable () -> Unit)? = null,
	content: @Composable () -> Unit
) {
	Surface(
		modifier.fillMaxWidth(),
		shape = MaterialTheme.shapes.large,
		color = MaterialTheme.colorScheme.surfaceContainer,
		border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
	) {
		Column(Modifier.padding(Space.S5), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
			if (title != null || trailing != null) {
				Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
					Text(
						title.orEmpty(),
						Modifier.weight(1f).semantics { if (title != null) heading() },
						style = MaterialTheme.typography.titleMedium,
						color = MaterialTheme.colorScheme.onSurface
					)
					trailing?.invoke()
				}
			}
			content()
		}
	}
}
