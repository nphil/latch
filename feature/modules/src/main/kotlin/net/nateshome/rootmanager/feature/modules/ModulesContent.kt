package net.nateshome.rootmanager.feature.modules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.HoldToConfirmButton
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ModuleRow
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.shortVersion
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.status

/** Everything the screen can ask for. The destination wires these to the ViewModel. */
data class ModulesActions(
	val onFilter: (ModuleFilter) -> Unit = {},
	val onToggle: (ModuleItem, Boolean) -> Unit = { _, _ -> },
	val onRemove: (ModuleItem, Boolean) -> Unit = { _, _ -> },
	val onRunAction: (ModuleItem) -> Unit = {},
	val onUpdate: (ModuleItem) -> Unit = {},
	val onOpenWebUi: (ModuleItem) -> Unit = {},
	val onOpenScope: (ModuleItem) -> Unit = {},
	val onInstallFromFile: () -> Unit = {},
	val onBrowse: () -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onReboot: () -> Unit = {},
	val onDismissMessage: () -> Unit = {},
	val onOpenConsole: () -> Unit = {},
	val onCloseConsole: () -> Unit = {},
	val onSelectJob: (Int) -> Unit = {},
	val onSaveLog: () -> Unit = {},
	val onSort: (ModuleSort) -> Unit = {},
	val onReverse: () -> Unit = {},
	val onPinUpdates: (Boolean) -> Unit = {},
	val onPinEnabled: (Boolean) -> Unit = {},
	val onToggleSelect: (String) -> Unit = {},
	val onClearSelection: () -> Unit = {},
	val onBulkEnable: (Boolean) -> Unit = {},
)

private fun ModuleFilter.glyph(): ImageVector = when (this) {
	ModuleFilter.ALL -> AppIcons.Modules
	ModuleFilter.ROOT -> AppIcons.Root
	ModuleFilter.XPOSED -> AppIcons.Hooks
	ModuleFilter.UPDATES -> AppIcons.Download
	ModuleFilter.DISABLED -> AppIcons.Dash
}

private fun ModuleItem.badges(): List<RowBadge> = buildList {
	if (kind == ModuleKind.XPOSED) add(RowBadge(StatusKind.Info, "Xposed", AppIcons.Hooks, glyphOnly = true))
	if (pendingRemove) add(RowBadge(StatusKind.Bad, "Removed at next boot", AppIcons.Trash, glyphOnly = true))
	else if (pendingUpdate) add(RowBadge(StatusKind.Warn, "Updates at next boot", AppIcons.Refresh, glyphOnly = true))
	if (update != null) add(RowBadge(StatusKind.Info, shortVersion(update.latest), AppIcons.Download))
}

/**
 * Modules: one list for root and Xposed modules, a detail pane, and the console on top while one is open.
 * Stateless; [ModulesDestinations] feeds it from a [ModulesViewModel]. [initialSelectedKey] opens a detail first.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun ModulesContent(
	state: Loadable<ModulesState>,
	console: ConsoleState,
	modifier: Modifier = Modifier,
	actions: ModulesActions = ModulesActions(),
	initialSelectedKey: String? = null,
) {
	Box(modifier) {
		LoadableContent(state, Modifier, onRetry = actions.onRefresh) { data, _ ->
			val scope = rememberCoroutineScope()
			val navigator = rememberListDetailPaneScaffoldNavigator<String>(
				initialDestinationHistory = listOfNotNull(
					ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.List),
					initialSelectedKey?.let { ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.Detail, it) },
				),
			)
			val selectedKey = navigator.currentDestination?.takeIf { it.pane == ListDetailPaneScaffoldRole.Detail }?.contentKey
			NavigableListDetailPaneScaffold(
				navigator = navigator,
				listPane = {
					AnimatedPane {
						ModuleList(data, console, selectedKey, actions) { key ->
							scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, key) }
						}
					}
				},
				detailPane = {
					AnimatedPane {
						val item = data.items.firstOrNull { it.key == selectedKey }
						if (item == null) {
							EmptyState("Pick a module", "", Modifier.fillMaxWidth().padding(top = Space.S8))
						} else {
							val twoPane = navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] != PaneAdaptedValue.Hidden
							ModuleDetail(
								item, data, actions,
								onBack = if (twoPane) null else ({ scope.launch { navigator.navigateBack() }; Unit }),
							)
						}
					}
				},
			)
		}
		if (console.open && console.jobs.isNotEmpty()) {
			val pending = (state as? Loadable.Ready)?.value?.rebootPending == true
			ConsoleScreen(
				console, pending,
				onClose = actions.onCloseConsole, onSelectJob = actions.onSelectJob,
				onSaveLog = actions.onSaveLog, onReboot = actions.onReboot,
			)
		}
	}
}

@Composable
private fun ModuleList(
	data: ModulesState,
	console: ConsoleState,
	selectedKey: String?,
	actions: ModulesActions,
	onOpen: (String) -> Unit,
) {
	LazyColumn(
		Modifier.fillMaxWidth(),
		contentPadding = PaddingValues(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4),
	) {
		item {
			if (data.selecting) SelectionBar(data.selection.size, actions)
			else ScreenTitle("Modules", trailing = { SortMenu(data, actions) })
		}
		if (data.rebootPending) item { RebootBanner(actions.onReboot) }
		if (data.message != null) item { MessageBanner(data.message, actions.onDismissMessage) }
		if (console.jobs.isNotEmpty() && !console.open && console.running) item { RunningChip(actions.onOpenConsole) }
		if (data.canInstall || data.canBrowse) item {
			Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				if (data.canInstall) ListAction("Install", AppIcons.Plus, actions.onInstallFromFile, Modifier.weight(1f))
				if (data.canBrowse) ListAction("Browse", AppIcons.Discover, actions.onBrowse, Modifier.weight(1f))
			}
		}
		item { FilterRow(data, actions.onFilter) }
		if (data.visible.isEmpty()) {
			item {
				if (data.items.isEmpty()) {
					EmptyState(
						"No modules", "Install one from a zip file.",
						actionLabel = if (data.canInstall) "Install from file" else null,
						onAction = actions.onInstallFromFile,
					)
				} else {
					EmptyState("Nothing here", "", icon = data.filter.glyph())
				}
			}
		}
		items(data.visible, key = { it.key }) { m ->
			ModuleRow(
				name = m.name,
				subtitle = shortVersion(m.version),
				description = m.description,
				enabled = m.enabled,
				onEnabledChange = { actions.onToggle(m, it) },
				badges = m.badges(),
				modifier = Modifier.longPress { actions.onToggleSelect(m.key) },
				selected = if (data.selecting) m.key in data.selection else m.key == selectedKey,
				onClick = { if (data.selecting) actions.onToggleSelect(m.key) else onOpen(m.key) },
			)
		}
	}
}

/** Long press that wins over the row's own click: watched first, and the release is swallowed. */
private fun Modifier.longPress(onLong: () -> Unit): Modifier = composed {
	val timeout = LocalViewConfiguration.current.longPressTimeoutMillis
	pointerInput(timeout) {
		awaitEachGesture {
			awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
			val up = withTimeoutOrNull(timeout) { waitForUpOrCancellation(PointerEventPass.Initial) }
			if (up == null) {
				onLong()
				waitForUpOrCancellation(PointerEventPass.Initial)?.consume()
			}
		}
	}
}

