package net.nateshome.rootmanager.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.AppMotion
import net.nateshome.rootmanager.ui.theme.SOFT_TINT
import net.nateshome.rootmanager.ui.theme.soft
import net.nateshome.rootmanager.ui.theme.status

/** "Remove module" -> "Hold to remove module"; a label that already starts with "Hold" is kept. */
internal fun holdText(label: String): String =
	if (label.startsWith("Hold", ignoreCase = true)) label else "Hold to " + label.replaceFirstChar { it.lowercase() }

/**
 * The look of the danger button at a given hold [progress] (0..1): the same error-container
 * style as every danger button, 56 dp, one line "Hold to <verb>". The container is clipped to
 * the shape and the progress fill is a faint wash inside it, drawn behind the label; the label
 * keeps one colour that stays above 4.5:1 over both the filled and the unfilled part.
 * Public so galleries can show a held state.
 */
@Composable
fun HoldButtonFace(label: String, progress: Float, modifier: Modifier = Modifier) {
	val colors = MaterialTheme.colorScheme
	val shape = Tokens.ButtonShape
	val ink = colors.error.soft()
	Box(
		modifier
			.fillMaxWidth()
			.heightIn(min = Tokens.PrimaryButtonHeight)
			.clip(shape)
			.background(colors.error.copy(alpha = SOFT_TINT))
			.drawBehind {
				val p = progress.coerceIn(0f, 1f)
				if (p > 0f) drawRect(colors.error.copy(alpha = 0.12f), size = Size(size.width * p, size.height))
			},
		contentAlignment = Alignment.Center
	) {
		Row(
			Modifier.padding(horizontal = Space.S6, vertical = Space.S2),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3)
		) {
			Icon(AppIcons.Trash, null, Modifier.size(20.dp), tint = ink)
			Text(holdText(label), style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

/**
 * Decides when a hold is long enough. It counts the time of one uninterrupted press on [now], a
 * monotonic clock, and nothing else: how a progress bar is drawn, or whether animations are switched
 * off, cannot make a tap count as a hold.
 */
class HoldGate(private val holdMillis: Long, private val now: () -> Long) {
	private var pressedAt = NOT_PRESSED

	fun press() { pressedAt = now() }

	/** The finger lifted, or the press was spent (see [complete]). */
	fun release() { pressedAt = NOT_PRESSED }

	/** How far the hold has got, 0..1; 0 when nothing is pressed. */
	fun fraction(): Float =
		if (pressedAt == NOT_PRESSED) 0f else ((now() - pressedAt).toFloat() / holdMillis).coerceIn(0f, 1f)

	/** True once, when a press has been held for the whole time; the press is spent after that. */
	fun complete(): Boolean {
		if (pressedAt == NOT_PRESSED || now() - pressedAt < holdMillis) return false
		pressedAt = NOT_PRESSED
		return true
	}

	private companion object { const val NOT_PRESSED = Long.MIN_VALUE }
}

/**
 * Danger action that needs a deliberate hold ([holdMillis]) before it fires.
 * Releasing early cancels. Screen readers get a long-click action instead of the hold.
 * [hint] is only spoken (screen readers); the button itself shows "Hold to <label>". The hold is timed on [uptimeMillis] (see [HoldGate]); the bar only shows it.
 */
@Composable
fun HoldToConfirmButton(
	label: String,
	onConfirmed: () -> Unit,
	modifier: Modifier = Modifier,
	hint: String = "Hold to confirm",
	holdMillis: Int = 1200,
	uptimeMillis: () -> Long = SystemClock::uptimeMillis
) {
	val progress = remember { Animatable(0f) }
	val scope = rememberCoroutineScope()
	val confirmed = rememberUpdatedState(onConfirmed)
	val clock = rememberUpdatedState(uptimeMillis)
	HoldButtonFace(
		label, progress.value,
		modifier
			.semantics(mergeDescendants = true) {
				role = Role.Button
				stateDescription = hint
				onLongClick(label = label) { confirmed.value(); true }
			}
			.pointerInput(holdMillis) {
				val gate = HoldGate(holdMillis.toLong()) { clock.value() }
				detectTapGestures(onPress = {
					gate.press()
					val hold: Job = scope.launch {
						while (true) {
							withFrameNanos { }
							progress.snapTo(gate.fraction())
							if (gate.complete()) {
								confirmed.value()
								progress.snapTo(0f)
								break
							}
						}
					}
					tryAwaitRelease()
					gate.release()
					if (hold.isActive) {
						hold.cancel()
						scope.launch { progress.animateTo(0f, AppMotion.spatial()) }
					}
				})
			}
	)
}
