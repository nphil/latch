package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The surface of a selectable list row: the one place that says what "selected" looks like. Selected is the
 * primary container blended 60% over the row colour, so it is clearly stronger than a plain row while the
 * row's normal text colours stay readable on it.
 */
@Composable
fun selectableCardColor(selected: Boolean): Color {
	val colors = MaterialTheme.colorScheme
	return if (selected) lerp(colors.surfaceContainer, colors.primaryContainer, 0.6f) else colors.surfaceContainer
}

/** Selected: a 2 dp primary border. Otherwise the quiet 1 dp outline. */
@Composable
fun selectableCardBorder(selected: Boolean) =
	if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
	else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

/** A tappable card for list rows that can be the open one: primary container tone plus a 2 dp primary border when [selected]. */
@Composable
fun SelectableCard(
	modifier: Modifier = Modifier,
	selected: Boolean = false,
	onClick: (() -> Unit)? = null,
	content: @Composable () -> Unit
) {
	Surface(
		modifier.fillMaxWidth().semantics { this.selected = selected },
		shape = MaterialTheme.shapes.large,
		color = selectableCardColor(selected),
		border = selectableCardBorder(selected)
	) {
		Box(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier) { content() }
	}
}
