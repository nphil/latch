package net.nateshome.rootmanager.feature.ask

import android.view.MotionEvent

/**
 * Tapjacking guard for the Ask window, as in Magisk's request screen: a touch that another app's
 * window covered is dropped. Whoever drew over the buttons never gets a tap through.
 */
internal object TouchGuard {
	fun isObscured(motionEventFlags: Int): Boolean = motionEventFlags and MotionEvent.FLAG_WINDOW_IS_OBSCURED != 0
}
