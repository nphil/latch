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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.ChipOption
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.FilterChipRow
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.NavRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionTab
import net.nateshome.rootmanager.ui.components.SectionTabs
import net.nateshome.rootmanager.ui.components.ToggleRow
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
		Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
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
				HoldButtonFace("Remove module", 0f)
				HoldButtonFace("Remove module", 0.6f)
				StaleBanner("14 min ago", onRefresh = {})
				EmptyState("No modules", actionLabel = "Install from file")
				ErrorState("Root shell was denied.", onRetry = {})
			}
		}
	}

	@Test fun gallery_light() = shoot("states", "components", false) { Gallery() }
	@Test fun gallery_dark() = shoot("states", "components", true) { Gallery() }

	@Composable
	private fun Primitives() {
		var tab by remember { mutableStateOf("modules") }
		var chips by remember { mutableStateOf(setOf("all")) }
		Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
			Column(
				Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
				verticalArrangement = Arrangement.spacedBy(12.dp)
			) {
				ScreenHeader("Xposed", actions = { HeaderAction(AppIcons.More, "More", {}) })
				SectionTabs(listOf(SectionTab("modules", "Modules"), SectionTab("logs", "Logs", badge = "3"), SectionTab("settings", "Settings")), tab, { tab = it })
				FilterChipRow(
					listOf("all", "enabled", "disabled", "updates", "with actions", "hidden", "system").map { ChipOption(it, it.replaceFirstChar(Char::uppercase)) },
					chips, { chips = if (it in chips) chips - it else chips + it }
				)
				ScreenHeader("Scope", onBack = {}, subtitle = "Encore Tweaks", actions = { HeaderAction(AppIcons.Refresh, "Refresh", {}, enabled = false) })
				SectionCard {
					ToggleRow("Zygisk", true, {}, glyph = AppIcons.Hooks)
					ToggleRow("Enforce DenyList", false, {}, glyph = AppIcons.Root, caption = "Hides root from listed apps")
					NavRow("Language", {}, glyph = AppIcons.Settings, value = "English")
				}
				Banner("Reboot to apply 2 changes", kind = BannerKind.Caution, actionLabel = "Reboot")
				Banner("Not available offline", kind = BannerKind.Info)
				Banner("This repository is blacklisted", kind = BannerKind.Blocked, actionLabel = "Details")
				EqualButtonRow(
					{ m -> ActionButton("Update", {}, m, ActionStyle.Primary, AppIcons.Download) },
					{ m -> ActionButton("Run action", {}, m, glyph = AppIcons.Play) },
					{ m -> ActionButton("Settings", {}, m, glyph = AppIcons.Settings) }
				)
				HoldButtonFace("Remove module", 0.6f)
				EmptyState("Nothing here", actionLabel = "Add one")
			}
		}
	}

	@Test fun primitives_light() = shoot("states", "primitives", false) { Primitives() }
	@Test fun primitives_dark() = shoot("states", "primitives", true) { Primitives() }
	@Test fun primitives_light_200() = shoot("states", "primitives", false, 2f) { Primitives() }
}
