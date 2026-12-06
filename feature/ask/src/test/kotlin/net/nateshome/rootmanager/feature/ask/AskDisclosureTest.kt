package net.nateshome.rootmanager.feature.ask

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AskDisclosureTest {
	@get:Rule val compose = createComposeRule()

	private fun show(remember: Boolean) {
		val app = AppIdentity.of(10357, FakeData.apps)!!
		compose.setContent {
			AppTheme(ThemeMode.LIGHT, dynamicColor = false) {
				AskScreen(
					ui = AskUi(app.toRequest(null), AskState(Stage.ASKING, secondsLeft = 20, remember = remember).phase(true)!!, remember),
					onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {},
				)
			}
		}
	}

	@Test fun allowThisTimeStatesItsDuration() {
		show(remember = false)
		compose.onNodeWithText("Allow this time").assertIsDisplayed()
		compose.onNodeWithText("Lasts 10 minutes").assertIsDisplayed()
	}

	@Test fun rememberedChoiceShowsNoDurationHint() {
		show(remember = true)
		compose.onNodeWithText("Lasts 10 minutes").assertDoesNotExist()
	}

	private fun auth(secure: Boolean): DeviceLockAuth {
		val context = ApplicationProvider.getApplicationContext<Context>()
		shadowOf(context.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(secure)
		return DeviceLockAuth(context, flowOf(AppSettings(requireAuthForGrants = true))).also { it.launch = { _: Intent -> } }
	}

	@Test fun noPromptCanBeShownOnALockedDeviceMeansNo() = runBlocking {
		// A locked device whose confirm screen cannot be built must not pass.
		val a = auth(secure = true)
		var shown = false
		a.launch = { _: Intent -> shown = true; a.onResult(true) }
		val passed = a.confirm("Confirm")
		// Passing is only allowed when the prompt was really shown and confirmed.
		assertEquals(shown, passed)
	}

	@Test fun noScreenLockMeansNothingToAsk() = runBlocking {
		assertTrue(auth(secure = false).confirm("Confirm"))
	}

	@Test fun withoutAnActivityToShowItTheAnswerIsNo() = runBlocking {
		val a = auth(secure = false)
		a.launch = null
		assertFalse(a.confirm("Confirm"))
	}
}
