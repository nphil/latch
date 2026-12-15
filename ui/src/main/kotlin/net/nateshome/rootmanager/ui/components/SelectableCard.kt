package net.nateshome.rootmanager.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import net.nateshome.rootmanager.ui.theme.AppMotion
import net.nateshome.rootmanager.ui.theme.tones

/**
 * The surface of a selectable list row: the one place that says what "selected" looks like. Selected is
 * raised by tone (the [net.nateshome.rootmanager.ui.theme.Tones.raised] step) with a soft lift; there is
 * no outline, underline or side bar. Unselected is the resting card tone.
 */
@Composable
fun selectableCardColor(selected: Boolean): Color {
	val tones = MaterialTheme.tones
	return if (selected) tones.raised else tones.card
}

/**
 * A surface that rises when [selected]: the colour moves from [idle] to the open-row tone and the whole
 * surface swells 1%, on one spring so nothing snaps. No shadow. [idle] is the resting colour; pass a
 * transparent copy of the raised tone for rows that rest on the canvas without a container.
 */
@Composable
internal fun LiftSurface(
	selected: Boolean,
	idle: Color,
	shape: Shape,
	modifier: Modifier = Modifier,
	content: @Composable () -> Unit
) {
	val tones = MaterialTheme.tones
	val color by animateColorAsState(if (selected) tones.selected else idle, AppMotion.effects(), label = "row colour")
	val swell by animateFloatAsState(if (selected) 1.01f else 1f, AppMotion.spatial(), label = "row swell")
	Surface(
		modifier.fillMaxWidth().graphicsLayer { scaleX = swell; scaleY = swell }.semantics { this.selected = selected },
		shape = shape,
		color = color,
		content = content
	)
}

/** A tappable card for list rows that can be the open one: raised by tone when [selected]. */
@Composable
fun SelectableCard(
	modifier: Modifier = Modifier,
	selected: Boolean = false,
	onClick: (() -> Unit)? = null,
	content: @Composable () -> Unit
) {
	LiftSurface(selected, MaterialTheme.tones.card, Tokens.CardShape, modifier) {
		Box(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier) { content() }
	}
}
