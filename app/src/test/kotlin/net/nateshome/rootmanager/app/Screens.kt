package net.nateshome.rootmanager.app

import java.time.ZoneOffset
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
	languageSettingsAvailable = true, downloadDirDefault = "/storage/emulated/0/Download"
)

/** The screens this module owns on fake data, light and dark; Home also at 200% font. One subclass per device. */
abstract class AppScreens(device: String) : ScreenshotTest(device) {
	private fun home(dark: Boolean, scale: Float = 1f) = shoot("home", "ready", dark, scale) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Ready(Fixtures.home())) }
	}

	@Test fun home_light() = home(false)
	@Test fun home_dark() = home(true)
	@Test fun home_light_200() = home(false, 2f)

	@Test fun homeError_dark() = shoot("states", "home-error", true) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Error("Could not reach the root service.")) }
	}

	@Test fun homeStale_light() = shoot("states", "home-stale", false) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Ready(Fixtures.home(), staleAge = "14 min ago")) }
	}

	@Test fun homeAllGood_light() = shoot("home", "all-good", false) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Ready(Fixtures.home(withAttention = false))) }
	}

	private fun rebootMenu(dark: Boolean) = shoot("reboot", "menu", dark) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Ready(Fixtures.home()), initialRebootOpen = true) }
	}

	@Test fun rebootMenu_light() = rebootMenu(false)
	@Test fun rebootMenu_dark() = rebootMenu(true)

	@Test fun rebootConfirm_light() = shoot("reboot", "confirm", false) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Ready(Fixtures.home()), initialRebootTarget = RebootTarget.RECOVERY) }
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
