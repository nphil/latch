package net.nateshome.rootmanager.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.LocalPaneSizeStore
import net.nateshome.rootmanager.ui.components.LocalShowLabels
import net.nateshome.rootmanager.ui.components.MemoryPaneSizeStore
import net.nateshome.rootmanager.ui.components.ModuleRow
import net.nateshome.rootmanager.ui.components.PaneHandleBar
import net.nateshome.rootmanager.ui.components.PaneSplit
import net.nateshome.rootmanager.ui.components.ResizableListDetailScaffold
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.shell.Destinations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Labels on and off: rail, header with actions, and a list row with glyph-only pills; tablet landscape, light and dark. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class LabelsGallery : ScreenshotTest(Devices.TABLET_LANDSCAPE) {
	@Composable
	private fun Stage(labels: Boolean) {
		CompositionLocalProvider(LocalShowLabels provides labels) {
			InShell(Destinations.MODULES) {
				Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
					ScreenHeader("Modules", subtitle = "12 installed", actions = {
						HeaderAction(AppIcons.Plus, "Install from file") {}
						HeaderAction(AppIcons.Refresh, "Refresh") {}
						HeaderAction(AppIcons.Settings, "Module settings") {}
					})
					ModuleRow(
						"Encore Tweaks", "5.2.2", "Special performance module for your device.",
						enabled = true, onEnabledChange = {},
						badges = listOf(
							RowBadge(StatusKind.Info, "Xposed", AppIcons.Xposed, glyphOnly = true),
							RowBadge(StatusKind.Warn, "Reboot to apply", AppIcons.Power, glyphOnly = true)
						)
					)
					ModuleRow("QS Icon Fix", "1.0", "Fixes the quick settings icons.", enabled = false, onEnabledChange = {}, selected = true)
				}
			}
		}
	}

	@Test fun labelsOnLight() = shoot("labels", "on", dark = false) { Stage(true) }
	@Test fun labelsOnDark() = shoot("labels", "on", dark = true) { Stage(true) }
	@Test fun labelsOffLight() = shoot("labels", "off", dark = false) { Stage(false) }
	@Test fun labelsOffDark() = shoot("labels", "off", dark = true) { Stage(false) }
}

