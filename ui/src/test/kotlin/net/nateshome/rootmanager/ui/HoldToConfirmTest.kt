package net.nateshome.rootmanager.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.down
import androidx.compose.ui.test.up
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import net.nateshome.rootmanager.ui.components.HoldGate
import net.nateshome.rootmanager.ui.components.HoldToConfirmButton
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HoldToConfirmTest {
	@get:Rule val compose = createComposeRule()

	// ---- the rule itself: only press time on the clock counts ----

	@Test fun `a hold completes once, after the whole time`() {
		var t = 1_000L
		val gate = HoldGate(1200) { t }
		gate.press()
		t += 1199
		assertFalse(gate.complete())
		t += 1
		assertTrue(gate.complete())
		assertFalse("a spent press does not fire again", gate.complete())
	}

	@Test fun `letting go starts the count again`() {
		var t = 0L
		val gate = HoldGate(1200) { t }
		gate.press(); t += 1000; gate.release(); t += 5000
		assertFalse(gate.complete())
		gate.press(); t += 1000
		assertFalse(gate.complete())
		assertEquals(1000f / 1200f, gate.fraction(), 0.001f)
	}

	// ---- on screen: frames and animations do not decide ----

	private var fired = 0
	private var clock = 10_000L

	private fun show() {
		fired = 0
		clock = 10_000L
		compose.mainClock.autoAdvance = false
		compose.setContent {
			AppTheme(ThemeMode.LIGHT, dynamicColor = false) {
				HoldToConfirmButton("Hold to write boot", { fired++ }, holdMillis = 1200, uptimeMillis = { clock })
			}
		}
		compose.mainClock.advanceTimeByFrame()
	}

	/** Moves the device clock and the frame clock together by [ms]. */
	private fun elapse(ms: Long) {
		clock += ms
		compose.mainClock.advanceTimeBy(ms)
	}

	@Test fun `a tap never confirms, however fast the frames run`() {
		show()
		compose.onNodeWithText("Hold to write boot").performTouchInput { down(center) }
		// Plenty of frames, but the press has only lasted 50 ms on the clock.
		compose.mainClock.advanceTimeBy(5_000)
		clock += 50
		compose.mainClock.advanceTimeByFrame()
		compose.onNodeWithText("Hold to write boot").performTouchInput { up() }
		compose.mainClock.advanceTimeBy(2_000)
		assertEquals(0, fired)
	}

	@Test fun `holding for the full time confirms exactly once`() {
		show()
		compose.onNodeWithText("Hold to write boot").performTouchInput { down(center) }
		elapse(600)
		assertEquals(0, fired)
		elapse(700)
		assertEquals(1, fired)
		elapse(3_000)
		compose.onNodeWithText("Hold to write boot").performTouchInput { up() }
		compose.mainClock.advanceTimeBy(500)
		assertEquals(1, fired)
	}

	@Test fun `letting go early confirms nothing`() {
		show()
		compose.onNodeWithText("Hold to write boot").performTouchInput { down(center) }
		elapse(1_000)
		compose.onNodeWithText("Hold to write boot").performTouchInput { up() }
		elapse(3_000)
		assertEquals(0, fired)
	}

	@Test fun `the screen reader long click is its own deliberate action`() {
		show()
		compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)).performSemanticsAction(SemanticsActions.OnLongClick)
		assertEquals(1, fired)
	}
}
