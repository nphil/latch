package net.nateshome.rootmanager.feature.modules

import androidx.compose.runtime.Composable
import net.nateshome.rootmanager.ui.components.Loadable
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Modules on fakes: list per filter, detail (root, Xposed), console states and the install queue. */
abstract class ModulesScreens(device: String) : ScreenshotTest(device) {
	private fun screen(
		group: String, name: String, dark: Boolean,
		state: ModulesState = Fixtures.state(), console: ConsoleState = ConsoleState(),
		key: String? = null, scale: Float = 1f,
	) = shoot(group, name, dark, scale) {
		InShell { ModulesContent(Loadable.Ready(state), console, initialSelectedKey = key) }
	}

	private fun list(filter: ModuleFilter, dark: Boolean, scale: Float = 1f) =
		screen("list", filter.name.lowercase(), dark, Fixtures.state(filter), scale = scale)

	@Test fun list_all_light() = list(ModuleFilter.ALL, false)
	@Test fun list_all_dark() = list(ModuleFilter.ALL, true)
	@Test fun list_all_light_200() = list(ModuleFilter.ALL, false, 2f)
	@Test fun list_root_light() = list(ModuleFilter.ROOT, false)
	@Test fun list_root_dark() = list(ModuleFilter.ROOT, true)
	@Test fun list_xposed_light() = list(ModuleFilter.XPOSED, false)
	@Test fun list_xposed_dark() = list(ModuleFilter.XPOSED, true)
	@Test fun list_updates_light() = list(ModuleFilter.UPDATES, false)
	@Test fun list_updates_dark() = list(ModuleFilter.UPDATES, true)
	@Test fun list_disabled_light() = list(ModuleFilter.DISABLED, false)
	@Test fun list_disabled_dark() = list(ModuleFilter.DISABLED, true)
	@Test fun list_reboot_light() = screen("list", "reboot", false, Fixtures.state(rebootPending = true))
	@Test fun list_reboot_dark() = screen("list", "reboot", true, Fixtures.state(rebootPending = true))

	@Test fun list_selecting_light() = screen("list", "selecting", false, Fixtures.state().copy(selection = setOf("root:encore", "xposed:com.example.app2")))
	@Test fun list_selecting_dark() = screen("list", "selecting", true, Fixtures.state().copy(selection = setOf("root:encore", "xposed:com.example.app2")))
	@Test fun list_sorted_light() = screen("list", "sorted", false, Fixtures.state().copy(sort = ModuleSort.NAME, reverse = true, pinUpdates = true))

	@Test fun detailRoot_light() = screen("detail", "root", false, key = "root:stevenblock")
	@Test fun detailRoot_dark() = screen("detail", "root", true, key = "root:stevenblock")
	@Test fun detailRoot_light_200() = screen("detail", "root", false, key = "root:stevenblock", scale = 2f)
	@Test fun detailXposed_light() = screen("detail", "xposed", false, key = "xposed:com.example.app2")
	@Test fun detailXposed_dark() = screen("detail", "xposed", true, key = "xposed:com.example.app2")

	@Test fun consoleRunning_light() = screen("console", "running", false, console = Fixtures.running)
	@Test fun consoleRunning_dark() = screen("console", "running", true, console = Fixtures.running)
	@Test fun consoleDone_light() = screen("console", "done", false, Fixtures.state(rebootPending = true), Fixtures.done)
	@Test fun consoleDone_dark() = screen("console", "done", true, Fixtures.state(rebootPending = true), Fixtures.done)
	@Test fun consoleFailed_light() = screen("console", "failed", false, console = Fixtures.failed)
	@Test fun consoleFailed_dark() = screen("console", "failed", true, console = Fixtures.failed)
	@Test fun consoleFailed_light_200() = screen("console", "failed", false, console = Fixtures.failed, scale = 2f)
	@Test fun queue_light() = screen("console", "queue", false, console = Fixtures.queue)
	@Test fun queue_dark() = screen("console", "queue", true, console = Fixtures.queue)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneModulesScreens : ModulesScreens("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class TabletLandscapeModulesScreens : ModulesScreens("tablet-landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_PORTRAIT)
class TabletPortraitModulesScreens : ModulesScreens("tablet-portrait")
