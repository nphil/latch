package net.nateshome.rootmanager.ui

import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.screens.AskPhase
import net.nateshome.rootmanager.ui.screens.AskRequest
import net.nateshome.rootmanager.ui.screens.AskWindow
import net.nateshome.rootmanager.ui.screens.HomeScreen
import net.nateshome.rootmanager.ui.screens.ModulesScreen
import net.nateshome.rootmanager.ui.shell.Destinations
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val askRequest = AskRequest("Probe", "com.example.probe", 10357)

/**
 * The three hero screens on fake data: Home, Modules (list, then detail) and the Ask window,
 * light and dark, plus 200% font scale in light. One subclass per device.
 */
abstract class HeroScreens(device: String) : ScreenshotTest(device) {
	private fun home(dark: Boolean, scale: Float = 1f) = shoot("home", "home", dark, scale) {
		InShell(Destinations.HOME) { HomeScreen(Fixtures.homeReady(), Modifier) }
	}

	private fun modulesList(dark: Boolean, scale: Float = 1f) = shoot("modules", "list", dark, scale) {
		InShell(Destinations.MODULES) { ModulesScreen(Fixtures.modulesReady()) }
	}

	private fun modulesDetail(dark: Boolean, scale: Float = 1f) = shoot("modules", "detail", dark, scale) {
		InShell(Destinations.MODULES) { ModulesScreen(Fixtures.modulesReady(), initialSelectedId = "encore") }
	}

	private fun ask(dark: Boolean, scale: Float = 1f) = shoot("ask", "asking", dark, scale) {
		AskStage {
			AskWindow(askRequest, AskPhase.Asking(secondsLeft = 24), remember = false, onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {})
		}
	}

	@Test fun home_light() = home(false)
	@Test fun home_dark() = home(true)
	@Test fun home_light_200() = home(false, 2f)
	@Test fun modulesList_light() = modulesList(false)
	@Test fun modulesList_dark() = modulesList(true)
	@Test fun modulesList_light_200() = modulesList(false, 2f)
	@Test fun modulesDetail_light() = modulesDetail(false)
	@Test fun modulesDetail_dark() = modulesDetail(true)
	@Test fun modulesDetail_light_200() = modulesDetail(false, 2f)
	@Test fun ask_light() = ask(false)
	@Test fun ask_dark() = ask(true)
	@Test fun ask_light_200() = ask(false, 2f)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneHeroScreens : HeroScreens("phone") {
	/** Home at 200% scrolled to its end: the last card and the version line sit clear of the bar. */
	@Test fun home_light_200_end() = shoot("home", "home-end", false, 2f, before = {
		compose.onNodeWithText("Version", substring = true).performScrollTo()
	}) { InShell(Destinations.HOME) { HomeScreen(Fixtures.homeReady(), Modifier) } }

	/** Ask window variants that do not change with the device: remembered choice and after Allow. */
	@Test fun ask_remembered_dark() = shoot("ask", "remembered", true) {
		AskStage {
			AskWindow(askRequest, AskPhase.Asking(secondsLeft = 9), remember = true, onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {})
		}
	}

	@Test fun ask_allowed_light() = shoot("ask", "allowed", false) {
		AskStage {
			AskWindow(askRequest, AskPhase.Allowed(always = false, canReopen = true), remember = false, onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {})
		}
	}
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class TabletLandscapeHeroScreens : HeroScreens("tablet-landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_PORTRAIT)
class TabletPortraitHeroScreens : HeroScreens("tablet-portrait")
