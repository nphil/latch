package net.nateshome.rootmanager.feature.bridge

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.shell.AdaptiveShell
import net.nateshome.rootmanager.ui.shell.Destinations
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

object Devices {
	const val PHONE = "w412dp-h915dp-xhdpi"
	const val TABLET_LANDSCAPE = "w1358dp-h906dp-xhdpi"
	const val TABLET_PORTRAIT = "w906dp-h1358dp-xhdpi"
}

private const val NOW = 1_700_000_300L

private fun recent(vid: Int, pid: Int, name: String, kind: String?, ago: Long, attached: Boolean, did: List<String>, left: Boolean = false, custom: Boolean = false) =
	RecentDevice(UsbId(vid, pid), name, kind, NOW - ago, attached, did, left, custom)

private val mediatek = recent(
	0x0e8d, 0x2000, "MT65xx Preloader", "MediaTek", 40, true,
	listOf("Freed from cdc_acm", "Autosuspend off", "Serial number added", "Chrome allowed", "Open-with skipped", "Chrome and screen kept awake")
)
private val serialAdapter = recent(0x1a86, 0x7523, "USB Serial", "Serial adapters", 9 * 60, false, listOf("Freed from ch341", "Autosuspend off", "Chrome allowed"))
private val unknown = recent(0x2e8a, 0x0003, "RP2 Boot", null, 2 * 3600, false, emptyList())
private val keyboard = recent(0x046d, 0xc31c, "USB Keyboard", null, 26 * 3600, false, emptyList(), left = true)

private fun data(
	helper: HelperCheck = HelperCheck.READY, hook: HookCheck = HookCheck.ACTIVE, recent: List<RecentDevice> = listOf(mediatek, serialAdapter, unknown, keyboard),
	settings: BridgeSettings = BridgeSettings(), attached: Int = 1, browsers: List<Browser> = listOf(Browser("com.android.chrome", "Chrome")),
	hooks: List<HookStatus> = emptyList()
) = BridgeData(
	settings,
	browsers,
	helper, hook, hooks, recent, attached, NOW
)

/** Hardware bridge screens in light and dark, written to `src/test/snapshots/bridge/`. */
abstract class BridgeScreenshots(private val device: String) {
	@get:Rule val compose = createComposeRule()

	private fun shoot(name: String, dark: Boolean, state: BridgeState) {
		compose.setContent {
			val d = LocalDensity.current
			CompositionLocalProvider(LocalDensity provides Density(d.density, 1f)) {
				AppTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
					AdaptiveShell(Destinations.all, Destinations.ROOT, onSelect = {}, Modifier.fillMaxSize()) {
						Box(Modifier.fillMaxSize()) { BridgeScreen(state, BridgeActions(), Modifier) }
					}
				}
			}
		}
		compose.onRoot().captureRoboImage("src/test/snapshots/bridge/$device-$name-${if (dark) "dark" else "light"}.png")
	}

	private val ready = BridgeState(Loadable.Ready(data()))
	private val needsSetup = BridgeState(Loadable.Ready(data(helper = HelperCheck.OUTDATED, hook = HookCheck.OFF, recent = emptyList(), attached = 0)))
	private val restart = BridgeState(Loadable.Ready(data(hook = HookCheck.RESTART, recent = emptyList(), attached = 0)))
	private val hooksProblem = BridgeState(
		Loadable.Ready(
			data(
				hooks = listOf(
					HookStatus(HookIds.PERMISSION, HookState.ON, 2), HookStatus(HookIds.SERIAL, HookState.MISSING, 0, "class UsbSerialReader"),
					HookStatus(HookIds.GREEZE, HookState.FAILING, 3, "IllegalStateException: x")
				),
				recent = emptyList(), attached = 0
			)
		)
	)
	private val empty = BridgeState(Loadable.Ready(data(recent = emptyList(), attached = 0)))
	private val partial = BridgeState(
		Loadable.Ready(
			data(
				settings = BridgeSettings(types = setOf(DeviceKind.MEDIATEK, DeviceKind.EDL), custom = listOf(CustomDevice(UsbId(0x2e8a, 0x0003), "RP2 Boot")), browsers = setOf("com.android.chrome", "com.chrome.beta")),
				browsers = listOf(Browser("com.android.chrome", "Chrome"), Browser("com.chrome.beta", "Chrome Beta")),
				recent = listOf(mediatek, recent(0x2e8a, 0x0003, "RP2 Boot", "Added by you", 3600, false, listOf("Chrome allowed"), custom = true), keyboard)
			),
			staleAge = "4 min ago"
		)
	)

	@Test fun ready_light() = shoot("ready", false, ready)
	@Test fun ready_dark() = shoot("ready", true, ready)
	@Test fun needsSetup_light() = shoot("needs-setup", false, needsSetup)
	@Test fun needsSetup_dark() = shoot("needs-setup", true, needsSetup)
	@Test fun restart_light() = shoot("restart", false, restart)
	@Test fun hooksProblem_light() = shoot("hooks-problem", false, hooksProblem)
	@Test fun hooksProblem_dark() = shoot("hooks-problem", true, hooksProblem)
	@Test fun empty_light() = shoot("empty", false, empty)
	@Test fun empty_dark() = shoot("empty", true, empty)
	@Test fun partial_light() = shoot("partial", false, partial)
	@Test fun partial_dark() = shoot("partial", true, partial)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneBridgeScreenshots : BridgeScreenshots("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class TabletLandscapeBridgeScreenshots : BridgeScreenshots("tablet-landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_PORTRAIT)
class TabletPortraitBridgeScreenshots : BridgeScreenshots("tablet-portrait")

/** A phone tall enough to show the whole page, since the list under the switches is the point of the screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h1900dp-xhdpi")
class PhoneFullBridgeScreenshots : BridgeScreenshots("phone-full")
