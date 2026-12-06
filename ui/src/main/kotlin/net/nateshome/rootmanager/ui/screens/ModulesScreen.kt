package net.nateshome.rootmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import net.nateshome.rootmanager.ui.components.shortVersion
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
	if (pendingRemove) add(RowBadge(StatusKind.Bad, "Removed at next boot", AppIcons.Trash, glyphOnly = true))
	else if (pendingUpdate) add(RowBadge(StatusKind.Warn, "Updates at next boot", AppIcons.Refresh, glyphOnly = true))
	if (update != null) add(RowBadge(StatusKind.Info, shortVersion(update.latest), AppIcons.Download))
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
						EmptyState("Pick a module", "", Modifier.fillMaxWidth().padding(top = Space.S8))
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
	LazyColumn(
		Modifier.fillMaxWidth(),
		contentPadding = androidx.compose.foundation.layout.PaddingValues(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		item { ScreenTitle("Modules") }
		item {
			Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				if (Capability.MODULE_INSTALL in data.capabilities) {
					ListAction("Install", AppIcons.Plus, actions.onInstallFromFile, Modifier.weight(1f))
				}
				ListAction("Browse", AppIcons.Discover, actions.onBrowse, Modifier.weight(1f))
			}
		}
		if (staleAge != null) item { StaleBanner(staleAge, onRefresh = actions.onRefresh) }
		if (data.modules.isEmpty()) {
			item {
				EmptyState(
					"No modules", "Install one from a zip file.",
					actionLabel = if (Capability.MODULE_INSTALL in data.capabilities) "Install from file" else null,
					onAction = actions.onInstallFromFile
				)
			}
		}
		items(data.modules, key = { it.id }) { m ->
			ModuleRow(
				name = m.name,
				subtitle = shortVersion(m.version),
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
					listOf(shortVersion(module.version), module.author).filter { it.isNotBlank() }.joinToString(" · "),
					style = MaterialTheme.typography.bodyMedium,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		}
		val badges = module.badges(update)
		if (badges.isNotEmpty()) {
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				badges.forEach { StatusPill(it.kind, it.label, glyph = it.glyph ?: it.kind.glyph, labelVisible = !it.glyphOnly) }
			}
		}
		if (module.description.isNotBlank()) {
			Text(module.description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
		}
		SectionCard {
			Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
				Text("Enabled", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
				Switch(checked = module.enabled, onCheckedChange = { actions.onToggle(module.id, it) })
			}
			val hasButtons = update != null || (module.hasAction && Capability.MODULE_ACTION in capabilities) || module.hasWebUi
			if (hasButtons) {
				FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
					if (update != null) {
						Button(onClick = { actions.onUpdate(module.id) }, Modifier.heightIn(min = 52.dp)) {
							Icon(AppIcons.Download, null, Modifier.size(20.dp))
							Text("Update to ${shortVersion(update.latest)}", Modifier.padding(start = Space.S2))
						}
					}
					if (module.hasAction && Capability.MODULE_ACTION in capabilities) {
						FilledTonalButton(onClick = { actions.onRunAction(module.id) }, Modifier.heightIn(min = 52.dp)) {
							Icon(AppIcons.Play, null, Modifier.size(20.dp))
							Text("Run action", Modifier.padding(start = Space.S2))
						}
					}
					if (module.hasWebUi) {
						FilledTonalButton(onClick = { actions.onOpenSettings(module.id) }, Modifier.heightIn(min = 52.dp)) {
							Icon(AppIcons.Settings, null, Modifier.size(20.dp))
							Text("Settings", Modifier.padding(start = Space.S2))
						}
					}
				}
			}
		}
		if (console.isNotEmpty()) {
			SectionCard("Output") { ConsoleView(console, Modifier.heightIn(max = 180.dp)) }
		}
		if (module.pendingRemove) {
			OutlinedButton(onClick = { actions.onRemove(module.id, false) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Undo remove") }
		} else {
			HoldToConfirmButton("Remove module", onConfirmed = { actions.onRemove(module.id, true) })
		}
	}
}

/** One of the two list actions: tonal, glyph first, equal height with its neighbour. */
@Composable
private fun ListAction(label: String, glyph: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, modifier: Modifier) {
	FilledTonalButton(onClick = onClick, modifier.fillMaxHeight().heightIn(min = 52.dp)) {
		Icon(glyph, null, Modifier.size(20.dp))
		Text(label, Modifier.padding(start = Space.S2), textAlign = TextAlign.Center, maxLines = if (LocalDensity.current.fontScale > 1.3f) Int.MAX_VALUE else 1)
	}
}
