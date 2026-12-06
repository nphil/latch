package net.nateshome.rootmanager.feature.modules

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException

/**
 * Long press that wins over the row's own click: watched first, and the release is swallowed.
 * Only a finger held still for the whole timeout counts. A press that ends, moves out of the row
 * or turns into a scroll before then is not a long press, so flicking a list never selects rows.
 */
internal fun Modifier.longPress(onLong: () -> Unit): Modifier = composed {
	val timeout = LocalViewConfiguration.current.longPressTimeoutMillis
	val latest by rememberUpdatedState(onLong)
	pointerInput(timeout) {
		awaitEachGesture {
			awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
			// withTimeout throws only when the time runs out; an up or a cancel just returns.
			val held = try {
				withTimeout(timeout) { waitForUpOrCancellation(PointerEventPass.Initial) }
				false
			} catch (_: PointerEventTimeoutCancellationException) {
				true
			}
			if (held) {
				latest()
				waitForUpOrCancellation(PointerEventPass.Initial)?.consume()
			}
		}
	}
}
