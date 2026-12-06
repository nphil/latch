package net.nateshome.rootmanager.feature.xposed

import androidx.compose.runtime.Composable
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Xposed screens on fakes: modules, scope picker (default, filtered, recommended), logs, settings. */
abstract class XposedScreens(device: String) : ScreenshotTest(device) {
	private val module = "com.example.app2"

	private fun frame(tab: XposedTab, reboot: Boolean = false, hideTabs: Boolean = false, content: @Composable () -> Unit): @Composable () -> Unit = {
		InShell { XposedFrame(tab, {}, reboot, if (reboot) ({}) else null, hideTabs = hideTabs, content = content) }
	}

	private fun modules(dark: Boolean, reboot: Boolean = false) {
		val vm = XposedModulesViewModel(Fixtures.env(), Fixtures.inline())
		shoot("modules", if (reboot) "reboot" else "list", dark, content = frame(XposedTab.MODULES, reboot) {
			XposedModulesContent(vm.state.value, XposedModulesActions())
		})
	}

	private fun scope(name: String, dark: Boolean, scale: Float = 1f, setup: ScopeViewModel.() -> Unit = {}) {
		val vm = ScopeViewModel(Fixtures.env(), module, Fixtures.inline())
		vm.setup()
		shoot("scope", name, dark, scale, frame(XposedTab.MODULES, hideTabs = true) {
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
		shoot("logs", "modules", dark, content = frame(XposedTab.LOGS) { XposedLogsContent(vm.state.value, XposedLogsActions()) })
	}

	private fun settings(dark: Boolean) {
		val vm = XposedSettingsViewModel(Fixtures.env(), Fixtures.inline())
		shoot("settings", "settings", dark, content = frame(XposedTab.SETTINGS) { XposedSettingsContent(vm.state.value, XposedSettingsActions()) })
	}

	@Test fun modules_light() = modules(false)
	@Test fun modules_dark() = modules(true)
	@Test fun modules_light_200() = shoot("modules", "list", false, 2f, frame(XposedTab.MODULES) {
		XposedModulesContent(XposedModulesViewModel(Fixtures.env(), Fixtures.inline()).state.value, XposedModulesActions())
	})
	@Test fun modulesReboot_light() = modules(false, reboot = true)
	@Test fun modulesReboot_dark() = modules(true, reboot = true)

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
