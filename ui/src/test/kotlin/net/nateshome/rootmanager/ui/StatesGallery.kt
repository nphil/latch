package net.nateshome.rootmanager.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.Backdrop
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.components.ConsoleView
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.ErrorState
import net.nateshome.rootmanager.ui.components.HoldButtonFace
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.ModuleRow
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.StaleBanner
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.screens.HomeScreen
import net.nateshome.rootmanager.ui.shell.Destinations
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every shared component and state in one column, plus Home in its error and stale states. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class StatesGallery : ScreenshotTest("phone") {
	@OptIn(ExperimentalLayoutApi::class)
	@Composable
	private fun Gallery() {
		Backdrop {
			Column(
				Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
				verticalArrangement = Arrangement.spacedBy(16.dp)
			) {
				FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
					StatusPill(StatusKind.Ok, "Allowed")
					StatusPill(StatusKind.Bad, "Denied")
					StatusPill(StatusKind.Warn, "Reboot to apply")
					StatusPill(StatusKind.Info, "Restricted")
					StatusPill(StatusKind.Off, "Off")
				}
				ModuleRow(
					"Encore Tweaks", "5.2.2", "Special performance module for your device.",
					enabled = true, onEnabledChange = {},
					badges = listOf(RowBadge(StatusKind.Info, "5.3", AppIcons.Download), RowBadge(StatusKind.Warn, "Updates at next boot", AppIcons.Refresh, glyphOnly = true))
				)
				ModuleRow("QS Icon Fix", "1.0", "", enabled = false, onEnabledChange = {}, selected = true)
				SectionCard("Console") {
					ConsoleView(listOf("- Checking environment", "W/ no ramdisk, using boot image", "! install failed (exit 1)"), Modifier.height(110.dp))
				}
				HoldButtonFace("Remove module", "Hold to remove at next boot", 0f)
				HoldButtonFace("Remove module", "Hold to remove at next boot", 0.6f)
				StaleBanner("14 min ago", onRefresh = {})
				EmptyState("No modules", "Install one from a zip file.", actionLabel = "Install from file")
				ErrorState("Root shell was denied.", onRetry = {})
			}
		}
	}

	@Test fun gallery_light() = shoot("states", "components", false) { Gallery() }
	@Test fun gallery_dark() = shoot("states", "components", true) { Gallery() }

	@Test fun homeError_dark() = shoot("states", "home-error", true) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Error("Could not reach the root service.")) }
	}

	@Test fun homeStale_light() = shoot("states", "home-stale", false) {
		InShell(Destinations.HOME) { HomeScreen(Loadable.Ready(Fixtures.home(), staleAge = "14 min ago")) }
	}
}
