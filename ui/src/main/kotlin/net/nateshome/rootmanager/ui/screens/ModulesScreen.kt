package net.nateshome.rootmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.ui.components.ConsoleView
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.HoldToConfirmButton
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ModuleRow
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StaleBanner
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

/** Everything the Modules screen shows. [console] holds the last output per module id. */
data class ModulesData(
	val modules: List<Module>,
	val updates: Map<String, Update> = emptyMap(),
	val capabilities: Set<Capability> = Capability.entries.toSet(),
	val console: Map<String, List<String>> = emptyMap()
)

data class ModulesActions(
	val onToggle: (id: String, enabled: Boolean) -> Unit = { _, _ -> },
	/** `removed = true` marks for removal at next boot; false undoes it. */
	val onRemove: (id: String, removed: Boolean) -> Unit = { _, _ -> },
	val onRunAction: (id: String) -> Unit = {},
	val onOpenSettings: (id: String) -> Unit = {},
	val onUpdate: (id: String) -> Unit = {},
	val onInstallFromFile: () -> Unit = {},
	val onBrowse: () -> Unit = {},
	val onRefresh: () -> Unit = {}
)

private fun Module.badges(update: Update?): List<RowBadge> = buildList {
	if (pendingRemove) add(RowBadge(StatusKind.Bad, "Removed at next boot"))
	else if (pendingUpdate) add(RowBadge(StatusKind.Warn, "Updates at next boot"))
	if (update != null) add(RowBadge(StatusKind.Info, "${update.latest} ready"))
}

/**
 * Modules: list and detail. One pane on a phone (a tap opens the detail, Back returns),
 * both panes side by side when wide. [initialSelectedId] opens a detail first.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun ModulesScreen(
	state: Loadable<ModulesData>,
	modifier: Modifier = Modifier,
	actions: ModulesActions = ModulesActions(),
	initialSelectedId: String? = null
) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { data, staleAge ->
		val scope = rememberCoroutineScope()
		val navigator = rememberListDetailPaneScaffoldNavigator<String>(
			initialDestinationHistory = listOfNotNull(
				ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.List),
				initialSelectedId?.let { ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.Detail, it) }
			)
		)
		val selectedId = navigator.currentDestination?.takeIf { it.pane == ListDetailPaneScaffoldRole.Detail }?.contentKey
		NavigableListDetailPaneScaffold(
			navigator = navigator,
			modifier = modifier,
			listPane = {
				AnimatedPane {
					ModuleList(
						data, staleAge, selectedId, actions,
						onOpen = { id -> scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, id) } }
					)
				}
			},
			detailPane = {
				AnimatedPane {
					val module = data.modules.firstOrNull { it.id == selectedId }
					if (module == null) {
						EmptyState("Pick a module", "Its details and actions show here.", Modifier.fillMaxWidth().padding(top = Space.S8))
					} else {
						val twoPane = navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] != PaneAdaptedValue.Hidden
						ModuleDetail(
							module, data.updates[module.id], data.capabilities, data.console[module.id].orEmpty(), actions,
							onBack = if (twoPane) null else ({ scope.launch { navigator.navigateBack() }; Unit })
						)
					}
				}
			}
		)
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModuleList(
	data: ModulesData,
	staleAge: String?,
	selectedId: String?,
	actions: ModulesActions,
	onOpen: (String) -> Unit
) {
	val off = data.modules.count { !it.enabled }
	val summary = if (data.modules.isEmpty()) null else buildString {
		append("${data.modules.size} installed")
		if (off > 0) append(", $off off")
	}
	LazyColumn(
		Modifier.fillMaxWidth(),
		contentPadding = androidx.compose.foundation.layout.PaddingValues(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		item { ScreenTitle("Modules", summary = summary) }
		item {
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				if (Capability.MODULE_INSTALL in data.capabilities) {
					FilledTonalButton(onClick = actions.onInstallFromFile) {
						Icon(AppIcons.Plus, null, Modifier.size(18.dp))
						Text("Install from file", Modifier.padding(start = Space.S2))
					}
				}
				OutlinedButton(onClick = actions.onBrowse) {
					Icon(AppIcons.Discover, null, Modifier.size(18.dp))
					Text("Browse online", Modifier.padding(start = Space.S2))
				}
			}
		}
		if (staleAge != null) item { StaleBanner(staleAge, onRefresh = actions.onRefresh) }
		if (data.modules.isEmpty()) {
			item {
				EmptyState(
					"No modules installed", "Install a module from a zip file.",
					actionLabel = if (Capability.MODULE_INSTALL in data.capabilities) "Install from file" else null,
					onAction = actions.onInstallFromFile
				)
			}
		}
		items(data.modules, key = { it.id }) { m ->
			ModuleRow(
				name = m.name,
				subtitle = listOf(m.version, m.author).filter { it.isNotBlank() }.joinToString(" · "),
				description = m.description,
				enabled = m.enabled,
				onEnabledChange = { actions.onToggle(m.id, it) },
				badges = m.badges(data.updates[m.id]),
				selected = m.id == selectedId,
				onClick = { onOpen(m.id) }
			)
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModuleDetail(
	module: Module,
	update: Update?,
	capabilities: Set<Capability>,
	console: List<String>,
	actions: ModulesActions,
	onBack: (() -> Unit)?
) {
	Column(
		Modifier.verticalScroll(rememberScrollState()).padding(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			if (onBack != null) IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") }
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(module.name, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
				Text(
					listOf(module.version, module.author).filter { it.isNotBlank() }.joinToString(" · "),
					style = MaterialTheme.typography.bodyMedium,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		}
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			StatusPill(if (module.enabled) StatusKind.Ok else StatusKind.Off, if (module.enabled) "On" else "Off")
			module.badges(update).forEach { StatusPill(it.kind, it.label) }
		}
		if (module.description.isNotBlank()) {
			Text(module.description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
		}
		SectionCard("Module") {
			Row(Modifier.fillMaxWidth().heightIn(min = Space.Target), verticalAlignment = Alignment.CenterVertically) {
				Text("Enabled", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
				Switch(checked = module.enabled, onCheckedChange = { actions.onToggle(module.id, it) })
			}
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				if (update != null) {
					Button(onClick = { actions.onUpdate(module.id) }) { Text("Update to ${update.latest}") }
				}
				if (module.hasAction && Capability.MODULE_ACTION in capabilities) {
					FilledTonalButton(onClick = { actions.onRunAction(module.id) }) {
						Icon(AppIcons.Play, null, Modifier.size(18.dp))
						Text("Run action", Modifier.padding(start = Space.S2))
					}
				}
				if (module.hasWebUi) {
					OutlinedButton(onClick = { actions.onOpenSettings(module.id) }) { Text("Settings") }
				}
			}
		}
		if (console.isNotEmpty()) {
			SectionCard("Last output") { ConsoleView(console, Modifier.heightIn(max = 180.dp)) }
		}
		if (module.pendingRemove) {
			OutlinedButton(onClick = { actions.onRemove(module.id, false) }, Modifier.fillMaxWidth()) { Text("Undo remove") }
		} else {
			HoldToConfirmButton("Remove module", onConfirmed = { actions.onRemove(module.id, true) }, hint = "Hold to remove at next boot")
		}
	}
}
