package net.nateshome.rootmanager.feature.root

import net.nateshome.rootmanager.core.apps.AppInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.ChipOption
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.FilterChipRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.ToggleRow
import net.nateshome.rootmanager.ui.components.contentWidth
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
@OptIn(ExperimentalMaterial3Api::class)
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
			Modifier.contentWidth(),
			contentPadding = PaddingValues(Space.S4),
			verticalArrangement = Arrangement.spacedBy(Space.S4)
		) {
			item { ScreenHeader("DenyList", onBack = actions.onBack, subtitle = "Hide root from these apps") }
			item { SearchField(s.query, actions.onQuery) }
			item {
				FilterChipRow(
					listOf(ChipOption("system", "System"), ChipOption("core", "Core"), ChipOption("reverse", "Reverse", AppIcons.Refresh)),
					buildSet { if (s.showSystem) add("system"); if (s.showCore) add("core"); if (s.reverse) add("reverse") },
					onToggle = {
						when (it) {
							"system" -> actions.onShowSystem(!s.showSystem)
							"core" -> actions.onShowCore(!s.showCore)
							else -> actions.onReverse(!s.reverse)
						}
					}
				)
			}
			item {
				FilterChipRow(
					sortLabels.map { ChipOption(it.first.name, it.second) }, setOf(s.sort.name),
					onToggle = { id -> actions.onSort(DenySort.valueOf(id)) }
				)
			}
			if (s.rows.isEmpty()) item { EmptyState("No apps found", icon = AppIcons.Discover) }
			items(s.rows, key = { "${it.app.uid}:${it.app.packageName}" }) { row ->
				val open = row.app.packageName in expandedKeys
				Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
					AppRow(
						title = row.app.label,
						subtitle = row.app.packageName,
						packageName = row.app.packageName,
						glyph = AppIcons.Apps,
						badges = buildList {
							if (row.processes.size > 1 && row.checkedCount > 0 && !row.allChecked) {
								add(RowBadge(StatusKind.Info, "${row.checkedCount} of ${row.processes.size} hidden", AppIcons.HideRoot))
							}
						},
						onClick = {
							val k = row.app.packageName
							expandedKeys = if (open) expandedKeys - k else expandedKeys + k
						},
						trailing = {
							Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
								Icon(if (open) AppIcons.ChevronDown else AppIcons.ChevronRight, if (open) "Hide processes" else "Show processes", Modifier.size(20.dp))
								Switch(checked = row.allChecked, onCheckedChange = { actions.onApp(row.app, it) })
							}
						}
					)
					if (open) {
						row.processes.forEach { p ->
							ToggleRow(p.name, p.checked, { actions.onProcess(row.app, p.name, it) }, Modifier.padding(start = Space.S8, end = Space.S4))
						}
					}
				}
			}
		}
	}
}
