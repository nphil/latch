package net.nateshome.rootmanager.ui

import net.nateshome.rootmanager.ui.screens.AskPhase
import net.nateshome.rootmanager.ui.screens.AskRequest
import net.nateshome.rootmanager.ui.screens.AskWindow
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val askRequest = AskRequest("Probe", "com.example.probe", 10357)

/**
 * The Ask window hero screen on fake data,
 * light and dark, plus 200% font scale in light. One subclass per device.
 */
abstract class HeroScreens(device: String) : ScreenshotTest(device) {
	private fun ask(dark: Boolean, scale: Float = 1f) = shoot("ask", "asking", dark, scale) {
		AskStage {
			AskWindow(askRequest, AskPhase.Asking(secondsLeft = 24), remember = true, onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {})
		}
	}

	@Test fun ask_light() = ask(false)
	@Test fun ask_dark() = ask(true)
	@Test fun ask_light_200() = ask(false, 2f)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneHeroScreens : HeroScreens("phone") {
	/** Ask window variants that do not change with the device: remembered choice and after Allow. */
	@Test fun ask_this_time_dark() = shoot("ask", "this-time", true) {
		AskStage {
			AskWindow(askRequest, AskPhase.Asking(secondsLeft = 9), remember = false, onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {})
		}
	}

	@Test fun ask_sharedUid_light() = shoot("ask", "shared-uid", false, before = { compose.onNodeWithText("Details").performClick() }) {
		AskStage {
			AskWindow(
				AskRequest("Files", "com.example.files, com.example.files.sync, com.example.files.ui", 10412),
				AskPhase.Asking(secondsLeft = 24), remember = true, onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {}
			)
		}
	}

	@Test fun ask_allowed_dark() = shoot("ask", "allowed", true) {
		AskStage {
			AskWindow(askRequest, AskPhase.Allowed(always = true, canReopen = true), remember = true, onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {})
		}
	}

	@Test fun ask_sharedUid_dark() = shoot("ask", "shared-uid", true, before = { compose.onNodeWithText("Details").performClick(); compose.onNodeWithText("+2").performClick() }) {
		AskStage {
			AskWindow(
				AskRequest("Files", "com.example.files, com.example.files.sync, com.example.files.ui", 10412),
				AskPhase.Asking(secondsLeft = 24), remember = true, onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {}
			)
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