@Composable
private fun SelectionBar(count: Int, actions: ModulesActions) {
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
		IconButton(onClick = actions.onClearSelection) { Icon(AppIcons.Close, "Cancel selection") }
		Text("$count", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
		FilledTonalButton(onClick = { actions.onBulkEnable(true) }, Modifier.heightIn(min = 52.dp)) {
			Icon(AppIcons.Check, null, Modifier.size(20.dp))
			Text("Enable", Modifier.padding(start = Space.S2), maxLines = 1)
		}
		FilledTonalButton(onClick = { actions.onBulkEnable(false) }, Modifier.heightIn(min = 52.dp)) {
			Icon(AppIcons.Dash, null, Modifier.size(20.dp))
			Text("Disable", Modifier.padding(start = Space.S2), maxLines = 1)
		}
	}
}

@Composable
private fun SortMenu(data: ModulesState, actions: ModulesActions) {
	var open by remember { mutableStateOf(false) }
	Box {
		IconButton(onClick = { open = true }) { Icon(AppIcons.More, "Sort and pin") }
		DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
			@Composable
			fun entry(label: String, on: Boolean, click: () -> Unit) = DropdownMenuItem(
				text = { Text(label) },
				onClick = click,
				trailingIcon = { if (on) Icon(AppIcons.Check, null, Modifier.size(20.dp)) },
			)
			ModuleSort.entries.forEach { entry("Sort by ${it.label}", data.sort == it) { actions.onSort(it) } }
			entry("Reverse", data.reverse) { actions.onReverse() }
			entry("Updates first", data.pinUpdates) { actions.onPinUpdates(!data.pinUpdates) }
			entry("Enabled first", data.pinEnabled) { actions.onPinEnabled(!data.pinEnabled) }
		}
	}
}

@Composable
private fun FilterRow(data: ModulesState, onFilter: (ModuleFilter) -> Unit) {
	val filters = ModuleFilter.entries.filter { data.hasFramework || it == ModuleFilter.ALL || it == ModuleFilter.UPDATES || it == ModuleFilter.DISABLED }
	Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
		for (f in filters) {
			val n = data.count(f)
			FilterChip(
				selected = f == data.filter,
				onClick = { onFilter(f) },
				label = { Text(if (f == ModuleFilter.ALL || n == 0) f.label else "${f.label} $n", maxLines = 1) },
				leadingIcon = { Icon(f.glyph(), null, Modifier.size(18.dp)) },
			)
		}
	}
}

