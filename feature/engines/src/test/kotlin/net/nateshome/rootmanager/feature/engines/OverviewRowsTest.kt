package net.nateshome.rootmanager.feature.engines

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Settings and Logs rows on an engine card come only from the host's callbacks, and hand back that engine. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class OverviewRowsTest {
	@get:Rule val compose = createComposeRule()

	private fun show(actions: OverviewActions) = compose.setContent {
		AppTheme(ThemeMode.LIGHT, dynamicColor = false) {
			EnginesScreen(Loadable.Ready(listOf(card(magiskEntry, "31.1", "31.1"))), 0L, actions = actions)
		}
	}

	@Test fun withoutCallbacksNeitherRowShows() {
		show(OverviewActions())
		compose.onNodeWithText("Settings").assertDoesNotExist()
		compose.onNodeWithText("Logs").assertDoesNotExist()
	}

	@Test fun rowsOpenThePageOfTheirEngine() {
		val opened = mutableListOf<String>()
		show(OverviewActions(onOpenSettings = { opened += "settings:" + it.id }, onOpenLogs = { opened += "logs:" + it.id }))
		compose.onNodeWithText("Settings").assertIsDisplayed().performClick()
		compose.onNodeWithText("Logs").performClick()
		assertEquals(listOf("settings:" + magiskEntry.id, "logs:" + magiskEntry.id), opened)
	}
}
