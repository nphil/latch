package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.theme.LocalBackdropColors
import androidx.compose.material3.MaterialTheme

/** The theme's ambient wash behind a screen: one vertical gradient, one fill. */
@Composable
fun Backdrop(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
	val stops = LocalBackdropColors.current
	val bg = MaterialTheme.colorScheme.background
	Box(
		modifier
			.fillMaxSize()
			.background(if (stops.size >= 2) Brush.verticalGradient(stops) else Brush.verticalGradient(listOf(bg, bg)))
	) { content() }
}
