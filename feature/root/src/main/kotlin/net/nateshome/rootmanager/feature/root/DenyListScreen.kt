package net.nateshome.rootmanager.feature.root

import net.nateshome.rootmanager.core.apps.AppInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.icons.AppIcons

data class DenyActions(
	val onQuery: (String) -> Unit = {},
	val onShowSystem: (Boolean) -> Unit = {},
	val onShowCore: (Boolean) -> Unit = {},
	val onSort: (DenySort) -> Unit = {},
	val onReverse: (Boolean) -> Unit = {},
	val onApp: (AppInfo, Boolean) -> Unit = { _, _ -> },
	val onProcess: (AppInfo, String, Boolean) -> Unit = { _, _, _ -> },
	val onRefresh: () -> Unit = {},
	val onBack: () -> Unit = {}
)

private val sortLabels = listOf(DenySort.NAME to "Name", DenySort.PACKAGE to "Package", DenySort.INSTALLED to "Installed", DenySort.UPDATED to "Updated")

/**
 * Apps and processes hidden from. The app switch covers all its processes; tap a row to open
 * the per-process switches. [initialExpanded] are package names shown open.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DenyListScreen(
	state: Loadable<DenyListState>,
	modifier: Modifier = Modifier,
	actions: DenyActions = DenyActions(),
	initialExpanded: Set<String> = emptySet()
) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { s, _ ->
		var expandedKeys by rememberSaveable { mutableStateOf(initialExpanded.toList()) }
		LazyColumn(
			Modifier.fillMaxWidth(),
			contentPadding = PaddingValues(Space.S4),
			verticalArrangement = Arrangement.spacedBy(Space.S4)
		) {
			item { BackHeader("DenyList", actions.onBack) }
			item { SearchField(s.query, actions.onQuery) }
			item {
				FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
					FilterChip(s.showSystem, { actions.onShowSystem(!s.showSystem) }, { Text("System") }, Modifier.heightIn(min = Space.Target))
					FilterChip(s.showCore, { actions.onShowCore(!s.showCore) }, { Text("Core") }, Modifier.heightIn(min = Space.Target))
					FilterChip(s.reverse, { actions.onReverse(!s.reverse) }, { Text("Reverse") }, Modifier.heightIn(min = Space.Target))
				}
			}
			item {
				ChoiceRow("Sort by", sortLabels, s.sort, actions.onSort)
			}
			if (s.rows.isEmpty()) item { EmptyState("No apps found", "", icon = AppIcons.Discover) }
			items(s.rows, key = { "${it.app.uid}:${it.app.packageName}" }) { row ->
				val open = row.app.packageName in expandedKeys
				Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
					AppRow(
						title = row.app.label,
						subtitle = row.app.packageName,
						glyph = AppIcons.Hooks,
						badges = buildList {
							if (row.processes.size > 1 && row.checkedCount > 0 && !row.allChecked) {
								add(RowBadge(StatusKind.Info, "${row.checkedCount} of ${row.processes.size}", AppIcons.Hooks))
							}
						},
						onClick = {
							val k = row.app.packageName
							expandedKeys = if (open) expandedKeys - k else expandedKeys + k
						},
						trailing = { Switch(checked = row.allChecked, onCheckedChange = { actions.onApp(row.app, it) }) }
					)
					if (open) {
						row.processes.forEach { p ->
							SwitchRow(p.name, p.checked, { actions.onProcess(row.app, p.name, it) }, Modifier.padding(start = Space.S6, end = Space.S2))
						}
					}
				}
			}
		}
	}
}
