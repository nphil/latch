package net.nateshome.rootmanager.feature.root

import net.nateshome.rootmanager.core.apps.AppInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons

data class PickerActions(
	val onQuery: (String) -> Unit = {},
	val onShowSystem: (Boolean) -> Unit = {},
	val onPick: (AppInfo) -> Unit = {},
	val onBack: () -> Unit = {}
)

/** Choose an app to give root. Tapping a row allows it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrantPickerScreen(state: Loadable<PickerState>, modifier: Modifier = Modifier, actions: PickerActions = PickerActions()) {
	LoadableContent(state, modifier) { s, _ ->
		LazyColumn(
			modifier.fillMaxWidth(),
			contentPadding = PaddingValues(Space.S4),
			verticalArrangement = Arrangement.spacedBy(Space.S4)
		) {
			item { BackHeader("Add an app", actions.onBack) }
			item { SearchField(s.query, actions.onQuery) }
			item {
				FilterChip(
					selected = s.showSystem, onClick = { actions.onShowSystem(!s.showSystem) },
					label = { Text("System apps") }, modifier = Modifier.heightIn(min = Space.Target)
				)
			}
			if (s.apps.isEmpty()) item { EmptyState("No apps found", "", icon = AppIcons.Discover) }
			items(s.apps, key = { "${it.uid}:${it.packageName}" }) { app ->
				AppRow(app.label, app.packageName, onClick = { actions.onPick(app) }, trailing = {
					androidx.compose.material3.Icon(AppIcons.ChevronRight, null)
				})
			}
		}
	}
}

