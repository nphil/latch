package net.nateshome.rootmanager.feature.engines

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
import net.nateshome.rootmanager.core.engine.BootImage
import net.nateshome.rootmanager.core.engine.WritePlan
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.registry.PluginEntry
import net.nateshome.rootmanager.core.registry.PluginKind
import net.nateshome.rootmanager.core.registry.VersionRange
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

private fun card(
	entry: PluginEntry,
	version: String,
	latest: String?,
	tested: VersionRange = entry.tested,
	feed: Feed? = null,
	facts: List<Fact> = emptyList(),
	health: FrameworkHealth? = null
): PluginCard {
	val release = latest?.let { releaseOf(entry, it) }
	return PluginCard(
		id = entry.id, name = entry.name, kind = entry.kind, installed = true, version = version, facts = facts + (health?.facts() ?: emptyList()), health = health,
		feed = feed ?: (release?.let { fresh(it) } ?: Feed.Offline("No connection")),
		latest = release, updateAvailable = release != null && TestedRange.isNewer(release.version, version),
		tested = tested,
		installedTested = TestedRange.of(version, tested),
		latestTested = release?.let { TestedRange.of(it.version, tested) } ?: TestedState.UNKNOWN,
		canUpdate = true, canManage = true
	)
}

private val magiskFacts = listOf(Fact(net.nateshome.rootmanager.ui.components.StatusKind.Ok, "Zygisk on"), Fact(net.nateshome.rootmanager.ui.components.StatusKind.Ok, "Ramdisk"))
private val vectorFacts = listOf(Fact(net.nateshome.rootmanager.ui.components.StatusKind.Info, "API 102"), Fact(net.nateshome.rootmanager.ui.components.StatusKind.Info, "6 modules"))

private val healthy = FrameworkHealth(SelinuxMode.ENFORCING, wrapperMounted = true, inliningDisabled = false)
private val broken = FrameworkHealth(SelinuxMode.PERMISSIVE, wrapperMounted = false, inliningDisabled = false)

private val verification = Verification("5d41402abc4b2a76b9719d911017c592e3b0c44298fc1c149afbf4c8996fb924", signerPinned = true, digestChecked = true)

private fun confirmPage(op: WriteOp, release: Release, backup: Boolean = true, extras: List<BootImage> = emptyList()): Page.ConfirmWrite {
	val c = card(magiskEntry, "31.1", release.version)
	val target = FakeData.bootTarget.let { if (backup) it else it.copy(backup = it.backup.copy(present = false, location = "")) }
	val plan = WritePlan(op.kind, listOf(if (op == WriteOp.INACTIVE_SLOT) target.inactive!! else target.active) + extras, target.backup)
	val write = BootWrite(op, release, "/cache/${release.asset.name}", verification, plan, InstallChoices(keepVerity = true))
	val from = Page.Package(c, release, listOf(release), DownloadState.Ready(write.file, verification), InstallChoices(), Loadable.Ready(target))
	return Page.ConfirmWrite(c, write, from)
}

/** Engines screens in the full device matrix, light and dark, written to `src/test/snapshots/engines/`. */
abstract class EnginesScreenshots(private val device: String) {
	@get:Rule val compose = createComposeRule()

