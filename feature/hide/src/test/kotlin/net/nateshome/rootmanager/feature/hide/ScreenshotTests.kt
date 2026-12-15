package net.nateshome.rootmanager.feature.hide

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
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.StatusKind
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
}

private val catalog = HideCatalog.bundled()
private val hmaEntry = catalog.entry(HideCatalog.HMA)!!
private val pifEntry = catalog.entry(HideCatalog.PIF)!!

private fun release(entry: HideModuleEntry, version: String, sha: String? = "c7b99d668db58bb0acb51cbb01859b8c7736b978957d4dcad83bd177edb65e4d") =
	HideRelease("tag", version, "${entry.name}-$version.zip", "https://github.com/${entry.repo}/releases/download/tag/${entry.name}-$version.zip", 2_631_968, sha)

private fun card(entry: HideModuleEntry, id: String?, version: String, status: ModuleStatus, latest: String? = null, note: String? = null): ModuleCard {
	val feed = latest?.let { HideFeed(listOf(release(entry, it))) }
	val update = latest?.takeIf { id != null && HideVersions.isNewer(it, version) }?.let { Update(version, it, feed!!.latest!!.url) }
	return ModuleCard(HideModuleState(entry, id, version, status, note = note), feed, update)
}

private fun overview(
	hma: ModuleCard, pif: ModuleCard, deny: Int? = 3, enforced: Boolean = true, zygisk: Boolean = true,
	hmaEditable: Boolean = true, hmaNote: String? = null, hmaSetup: Boolean = false, hidden: Int = 3, unfinished: Int = 1
) = HideOverview(hma, pif, deny, enforced, zygisk, canInstall = true, canRefreshFingerprint = true, hmaEditable = hmaEditable, hmaNote = hmaNote, hmaSetup = hmaSetup, hiddenCount = hidden, unfinishedCount = unfinished)

private val mixed = overview(
	card(hmaEntry, "hma_oss_zygisk", "oss-177", ModuleStatus.ACTIVE, latest = "oss-179"),
	card(pifEntry, "playintegrityfix", "v19", ModuleStatus.ACTIVE, latest = "v19")
)

private val fresh = overview(
	card(hmaEntry, null, "", ModuleStatus.NOT_INSTALLED, latest = "oss-179"),
	card(pifEntry, null, "", ModuleStatus.NOT_INSTALLED, latest = "v19"),
	deny = 0, enforced = false, zygisk = false, hmaEditable = false, hidden = 0, unfinished = 0
)

private val reboot = overview(
	card(hmaEntry, "hma_oss_zygisk", "oss-179", ModuleStatus.NEEDS_REBOOT, latest = "oss-179"),
	card(pifEntry, "playintegrityfork", "v18", ModuleStatus.INSTALLED, latest = "v19"),
	deny = 1, enforced = true, hmaEditable = false, hmaNote = "Reboot once so HMA-OSS can start", hidden = 1, unfinished = 1
)

private val setup = overview(
	card(hmaEntry, "hma_oss_zygisk", "oss-179", ModuleStatus.ACTIVE, latest = "oss-179"),
	card(pifEntry, "playintegrityfix", "v19", ModuleStatus.ACTIVE, latest = "v19"),
	hmaEditable = false, hmaNote = "HMA-OSS has not saved any settings yet. Open it once and change one setting", hmaSetup = true, hidden = 0, unfinished = 0
)

private fun app(pkg: String, label: String, uid: Int = 10400) = AppInfo(pkg, label, uid)

private fun row(app: AppInfo, deny: Boolean, hma: HmaRule, someProcesses: Boolean = false, root: Boolean = false) =
	HideRow(app, deny, someProcesses, hma, root, Layers(true, true, null))

private val rows = listOf(
	row(app("com.example.bank", "Bank"), deny = true, hma = HmaRule.HIDDEN),
	row(app("com.example.wallet", "Wallet"), deny = true, hma = HmaRule.HIDDEN),
	row(app("com.example.game", "Arena Online"), deny = false, hma = HmaRule.NONE, someProcesses = true),
	row(app("com.anthropic.claude", "Claude"), deny = false, hma = HmaRule.SCOPED),
	row(app("com.example.mail", "Mail"), deny = false, hma = HmaRule.NONE),
	row(app("com.example.maps", "Maps"), deny = false, hma = HmaRule.NONE),
	row(app("com.example.shell", "Shell Tools"), deny = false, hma = HmaRule.NONE, root = true),
	row(app("com.termux", "Terminal"), deny = false, hma = HmaRule.NONE, root = true)
)

private val appsReady = HideApps(rows, Layers(true, true, null), denyEnforced = true)

