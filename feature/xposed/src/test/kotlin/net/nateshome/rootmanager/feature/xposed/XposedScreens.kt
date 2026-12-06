package net.nateshome.rootmanager.feature.xposed

import androidx.compose.runtime.Composable
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Xposed screens on fakes: scope picker (default, filtered, recommended), logs, settings. */
abstract class XposedScreens(device: String) : ScreenshotTest(device) {
	private val module = "com.example.app2"

	private fun frame(title: String?, reboot: Boolean = false, content: @Composable () -> Unit): @Composable () -> Unit = {
		InShell { XposedFrame(title, if (title != null) ({}) else null, reboot, if (reboot) ({}) else null, content = content) }
	}

	private fun scope(name: String, dark: Boolean, scale: Float = 1f, setup: ScopeViewModel.() -> Unit = {}) {
		val vm = ScopeViewModel(Fixtures.env(), module, Fixtures.inline())
		vm.setup()
		shoot("scope", name, dark, scale, frame(null) {
			ScopeContent(vm.state.value, ScopeActions())
		})
	}

	private fun filtered(vm: ScopeViewModel) {
		vm.setHideSystem(false)
		vm.setHideGames(false)
		vm.setQuery("com.")
		vm.setSort(ScopeSort.INSTALLED)
	}

	private fun logs(dark: Boolean) {
		val vm = XposedLogsViewModel(Fixtures.env(), Fixtures.inline())
		shoot("logs", "modules", dark, content = frame("Xposed logs") { XposedLogsContent(vm.state.value, XposedLogsActions()) })
	}

	private fun settings(dark: Boolean) {
		val vm = XposedSettingsViewModel(Fixtures.env(), Fixtures.inline())
		shoot("settings", "settings", dark, content = frame("Xposed settings") { XposedSettingsContent(vm.state.value, XposedSettingsActions()) })
	}

	@Test fun scopeDefault_light() = scope("default", false)
	@Test fun scopeDefault_dark() = scope("default", true)
	@Test fun scopeDefault_light_200() = scope("default", false, 2f)
	@Test fun scopeFiltered_light() = scope("filtered", false) { filtered(this) }
	@Test fun scopeFiltered_dark() = scope("filtered", true) { filtered(this) }
	@Test fun scopeRecommended_light() = scope("recommended", false) { setRecommendedOnly(true) }
	@Test fun scopeRecommended_dark() = scope("recommended", true) { setRecommendedOnly(true) }
	@Test fun scopeEdited_light() = scope("edited", false) { useRecommended() }

	@Test fun logs_light() = logs(false)
	@Test fun logs_dark() = logs(true)
	@Test fun settings_light() = settings(false)
	@Test fun settings_dark() = settings(true)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneXposedScreens : XposedScreens("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class TabletLandscapeXposedScreens : XposedScreens("tablet-landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_PORTRAIT)
class TabletPortraitXposedScreens : XposedScreens("tablet-portrait")
