package net.nateshome.rootmanager.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.ChipOption
import net.nateshome.rootmanager.ui.components.FilterChipRow
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.ModuleRow
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.SectionTab
import net.nateshome.rootmanager.ui.components.SectionTabs
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.ToggleRow
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.AppShapes
import net.nateshome.rootmanager.ui.theme.AppTypography
import net.nateshome.rootmanager.ui.theme.LocalStatusColors
import net.nateshome.rootmanager.ui.theme.StatusColors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The look on a Material You light scheme (lavender, as a Pixel hands out), which the Nebula-only tests
 * never showed: header actions must be flat tonal circles with no halo, rows and tabs raised by tone alone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class LavenderLight {
	@get:Rule val compose = createComposeRule()

	private val lavender = lightColorScheme(
		primary = Color(0xFF6750A4), onPrimary = Color(0xFFFFFFFF),
		primaryContainer = Color(0xFFEADDFF), onPrimaryContainer = Color(0xFF4F378B),
		secondary = Color(0xFF625B71), onSecondary = Color(0xFFFFFFFF),
		secondaryContainer = Color(0xFFE8DEF8), onSecondaryContainer = Color(0xFF4A4458),
		tertiary = Color(0xFF7D5260), onTertiary = Color(0xFFFFFFFF),
		tertiaryContainer = Color(0xFFFFD8E4), onTertiaryContainer = Color(0xFF633B48),
		background = Color(0xFFFEF7FF), onBackground = Color(0xFF1D1B20),
		surface = Color(0xFFFEF7FF), onSurface = Color(0xFF1D1B20),
		surfaceVariant = Color(0xFFE7E0EC), onSurfaceVariant = Color(0xFF49454F),
		surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF7F2FA),
		surfaceContainer = Color(0xFFF3EDF7), surfaceContainerHigh = Color(0xFFECE6F0), surfaceContainerHighest = Color(0xFFE6E0E9),
		outline = Color(0xFF79747E), outlineVariant = Color(0xFFCAC4D0)
	)

	@Composable
	private fun Content() {
		Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
			ScreenHeader("Root", actions = {
				HeaderAction(AppIcons.Plus, "Add an app") {}
				HeaderAction(AppIcons.Refresh, "Refresh") {}
				HeaderAction(AppIcons.Settings, "Engine settings") {}
				HeaderAction(AppIcons.Clock, "Logs") {}
			})
			SectionTabs(listOf(SectionTab("a", "Modules", "3"), SectionTab("b", "Logs"), SectionTab("c", "Settings")), "a", {})
			FilterChipRow(listOf(ChipOption("1", "Suggested", AppIcons.Check), ChipOption("2", "No system")), setOf("1"), {})
			Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
				Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
					ModuleRow("ADB shell (USB computer)", "1.0", "Open one", true, {}, selected = true, badges = listOf(RowBadge(StatusKind.Warn, "Restricted")))
					ModuleRow("Terminal", "2.4", "Resting row", true, {})
				}
				SectionCard("Access", Modifier.weight(1f)) {
					ToggleRow("Allow root", true, {})
					ActionButton("Revoke", {}, style = ActionStyle.DangerTonal, glyph = AppIcons.Trash)
					ActionButton("Reopen", {}, glyph = AppIcons.OpenOut)
				}
			}
		}
	}

	@Test fun lavenderLight() {
		compose.setContent {
			CompositionLocalProvider(LocalStatusColors provides StatusColors.Light) {
				MaterialTheme(colorScheme = lavender, typography = AppTypography, shapes = AppShapes) {
					Surface(Modifier.fillMaxSize(), color = lavender.surface) { Content() }
				}
			}
		}
		compose.onRoot().captureRoboImage("src/test/snapshots/states/tablet-landscape-lavender-light.png")
	}
}
