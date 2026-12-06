package net.nateshome.rootmanager.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import net.nateshome.rootmanager.app.home.HomeActions
import net.nateshome.rootmanager.app.home.HomeScreen
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.countAt
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class HomeStateTest {
	@get:Rule val compose = createComposeRule()

	@Test fun unreadablePolicyTableIsUnavailableNotEmpty() {
		compose.setContent {
			AppTheme(ThemeMode.LIGHT, dynamicColor = false) { HomeScreen(Loadable.Ready(Fixtures.home().copy(grantCounts = null))) }
		}
		compose.onNodeWithText("Unavailable: the list of apps could not be read").assertIsDisplayed()
	}

	@Test fun expiredAllowsAreNotCountedAsAllowed() {
		val now = 1_000L
		val counts = listOf(
			Grant(10001, policy = Policy.ALLOW),
			Grant(10002, policy = Policy.ALLOW, until = now - 1),
			Grant(10003, policy = Policy.DENY),
		).countAt(now)
		compose.setContent {
			AppTheme(ThemeMode.LIGHT, dynamicColor = false) { HomeScreen(Loadable.Ready(Fixtures.home().copy(grantCounts = counts))) }
		}
		compose.onNodeWithText("1 allowed").assertIsDisplayed()
	}

	@Test fun aModuleHookingTheManagerIsFlaggedWithOneTapRemove() {
		var removed: String? = null
		compose.setContent {
			AppTheme(ThemeMode.LIGHT, dynamicColor = false) {
				HomeScreen(
					Loadable.Ready(Fixtures.home().copy(managerHooks = listOf("com.example.hook"))),
					actions = HomeActions(onRemoveManagerHook = { removed = it }),
				)
			}
		}
		compose.onNodeWithText("com.example.hook can reach this app's root").assertIsDisplayed()
		compose.onNodeWithText("Remove").performClick()
		assertEquals("com.example.hook", removed)
	}
}
