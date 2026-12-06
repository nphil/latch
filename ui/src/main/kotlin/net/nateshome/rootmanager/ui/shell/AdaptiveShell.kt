package net.nateshome.rootmanager.ui.shell

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import net.nateshome.rootmanager.ui.components.Backdrop
import net.nateshome.rootmanager.ui.icons.AppIcons

/** One place the shell can go. */
data class ShellDestination(val id: String, val label: String, val icon: ImageVector)

/**
 * The app frame: a bottom bar on a compact window, a navigation rail when wider, over the
 * theme's ambient backdrop. It keeps every screen clear of the status bar and display cutouts. [content] fills the rest and decides its own panes.
 */
@Composable
fun AdaptiveShell(
	destinations: List<ShellDestination>,
	selectedId: String,
	onSelect: (String) -> Unit,
	modifier: Modifier = Modifier,
	content: @Composable () -> Unit
) {
	val layoutType = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo())
	// Five bottom-bar labels only fit on one line up to about 130% text; past that the bar shows icons.
	val showLabels = layoutType != NavigationSuiteType.NavigationBar || LocalDensity.current.fontScale <= 1.3f
	Backdrop(modifier) {
		NavigationSuiteScaffold(
			navigationSuiteItems = {
				destinations.forEach { d ->
					item(
						selected = d.id == selectedId,
						onClick = { onSelect(d.id) },
						icon = { Icon(d.icon, contentDescription = if (showLabels) null else d.label) },
						label = if (showLabels) {
							{ Text(d.label, maxLines = 1, softWrap = false) }
						} else null
					)
				}
			},
			layoutType = layoutType,
			containerColor = Color.Transparent
		) {
			// Screens start below the status bar and clear of cutouts; the rail or bar handles its own edge.
			val sides = if (layoutType == NavigationSuiteType.NavigationBar) {
				WindowInsetsSides.Top + WindowInsetsSides.Horizontal
			} else {
				WindowInsetsSides.Top + WindowInsetsSides.End
			}
			Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(sides))) { content() }
		}
	}
}

/** The top-level places, in order. Ids are stable; the app maps each to a screen. */
object Destinations {
	const val HOME = "home"
	const val ROOT = "root"
	const val MODULES = "modules"
	const val XPOSED = "xposed"
	const val SETTINGS = "settings"

	/** Not tabs: Discover opens from Modules > Browse, Engines from Home's engine cards. */
	const val DISCOVER = "discover"
	const val ENGINES = "engines"

	val all = listOf(
		ShellDestination(HOME, "Home", AppIcons.Home),
		ShellDestination(ROOT, "Root", AppIcons.Root),
		ShellDestination(MODULES, "Modules", AppIcons.Modules),
		ShellDestination(XPOSED, "Xposed", AppIcons.Hooks),
		ShellDestination(SETTINGS, "Settings", AppIcons.Settings)
	)
}