private val findingsHidden = listOf(
	Finding(StatusKind.Ok, "Magisk traces", "Hidden by the DenyList"),
	Finding(StatusKind.Ok, "App list", "Root apps are hidden by HMA-OSS"),
	Finding(StatusKind.Ok, "Root apps", "None visible"),
	Finding(StatusKind.Ok, "su command", "Not reachable by this app"),
	Finding(StatusKind.Ok, "Zygisk", "Not visible"),
	Finding(StatusKind.Warn, "Bootloader", "Unlocked. A basic verdict at best, even with Play Integrity Fork")
)

private val consoleLines = listOf(
	"- Fetching the latest fingerprint",
	"- Pixel 9 Pro, Android 16",
	"- Wrote custom.pif.prop",
	"- Restarting Play services"
)

/** Hide root screens in light and dark, written to `src/test/snapshots/hide/`. */
abstract class HideScreenshots(private val device: String) {
	@get:Rule val compose = createComposeRule()

	private fun shoot(name: String, dark: Boolean, state: HideState) {
		compose.setContent {
			val d = LocalDensity.current
			CompositionLocalProvider(LocalDensity provides Density(d.density, 1f)) {
				AppTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
					AdaptiveShell(Destinations.all, Destinations.HOME, onSelect = {}, Modifier.fillMaxSize()) {
						Box(Modifier.fillMaxSize()) { HideContent(state, Modifier, HideActions()) }
					}
				}
			}
		}
		compose.onRoot().captureRoboImage("src/test/snapshots/hide/$device-$name-${if (dark) "dark" else "light"}.png")
	}

	private fun overviewMixed(dark: Boolean) = shoot("overview", dark, HideState(overview = Loadable.Ready(mixed), apps = Loadable.Ready(appsReady)))
	private fun overviewFresh(dark: Boolean) = shoot("overview-fresh", dark, HideState(overview = Loadable.Ready(fresh)))
	private fun overviewReboot(dark: Boolean) = shoot("overview-reboot", dark, HideState(overview = Loadable.Ready(reboot)))
	private fun overviewSetup(dark: Boolean) = shoot("overview-setup", dark, HideState(overview = Loadable.Ready(setup)))
	private fun confirm(dark: Boolean) = shoot(
		"install-confirm", dark,
		HideState(overview = Loadable.Ready(fresh), pending = PendingInstall(HideCatalog.HMA, "HMA-OSS", release(hmaEntry, "oss-179")))
	)
	private fun apps(dark: Boolean) = shoot("hidden-apps", dark, HideState(page = HidePage.APPS, overview = Loadable.Ready(mixed), apps = Loadable.Ready(appsReady)))
	private fun appsBusy(dark: Boolean) = shoot(
		"hidden-apps-busy", dark,
		HideState(
			page = HidePage.APPS, overview = Loadable.Ready(mixed), apps = Loadable.Ready(appsReady),
			toggling = mapOf("com.example.mail" to true),
			appsMessage = AppsMessage("Couldn't update HMA-OSS. Try again", app("com.example.maps", "Maps") to true)
		)
	)
	private fun check(dark: Boolean) = shoot(
		"check-app", dark,
		HideState(
			page = HidePage.CHECK, overview = Loadable.Ready(mixed),
			check = CheckState(rows.map { it.app }, rows[0].app, findingsHidden)
		)
	)
	private fun console(dark: Boolean) = shoot(
		"console", dark,
		HideState(page = HidePage.CONSOLE, overview = Loadable.Ready(mixed), console = ConsoleState("Refresh fingerprint", consoleLines, running = false, exitCode = 0))
	)

	@Test fun overview_light() = overviewMixed(false)
	@Test fun overview_dark() = overviewMixed(true)
	@Test fun overviewFresh_light() = overviewFresh(false)
	@Test fun overviewFresh_dark() = overviewFresh(true)
	@Test fun overviewReboot_dark() = overviewReboot(true)
	@Test fun overviewSetup_light() = overviewSetup(false)
	@Test fun overviewSetup_dark() = overviewSetup(true)
	@Test fun confirm_light() = confirm(false)
	@Test fun confirm_dark() = confirm(true)
	@Test fun apps_light() = apps(false)
	@Test fun apps_dark() = apps(true)
	@Test fun appsBusy_light() = appsBusy(false)
	@Test fun appsBusy_dark() = appsBusy(true)
	@Test fun check_light() = check(false)
	@Test fun check_dark() = check(true)
	@Test fun console_light() = console(false)
	@Test fun console_dark() = console(true)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneHideScreenshots : HideScreenshots("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class TabletLandscapeHideScreenshots : HideScreenshots("tablet-landscape")
