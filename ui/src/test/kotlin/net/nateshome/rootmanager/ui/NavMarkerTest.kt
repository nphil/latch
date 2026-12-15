package net.nateshome.rootmanager.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import net.nateshome.rootmanager.ui.shell.AdaptiveShell
import net.nateshome.rootmanager.ui.shell.Destinations
import net.nateshome.rootmanager.ui.shell.NavMarkerAlpha
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** After a switch, the item you left must lose its marker within 300 ms, in the rail and in the bottom bar. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavMarkerTest {
	@get:Rule val compose = createComposeRule()

	private fun alpha(id: String) = compose.onNodeWithTag("nav-$id", useUnmergedTree = true).fetchSemanticsNode().config[NavMarkerAlpha]

	private fun switchAndCheck() {
		var selected by mutableStateOf(Destinations.HOME)
		compose.mainClock.autoAdvance = false
		compose.setContent {
			AppTheme(ThemeMode.LIGHT, dynamicColor = false) {
				AdaptiveShell(Destinations.all, selected, { selected = it }, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) }
			}
		}
		compose.mainClock.advanceTimeBy(300)
		assertEquals(1f, alpha(Destinations.HOME), 0.001f)
		assertEquals(0f, alpha(Destinations.ROOT), 0.001f)
		compose.runOnUiThread { selected = Destinations.ROOT; Snapshot.sendApplyNotifications() }
		compose.mainClock.advanceTimeBy(16) // the frame that starts the fade
		compose.mainClock.advanceTimeBy(60)
		// Mid-fade both items are partly marked, so the move reads as one hand-over.
		assert(alpha(Destinations.HOME) in 0.01f..0.99f) { "old marker should be fading" }
		compose.mainClock.advanceTimeBy(240)
		assertEquals(0f, alpha(Destinations.HOME), 0f)
		assertEquals(1f, alpha(Destinations.ROOT), 0.001f)
	}

	@Test @Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE) fun railOldItemLosesMarker() = switchAndCheck()

	@Test @Config(sdk = [35], qualifiers = Devices.PHONE) fun barOldItemLosesMarker() = switchAndCheck()
}
