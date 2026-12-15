package net.nateshome.rootmanager.ui.shell

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.LabelTip
import net.nateshome.rootmanager.ui.components.LocalShowLabels
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.AppMotion
import net.nateshome.rootmanager.ui.theme.tones

/** One place the shell can go. */
data class ShellDestination(val id: String, val label: String, val icon: ImageVector)

/**
 * The app frame over the flat canvas: a floating icon pill (the rail) beside the content when the window is
 * wider than a phone, a bar along the bottom when it is not. The open place is raised by tone with a faint
 * primary wash (no shadow anywhere) and a primary-family glyph; no indicator pill outline. The marker
 * fades 150 ms on both the old and new item; presses ripple inside the item's own circle. It keeps every screen clear of the
 * status bar and display cutouts. [content] fills the rest and decides its own panes.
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
	val bottom = layoutType == NavigationSuiteType.NavigationBar
	Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
		if (bottom) {
			Column(Modifier.fillMaxSize()) {
				// Screens start below the status bar and clear of cutouts; the bar handles its own edges.
				Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) { content() }
				BottomBar(destinations, selectedId, onSelect)
			}
		} else {
			Row(Modifier.fillMaxSize()) {
				Rail(destinations, selectedId, onSelect)
				Box(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))) { content() }
			}
		}
	}
}

/**
 * The strength of the open item's marker: 0 resting, 1 open. The old item fades out while the new one
 * fades in, both within [AppMotion.indicator]'s 150 ms, so nothing lingers on the item you left.
 */
@Composable
private fun rise(on: Boolean): Float =
	animateFloatAsState(if (on) 1f else 0f, AppMotion.indicator(), label = "nav marker").value

/** The marker strength an item currently draws, for tests: 0 once the item is no longer open. */
internal val NavMarkerAlpha = SemanticsPropertyKey<Float>("NavMarkerAlpha")
private var SemanticsPropertyReceiver.navMarkerAlpha by NavMarkerAlpha

@Composable
private fun Rail(destinations: List<ShellDestination>, selectedId: String, onSelect: (String) -> Unit) {
	val tones = MaterialTheme.tones
	Box(
		Modifier
			.fillMaxHeight()
			.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
			.padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 16.dp),
		contentAlignment = Alignment.Center
	) {
		val labelled = LocalShowLabels.current
		Column(
			// Glyphs only: a 64 dp pill. With labels it is 80 dp and grows to fit the longest word (text size, other languages).
			Modifier
				.then(if (labelled) Modifier.widthIn(min = 80.dp).width(IntrinsicSize.Max) else Modifier.width(64.dp))
				.background(tones.card, RoundedCornerShape(36.dp))
				.padding(8.dp),
			verticalArrangement = Arrangement.spacedBy(if (labelled) 4.dp else 8.dp),
			horizontalAlignment = Alignment.CenterHorizontally
		) {
			destinations.forEach { d ->
				val pick = { onSelect(d.id) }
				if (labelled) BarItem(d, d.id == selectedId, true, Modifier.fillMaxWidth(), markerWidth = 56.dp, onClick = pick)
				else RailItem(d, d.id == selectedId, pick)
			}
		}
	}
}

@Composable
private fun RailItem(d: ShellDestination, on: Boolean, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val tones = MaterialTheme.tones
	val up = rise(on)
	val source = remember { MutableInteractionSource() }
	LabelTip(d.label) {
	Box(
		Modifier
			.size(48.dp)
			.testTag("nav-${d.id}")
			.semantics { navMarkerAlpha = up }
			.clip(CircleShape)
			.background(tones.raised.copy(alpha = up))
			.background(colors.primaryContainer.copy(alpha = 0.55f * up))
			.selectable(selected = on, interactionSource = source, indication = LocalIndication.current, role = Role.Tab, onClick = onClick),
		contentAlignment = Alignment.Center
	) {
		// The destination is named for screen readers; the rail is glyphs only.
		Icon(d.icon, d.label, Modifier.size(26.dp), tint = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant)
	}
	}
}

@Composable
private fun BottomBar(destinations: List<ShellDestination>, selectedId: String, onSelect: (String) -> Unit) {
	val tones = MaterialTheme.tones
	// Five labels only fit on one line up to about 130% text; past that the bar shows glyphs.
	val showLabels = LocalDensity.current.fontScale <= 1.3f && LocalShowLabels.current
	val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
	Surface(Modifier.fillMaxWidth(), shape = shape, color = tones.card) {
		Row(
			Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(horizontal = 8.dp, vertical = 8.dp),
			horizontalArrangement = Arrangement.spacedBy(4.dp)
		) {
			destinations.forEach { d -> BarItem(d, d.id == selectedId, showLabels, Modifier.weight(1f)) { onSelect(d.id) } }
		}
	}
}

@Composable
private fun BarItem(d: ShellDestination, on: Boolean, showLabel: Boolean, modifier: Modifier, markerWidth: Dp = 64.dp, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val tones = MaterialTheme.tones
	val up = rise(on)
	val source = remember { MutableInteractionSource() }
	val item: @Composable (Modifier) -> Unit = { m ->
		Column(
			m.heightIn(min = 56.dp).selectable(selected = on, interactionSource = source, indication = null, role = Role.Tab, onClick = onClick).padding(vertical = 4.dp),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.Center
		) {
			Box(
				Modifier
					.size(width = markerWidth, height = 32.dp)
					.testTag("nav-${d.id}")
					.semantics { navMarkerAlpha = up }
					.clip(CircleShape)
					.background(tones.raised.copy(alpha = up))
					.background(colors.primaryContainer.copy(alpha = 0.55f * up))
					.indication(source, LocalIndication.current),
				contentAlignment = Alignment.Center
			) {
				Icon(d.icon, if (showLabel) null else d.label, Modifier.size(24.dp), tint = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant)
			}
			if (showLabel) {
				Text(
					d.label, Modifier.padding(top = 2.dp), maxLines = 1, softWrap = false,
					style = MaterialTheme.typography.labelMedium, color = if (on) colors.onSurface else colors.onSurfaceVariant
				)
			}
		}
	}
	if (showLabel) item(modifier) else LabelTip(d.label, modifier) { item(Modifier) }
}

/** The top-level places, in order. Ids are stable; the app maps each to a screen. */
object Destinations {
	const val HOME = "home"
	const val ROOT = "root"
	const val MODULES = "modules"
	const val SETTINGS = "settings"

	/** Not tabs: Discover opens from Modules > Browse, Engines from Home's engine cards. */
	const val DISCOVER = "discover"
	const val ENGINES = "engines"

	val all = listOf(
		ShellDestination(HOME, "Home", AppIcons.Home),
		ShellDestination(ROOT, "Root", AppIcons.Root),
		ShellDestination(MODULES, "Modules", AppIcons.Modules),
		ShellDestination(SETTINGS, "Settings", AppIcons.Settings)
	)
}
