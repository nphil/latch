package net.nateshome.rootmanager.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.time.ZoneOffset
import net.nateshome.rootmanager.app.home.RebootConfirmContent
import net.nateshome.rootmanager.app.home.RebootOptions
import net.nateshome.rootmanager.app.home.RebootSheetContent
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.app.audit.AuditScreen
import net.nateshome.rootmanager.app.home.HomeScreen
import net.nateshome.rootmanager.app.settings.SettingsInfo
import net.nateshome.rootmanager.app.settings.SettingsScreen
import net.nateshome.rootmanager.app.setup.SetupScreen
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.shell.Destinations
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val settingsInfo = SettingsInfo(
	appVersion = "0.1.0", askTimeoutSeconds = 30, notificationsGranted = false, dynamicColorSupported = true,
	languageSettingsAvailable = true
)

/** The screens this module owns on fake data, light and dark. One subclass per device. */
abstract class AppScreens(device: String) : ScreenshotTest(device) {
	private fun home(dark: Boolean, scale: Float = 1f) = shoot("home", "ready", dark, scale) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Ready(Fixtures.home())) }
	}

	@Test fun home_light() = home(false)
	@Test fun home_dark() = home(true)

	/** The very first run: the real layout, with placeholders where nothing has been read yet. */
	@Test fun homeFirstRun_light() = shoot("states", "home-first-run", false) {
		InShell(Destinations.HOME) {
			HomeScreen(
				Loadable.Ready(Fixtures.home().copy(attention = emptyList())),
				progress = net.nateshome.rootmanager.app.home.HomeProgress(refreshing = true, pending = net.nateshome.rootmanager.app.home.HomeSection.entries.toSet())
			)
		}
	}

	/** Saved values on screen while a fresh read runs: only the thin line under the header says so. */
	@Test fun homeRefreshing_dark() = shoot("states", "home-refreshing", true) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Ready(Fixtures.home(), staleAge = null), progress = net.nateshome.rootmanager.app.home.HomeProgress(refreshing = true)) }
	}

	@Test fun homeError_dark() = shoot("states", "home-error", true) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Error("Could not reach the root service.")) }
	}

	@Test fun homeStale_light() = shoot("states", "home-stale", false) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Ready(Fixtures.home(), staleAge = "14 min ago")) }
	}

	@Test fun homeAllGood_light() = shoot("home", "all-good", false) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Ready(Fixtures.home(withAttention = false))) }
	}

	/** Sheets and dialogs are separate windows the screenshot cannot see, so their content is drawn over Home by hand. */
	private fun rebootMenu(dark: Boolean) = shoot("reboot", "menu", dark) {
		InShell(Destinations.HOME) {
			Box(Modifier.fillMaxSize()) {
				HomeScreen(Loadable.Ready(Fixtures.home()))
				Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
				Surface(
					Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).fillMaxWidth(),
					shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)),
					color = MaterialTheme.colorScheme.surfaceContainerLow
				) {
					Column {
						Spacer(Modifier.height(Space.S5))
						RebootSheetContent(RebootOptions.forEngine(Fixtures.home().capabilities), onPick = {})
					}
				}
			}
		}
	}

	@Test fun rebootMenu_light() = rebootMenu(false)
	@Test fun rebootMenu_dark() = rebootMenu(true)

	@Test fun rebootConfirm_light() = shoot("reboot", "confirm", false) {
		InShell(Destinations.HOME) {
			Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
				HomeScreen(Loadable.Ready(Fixtures.home()))
				Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
				Surface(Modifier.widthIn(max = 360.dp).fillMaxWidth().padding(Space.S4), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
					RebootConfirmContent(RebootOptions.forEngine(Fixtures.home().capabilities).first { it.target == RebootTarget.RECOVERY }, onConfirm = {}, onCancel = {})
				}
			}
		}
	}

	private fun settings(dark: Boolean) = shoot("settings", "settings", dark) {
		InShell(Destinations.SETTINGS) { SettingsScreen(AppSettings(), settingsInfo) }
	}

	@Test fun settings_light() = settings(false)
	@Test fun settings_dark() = settings(true)

	private fun setup(dark: Boolean) = shoot("setup", "checks", dark) {
		InShell(Destinations.SETTINGS) { SetupScreen(Loadable.Ready(Fixtures.checks)) }
	}

	@Test fun setup_light() = setup(false)
	@Test fun setup_dark() = setup(true)

	private fun audit(dark: Boolean) = shoot("audit", "log", dark) {
		InShell(Destinations.SETTINGS) { AuditScreen(Fixtures.audit, filter = null, onFilter = {}, onBack = {}, zone = ZoneOffset.UTC) }
	}

	@Test fun audit_light() = audit(false)
	@Test fun audit_dark() = audit(true)

	@Test fun auditFiltered_light() = shoot("audit", "filtered", false) {
		InShell(Destinations.SETTINGS) { AuditScreen(Fixtures.audit, filter = "setup", onFilter = {}, onBack = {}, zone = ZoneOffset.UTC) }
	}
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneScreens : AppScreens("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class TabletLandscapeScreens : AppScreens("tablet-landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_PORTRAIT)
class TabletPortraitScreens : AppScreens("tablet-portrait")