@Composable
private fun RebootBanner(onReboot: () -> Unit) {
	Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.status.warn.copy(alpha = 0.16f)) {
		Row(
			Modifier.padding(start = Space.Inset, end = Space.S2).heightIn(min = 56.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3),
		) {
			Icon(AppIcons.Warning, null, Modifier.size(20.dp), tint = MaterialTheme.status.warn)
			Text("Reboot to apply", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
			FilledTonalButton(onClick = onReboot, Modifier.heightIn(min = 48.dp)) {
				Icon(AppIcons.Power, null, Modifier.size(20.dp))
				Text("Reboot", Modifier.padding(start = Space.S2), maxLines = 1)
			}
		}
	}
}

@Composable
private fun MessageBanner(message: String, onDismiss: () -> Unit) {
	Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.status.bad.copy(alpha = 0.16f)) {
		Row(
			Modifier.padding(start = Space.Inset, end = Space.S1).heightIn(min = 56.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3),
		) {
			Icon(AppIcons.Close, null, Modifier.size(20.dp), tint = MaterialTheme.status.bad)
			Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
			IconButton(onClick = onDismiss) { Icon(AppIcons.Close, "Dismiss") }
		}
	}
}

@Composable
private fun RunningChip(onOpen: () -> Unit) {
	Surface(Modifier.fillMaxWidth().clickable(onClick = onOpen), shape = MaterialTheme.shapes.large, color = MaterialTheme.status.info.copy(alpha = 0.16f)) {
		Row(
			Modifier.padding(horizontal = Space.Inset).heightIn(min = 52.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3),
		) {
			Icon(AppIcons.Play, null, Modifier.size(20.dp), tint = MaterialTheme.status.info)
			Text("Running", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
			Icon(AppIcons.ChevronRight, "Open console")
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModuleDetail(item: ModuleItem, data: ModulesState, actions: ModulesActions, onBack: (() -> Unit)?) {
	Column(
		Modifier.verticalScroll(rememberScrollState()).padding(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4),
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			if (onBack != null) IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back") }
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(item.name, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
				Text(
					listOf(shortVersion(item.version), item.author).filter { it.isNotBlank() }.joinToString(" · "),
					style = MaterialTheme.typography.bodyMedium,
					color = MaterialTheme.colorScheme.onSurfaceVariant,
				)
			}
		}
		val badges = item.badges()
		if (badges.isNotEmpty()) {
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				badges.forEach { StatusPill(it.kind, it.label, glyph = it.glyph ?: it.kind.glyph, labelVisible = !it.glyphOnly) }
			}
		}
		if (item.description.isNotBlank()) {
			Text(item.description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
		}
		SectionCard {
			Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
				Text("Enabled", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
				Switch(checked = item.enabled, onCheckedChange = { actions.onToggle(item, it) })
			}
			val showUpdate = item.update != null && data.canUpdate
			val showAction = item.kind == ModuleKind.ROOT && item.hasAction && data.canRunAction
			val showWebUi = item.kind == ModuleKind.ROOT && item.hasWebUi && data.canOpenWebUi
			val showScope = item.kind == ModuleKind.XPOSED && data.canScope
			if (showUpdate || showAction || showWebUi || showScope) {
				FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
					if (showUpdate) {
						Button(onClick = { actions.onUpdate(item) }, Modifier.heightIn(min = 52.dp)) {
							Icon(AppIcons.Download, null, Modifier.size(20.dp))
							Text("Update to ${shortVersion(item.update!!.latest)}", Modifier.padding(start = Space.S2))
						}
					}
					if (showAction) {
						FilledTonalButton(onClick = { actions.onRunAction(item) }, Modifier.heightIn(min = 52.dp)) {
							Icon(AppIcons.Play, null, Modifier.size(20.dp))
							Text("Run action", Modifier.padding(start = Space.S2))
						}
					}
					if (showWebUi) {
						FilledTonalButton(onClick = { actions.onOpenWebUi(item) }, Modifier.heightIn(min = 52.dp)) {
							Icon(AppIcons.Settings, null, Modifier.size(20.dp))
							Text("Settings", Modifier.padding(start = Space.S2))
						}
					}
					if (showScope) {
						FilledTonalButton(onClick = { actions.onOpenScope(item) }, Modifier.heightIn(min = 52.dp)) {
							Icon(AppIcons.Hooks, null, Modifier.size(20.dp))
							Text("Scope", Modifier.padding(start = Space.S2))
						}
					}
				}
			}
		}
		if (item.kind == ModuleKind.ROOT && Capability.MODULES in data.capabilities) {
			if (item.pendingRemove) {
				OutlinedButton(onClick = { actions.onRemove(item, false) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Undo remove") }
			} else {
				HoldToConfirmButton("Remove module", onConfirmed = { actions.onRemove(item, true) })
			}
		}
	}
}

/** One of the two list actions: tonal, glyph first, equal height with its neighbour. */
@Composable
private fun ListAction(label: String, glyph: ImageVector, onClick: () -> Unit, modifier: Modifier) {
	FilledTonalButton(onClick = onClick, modifier.fillMaxHeight().heightIn(min = 52.dp)) {
		Icon(glyph, null, Modifier.size(20.dp))
		Text(label, Modifier.padding(start = Space.S2), textAlign = TextAlign.Center, maxLines = if (LocalDensity.current.fontScale > 1.3f) Int.MAX_VALUE else 1)
	}
}