/** On a phone the header folds labelled actions into one labelled More menu, and the bar names each place. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class LabelsPhone : ScreenshotTest(Devices.PHONE) {
	@Test fun headerFoldsIntoMore() = shoot("labels", "more", dark = false) {
		InShell(Destinations.ROOT) {
			Column(Modifier.fillMaxSize().padding(16.dp)) {
				ScreenHeader("Root", actions = {
					HeaderAction(AppIcons.Plus, "Add an app") {}
					HeaderAction(AppIcons.Refresh, "Refresh") {}
					HeaderAction(AppIcons.Settings, "Engine settings") {}
				})
			}
		}
	}
}

/** The divider alone: at rest, hovered, pressed. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class PaneHandleLook : ScreenshotTest(Devices.TABLET_LANDSCAPE) {
	@Composable
	private fun Strip() {
		Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
			Row(Modifier.padding(48.dp), horizontalArrangement = Arrangement.spacedBy(64.dp), verticalAlignment = Alignment.CenterVertically) {
				listOf("Rest" to (false to false), "Hover" to (false to true), "Pressed" to (true to false)).forEach { (name, state) ->
					Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
						Box(Modifier.width(24.dp).size(24.dp, 120.dp)) { PaneHandleBar(pressed = state.first, hovered = state.second, Modifier.fillMaxSize()) }
						Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
					}
				}
			}
		}
	}

	@Test fun light() = shoot("handle", "states", dark = false) { Strip() }
	@Test fun dark() = shoot("handle", "states", dark = true) { Strip() }
}

/** The real frame: the list follows the drag, stays inside 320 dp..60%, saves what you chose, and double-tap resets. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class ResizableListDetailTest {
	@get:Rule val compose = createComposeRule()
	private val store = MemoryPaneSizeStore()
	private val wide = 1358f - 0f

	private fun setUp(dark: Boolean = false) {
		compose.setContent {
			net.nateshome.rootmanager.ui.theme.AppTheme(if (dark) net.nateshome.rootmanager.ui.theme.ThemeMode.DARK else net.nateshome.rootmanager.ui.theme.ThemeMode.LIGHT, dynamicColor = false) {
				CompositionLocalProvider(LocalPaneSizeStore provides store) {
					val nav = rememberListDetailPaneScaffoldNavigator<String>()
					Surface(Modifier.fillMaxSize()) {
						ResizableListDetailScaffold(
							nav,
							listPane = { AnimatedPane { Box(Modifier.fillMaxSize().padding(16.dp)) { Text("List pane", style = MaterialTheme.typography.titleLarge) } } },
							detailPane = { AnimatedPane { Box(Modifier.fillMaxSize().padding(16.dp)) { Text("Detail pane", style = MaterialTheme.typography.titleLarge) } } }
						)
					}
				}
			}
		}
		compose.waitForIdle()
	}

	private fun saved(): Float? = runBlocking { store.fraction.value }

	private val handle get() = compose.onNodeWithContentDescription("Resize list")

	private fun shown(): Float = handle.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

	@Test fun startsAtTheWideDefault() {
		setUp()
		// 40% of 1358 dp is 543 dp, above the 420 dp floor.
		assertEquals(PaneSplit.default(wide), shown(), 0.01f)
		assertNull(saved())
		compose.onRoot().captureRoboImage("src/test/snapshots/handle/scaffold-default-light.png")
	}

	@Test fun dragMovesTheListAndIsSaved() {
		setUp()
		val before = shown()
		handle.performTouchInput { swipeRight(startX = centerX, endX = centerX + 120f) }
		compose.waitForIdle()
		assertTrue("list should grow", shown() > before)
		assertEquals(shown(), saved()!!, 0.001f)
	}

	@Test fun dragStopsAtTheBounds() {
		setUp()
		handle.performTouchInput { swipeRight(startX = centerX, endX = centerX + 3000f) }
		compose.waitForIdle()
		assertEquals(PaneSplit.MaxFraction, shown(), 0.001f)
		// Walk back in pieces: a single swipe is clipped by the window edge.
		repeat(8) { handle.performTouchInput { swipeLeft(startX = centerX, endX = centerX - 600f) }; compose.waitForIdle() }
		assertEquals(PaneSplit.min(wide), shown(), 0.001f)
	}

	@Test fun doubleTapGoesBackToTheDefault() {
		setUp()
		handle.performSemanticsAction(SemanticsActions.SetProgress) { it(0.55f) }
		compose.waitForIdle()
		assertEquals(0.55f, saved()!!, 0.001f)
		handle.performTouchInput { doubleClick() }
		compose.waitForIdle()
		assertNull(saved())
		assertEquals(PaneSplit.default(wide), shown(), 0.01f)
	}

	@Test fun screenReaderCanAdjustIt() {
		setUp()
		assertNotNull(handle.fetchSemanticsNode().config.getOrNull(SemanticsActions.SetProgress))
		handle.performSemanticsAction(SemanticsActions.SetProgress) { it(0.2f) }
		compose.waitForIdle()
		assertEquals(PaneSplit.min(wide), shown(), 0.001f) // below 320 dp is refused
	}

	@Test fun boundsAndDefaultMath() {
		assertEquals(0.6f, PaneSplit.clamp(0.9f, 1000f), 0f)
		assertEquals(0.32f, PaneSplit.clamp(0.1f, 1000f), 1e-6f)
		assertEquals(0.42f, PaneSplit.default(1000f), 1e-6f)   // 420 dp floor beats 40%
		assertEquals(0.4f, PaneSplit.default(1200f), 1e-6f)    // 40% beats the floor
		assertEquals(0.6f, PaneSplit.default(600f), 0f)        // never past 60%
	}
}
