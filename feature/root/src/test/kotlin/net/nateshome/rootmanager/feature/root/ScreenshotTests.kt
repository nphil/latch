package net.nateshome.rootmanager.feature.root

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.ui.shell.AdaptiveShell
import net.nateshome.rootmanager.ui.shell.Destinations
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

object Devices {
	const val PHONE = "w412dp-h915dp-xhdpi"
	const val TABLET_LANDSCAPE = "w1358dp-h906dp-xhdpi"
	const val TABLET_PORTRAIT = "w906dp-h1358dp-xhdpi"
}

/** Root screens on FakeEngine, light and dark, written to `src/test/snapshots/root/`. One subclass per device. */
abstract class RootScreenshots(private val device: String) {
	@get:Rule val compose = createComposeRule()
	@get:Rule val tmp = TemporaryFolder()

	init { TimeZone.setDefault(TimeZone.getTimeZone("UTC")) }

	private fun shoot(name: String, dark: Boolean, content: @Composable () -> Unit) {
		compose.setContent {
			val d = LocalDensity.current
			CompositionLocalProvider(LocalDensity provides Density(d.density, 1f)) {
				AppTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
					AdaptiveShell(Destinations.all, Destinations.ROOT, onSelect = {}, Modifier.fillMaxSize()) {
						Box(Modifier.fillMaxSize()) { content() }
					}
				}
			}
		}
		compose.onRoot().captureRoboImage("src/test/snapshots/root/$device-$name-${if (dark) "dark" else "light"}.png")
	}

	private fun rootVm(engine: FakeEngine = FakeEngine()) =
		RootViewModel(engine, newAudit(tmp.root), FakeApps, net.nateshome.rootmanager.core.apps.AppSigners { emptyList() }, { NOW_MILLIS }, { true }, Inline)

	private fun list(dark: Boolean) {
		val engine = FakeEngine()
		val vm = rootVm(engine)
		engine.emitRefused(10400)
		shoot("list", dark) { RootScreen(vm.state.value, actions = RootActions(onOpenHide = {}, onOpenBridge = {})) }
	}

	private fun detail(dark: Boolean) {
		val vm = rootVm()
		shoot("detail", dark) { RootScreen(vm.state.value, initialSelectedUid = 10324) }
	}

	private fun denyList(dark: Boolean) {
		val vm = DenyListViewModel(FakeEngine(), newAudit(tmp.root), FakeApps, { NOW_MILLIS }, Inline)
		shoot("denylist", dark) { DenyListScreen(vm.state.value, initialExpanded = setOf("com.example.bank")) }
	}

	private fun settings(dark: Boolean) {
		val engine = FakeEngine(status = zygiskPending, settings = FakeData.magiskSettings + (SettingKey.ZYGISK to 1))
		val vm = SettingsViewModel(engine, newAudit(tmp.root), { NOW_MILLIS }, Inline)
		shoot("settings", dark) { EngineSettingsScreen(vm.state.value) }
	}

	private fun logs(dark: Boolean) {
		val vm = LogsViewModel(FakeEngine(), newAudit(tmp.root), { NOW_MILLIS }, Inline)
		shoot("logs", dark) { LogsScreen(vm.state.value) }
	}

	@Test fun list_light() = list(false)
	@Test fun list_dark() = list(true)
	@Test fun detail_light() = detail(false)
	@Test fun detail_dark() = detail(true)
	@Test fun denylist_light() = denyList(false)
	@Test fun denylist_dark() = denyList(true)
	@Test fun settings_light() = settings(false)
	@Test fun settings_dark() = settings(true)
	@Test fun logs_light() = logs(false)
	@Test fun logs_dark() = logs(true)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneRootScreenshots : RootScreenshots("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class TabletLandscapeRootScreenshots : RootScreenshots("tablet-landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_PORTRAIT)
class TabletPortraitRootScreenshots : RootScreenshots("tablet-portrait")
