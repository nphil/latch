package net.nateshome.rootmanager.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.AppMotion
import net.nateshome.rootmanager.ui.theme.status

/** The look of the danger button at a given hold [progress] (0..1). Public so galleries can show a held state. */
@Composable
fun HoldButtonFace(label: String, hint: String, progress: Float, modifier: Modifier = Modifier) {
	val status = MaterialTheme.status
	val shape = MaterialTheme.shapes.extraLarge
	Box(
		modifier
			.fillMaxWidth()
			.heightIn(min = 56.dp)
			.clip(shape)
			.border(1.dp, status.bad, shape)
			.background(MaterialTheme.colorScheme.surfaceContainerLow)
	) {
		Box(Modifier.matchParentSize()) {
			Box(
				Modifier
					.fillMaxHeight()
					.fillMaxWidth(progress.coerceIn(0f, 1f))
					.background(status.bad.copy(alpha = 0.28f))
			)
		}
		Row(
			Modifier.align(Alignment.Center).padding(horizontal = Space.Inset, vertical = Space.S3),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3)
		) {
			Icon(AppIcons.Trash, null, Modifier.size(20.dp), tint = status.bad)
			Column {
				Text(label, style = MaterialTheme.typography.labelLarge, color = status.bad)
				Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
			}
		}
	}
}

/**
 * Danger action that needs a deliberate hold ([holdMillis]) before it fires.
 * Releasing early cancels. Screen readers get a long-click action instead of the hold.
 */
@Composable
fun HoldToConfirmButton(
	label: String,
	onConfirmed: () -> Unit,
	modifier: Modifier = Modifier,
	hint: String = "Hold to confirm",
	holdMillis: Int = 1200
) {
	val progress = remember { Animatable(0f) }
	val scope = rememberCoroutineScope()
	val confirmed = rememberUpdatedState(onConfirmed)
	HoldButtonFace(
		label, hint, progress.value,
		modifier
			.semantics {
				role = Role.Button
				onLongClick(label = label) { confirmed.value(); true }
			}
			.pointerInput(holdMillis) {
				detectTapGestures(onPress = {
					val hold: Job = scope.launch {
						progress.animateTo(1f, tween(holdMillis, easing = LinearEasing))
						confirmed.value()
						progress.snapTo(0f)
					}
					tryAwaitRelease()
					if (hold.isActive) {
						hold.cancel()
						scope.launch { progress.animateTo(0f, AppMotion.spatial()) }
					}
				})
			}
	)
}
