@file:OptIn(ExperimentalMaterial3AdaptiveApi::class)

package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.ui.components.EmptyState

/** What a wide screen shows in the detail pane while nothing is picked; the same look in every tab. */
internal class PanePlaceholder(val title: String, val icon: ImageVector)

@Composable
internal fun Placeholder(p: PanePlaceholder) = EmptyState(p.title, modifier = Modifier.fillMaxSize(), icon = p.icon)

/**
 * The one list | detail layout every Discover tab uses, so switching tabs never reflows the screen.
 * Wide: both panes. Narrow: the list, and the detail slides over it (the scaffold's own motion, reversed on Back).
 * [selected] is the pick the view model holds; picking a row or pressing Back reports through [onSelect].
 */
@Composable
internal fun PaneHost(
	selected: String?,
	onSelect: (String?) -> Unit,
	placeholder: PanePlaceholder,
	list: @Composable (open: (String) -> Unit) -> Unit,
	detail: @Composable (key: String, onBack: (() -> Unit)?) -> Unit,
	modifier: Modifier = Modifier
) {
	val scope = rememberCoroutineScope()
	val navigator = rememberListDetailPaneScaffoldNavigator<String>(
		initialDestinationHistory = listOfNotNull(
			ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.List),
			selected?.let { ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.Detail, it) }
		)
	)
	val shown = navigator.currentDestination?.takeIf { it.pane == ListDetailPaneScaffoldRole.Detail }?.contentKey
	// The pick changed from outside (another tab opened a module): follow it.
	LaunchedEffect(selected) {
		if (selected != shown) {
			if (selected != null) navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, selected)
			else navigator.navigateBack(BackNavigationBehavior.PopLatest)
		}
	}
	// A tap or the Back gesture moved the scaffold: tell the view model.
	LaunchedEffect(shown) { if (shown != selected) onSelect(shown) }
	NavigableListDetailPaneScaffold(
		navigator = navigator,
		modifier = modifier.fillMaxSize(),
		listPane = {
			AnimatedPane {
				list { key -> scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, key) } }
			}
		},
		detailPane = {
			AnimatedPane {
				if (shown == null) {
					Placeholder(placeholder)
				} else {
					val twoPane = navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] != PaneAdaptedValue.Hidden
					detail(shown, if (twoPane) null else ({ scope.launch { navigator.navigateBack() }; Unit }))
				}
			}
		}
	)
}