	private fun shoot(name: String, dark: Boolean, content: @Composable () -> Unit) {
		compose.setContent {
			val d = LocalDensity.current
			CompositionLocalProvider(LocalDensity provides Density(d.density, 1f)) {
				AppTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
					AdaptiveShell(Destinations.all, Destinations.HOME, onSelect = {}, Modifier.fillMaxSize()) {
						Box(Modifier.fillMaxSize()) { content() }
					}
				}
			}
		}
		compose.onRoot().captureRoboImage("src/test/snapshots/engines/$device-$name-${if (dark) "dark" else "light"}.png")
	}

	private fun overview(dark: Boolean) = shoot("overview", dark) {
		EnginesScreen(
			Loadable.Ready(listOf(card(magiskEntry, "31.1", "31.1", facts = magiskFacts), card(vectorEntry, "2.2", "2.2", facts = vectorFacts, health = healthy))),
			NOW,
			actions = OverviewActions(onOpenFrameworkLogs = {}, onOpenFrameworkSettings = {})
		)
	}

	private fun updateAvailable(dark: Boolean) = shoot("update-available", dark) {
		EnginesScreen(
			Loadable.Ready(
				listOf(
					card(magiskEntry, "31.1", "31.2", tested = VersionRange("31.1", "31.2"), facts = magiskFacts),
					card(vectorEntry, "2.2", "2.2", feed = Feed.Stale(listOf(releaseOf(vectorEntry, "2.2")), NOW - 3 * 3_600_000, "No connection"), facts = vectorFacts)
				)
			),
			NOW
		)
	}

	private fun beyondTested(dark: Boolean) = shoot("beyond-tested-range", dark) {
		EnginesScreen(
			Loadable.Ready(listOf(card(magiskEntry, "31.1", "31.2", facts = magiskFacts), card(vectorEntry, "2.3", "2.3", facts = vectorFacts, health = broken))),
			NOW
		)
	}

	private fun packagePage(dark: Boolean) = shoot("package", dark) {
		val r = releaseOf(magiskEntry, "31.2")
		val c = card(magiskEntry, "31.1", "31.2")
		PackageScreen(
			Page.Package(c, r, listOf(r, releaseOf(magiskEntry, "31.1")), DownloadState.Ready("/cache/${r.asset.name}", verification), InstallChoices(keepVerity = true), Loadable.Ready(FakeData.bootTarget))
		)
	}

	private fun vectorOverview(dark: Boolean) = shoot("vector-overview", dark) {
		EnginesScreen(
			Loadable.Ready(listOf(card(vectorEntry, "2.1", "2.2", facts = vectorFacts, health = healthy))),
			NOW,
			actions = OverviewActions(onOpenFrameworkLogs = {}, onOpenFrameworkSettings = {})
		)
	}

	private fun vectorPackage(dark: Boolean) = shoot("vector-package", dark) {
		val r = releaseOf(vectorEntry, "2.2")
		PackageScreen(
			Page.Package(card(vectorEntry, "2.2", "2.2", facts = vectorFacts, health = healthy), r, listOf(r, releaseOf(vectorEntry, "2.1")), DownloadState.Ready("/cache/${r.asset.name}", verification), InstallChoices(), null)
		)
	}

	private fun d4Confirm(dark: Boolean) = shoot("d4-confirm", dark) {
		BootWriteScreen(confirmPage(WriteOp.DIRECT, releaseOf(magiskEntry, "31.2"), backup = false))
	}

	private fun console(dark: Boolean) = shoot("console", dark) {
		ConsoleScreen(
			Page.Console(
				"Install 31.2 to init_boot_b",
				listOf(
					"- Device platform: arm64-v8a", "- Installing: 31.2 (31200)", "- Mounting partitions", "- Target image: /dev/block/by-name/init_boot_b",
					"- Backing up stock image", "- Unpacking boot image", "- Checking ramdisk status", "- Patching ramdisk", "- Repacking boot image",
					"- Flashing new boot image", "- Done"
				),
				running = false, exitCode = 0, canReboot = true, canSoftReboot = true
			)
		)
	}

	@Test fun overview_light() = overview(false)
	@Test fun overview_dark() = overview(true)
	@Test fun updateAvailable_light() = updateAvailable(false)
	@Test fun updateAvailable_dark() = updateAvailable(true)
	@Test fun beyondTested_light() = beyondTested(false)
	@Test fun beyondTested_dark() = beyondTested(true)
	@Test fun vectorOverview_light() = vectorOverview(false)
	@Test fun vectorOverview_dark() = vectorOverview(true)
	@Test fun vectorPackage_light() = vectorPackage(false)
	@Test fun vectorPackage_dark() = vectorPackage(true)
	@Test fun package_light() = packagePage(false)
	@Test fun package_dark() = packagePage(true)
	private fun d4Uninstall(dark: Boolean) = shoot("d4-uninstall", dark) {
		BootWriteScreen(
			confirmPage(
				WriteOp.UNINSTALL, releaseOf(magiskEntry, "31.1"),
				extras = listOf(BootImage("dtbo_b", "/dev/block/by-name/dtbo_b", "_b"), BootImage("dtb_b", "/dev/block/by-name/dtb_b", "_b"))
			)
		)
	}

	@Test fun d4Uninstall_light() = d4Uninstall(false)
	@Test fun d4Uninstall_dark() = d4Uninstall(true)
	@Test fun d4Confirm_light() = d4Confirm(false)
	@Test fun d4Confirm_dark() = d4Confirm(true)
	@Test fun console_light() = console(false)
	@Test fun console_dark() = console(true)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneEnginesScreenshots : EnginesScreenshots("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class TabletLandscapeEnginesScreenshots : EnginesScreenshots("tablet-landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_PORTRAIT)
class TabletPortraitEnginesScreenshots : EnginesScreenshots("tablet-portrait")
