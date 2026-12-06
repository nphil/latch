package net.nateshome.rootmanager.feature.ask

import android.view.MotionEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchGuardTest {
	@Test fun aTouchTheWindowWasObscuredForIsDropped() {
		assertTrue(TouchGuard.isObscured(MotionEvent.FLAG_WINDOW_IS_OBSCURED))
		assertTrue(TouchGuard.isObscured(MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))
	}

	@Test fun aCleanTouchPasses() {
		assertFalse(TouchGuard.isObscured(0))
	}

	@Test fun coverElsewhereOnTheWindowDoesNotBlockATouchOnAButton() {
		assertFalse(TouchGuard.isObscured(MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))
	}
}
