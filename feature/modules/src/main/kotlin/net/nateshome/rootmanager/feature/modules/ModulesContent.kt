package net.nateshome.rootmanager.feature.modules

import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.ChipOption
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.FilterChipRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.ToggleRow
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
	/** A plain tap on a row; true when it was used to pick the row, false when the module should open. */
	val onTapRow: (String) -> Boolean = { false },
	val onSelectAll: () -> Unit = {},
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
	if (update != null) add(RowBadge(StatusKind.Info, "Update to ${shortVersion(update.latest)}", AppIcons.Download, glyphOnly = true))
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
			// Picking rows ends on Back and when the screen goes away.
			BackHandler(enabled = data.selecting, onBack = actions.onClearSelection)
			DisposableEffect(Unit) { onDispose { actions.onClearSelection() } }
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
							EmptyState("Pick a module", modifier = Modifier.fillMaxWidth().padding(top = Space.S8))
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
			if (data.selecting) SelectionBar(data, actions)
			else ScreenHeader("Modules", actions = { SortMenu(data, actions) })
		}
		if (data.rebootPending) item { Banner("Reboot to apply", kind = BannerKind.Caution, glyph = AppIcons.Power, actionLabel = "Reboot", onAction = actions.onReboot) }
		if (data.message != null) item { Banner(data.message, kind = BannerKind.Blocked, actionLabel = "Dismiss", onAction = actions.onDismissMessage) }
		if (console.jobs.isNotEmpty() && !console.open && console.running) item { Banner("Running", glyph = AppIcons.Play, actionLabel = "Open", onAction = actions.onOpenConsole) }
		if (!data.selecting && (data.canInstall || data.canBrowse)) item {
			EqualButtonRow(
				*listOfNotNull<@Composable (Modifier) -> Unit>(
					if (data.canInstall) ({ m -> ActionButton("Install", actions.onInstallFromFile, m, glyph = AppIcons.Plus) }) else null,
					if (data.canBrowse) ({ m -> ActionButton("Browse", actions.onBrowse, m, glyph = AppIcons.Discover) }) else null,
				).toTypedArray()
			)
		}
		if (!data.selecting) item { FilterRow(data, actions.onFilter) }
		if (data.visible.isEmpty()) {
			item {
				if (data.items.isEmpty()) {
					EmptyState(
						"No modules",
						actionLabel = if (data.canInstall) "Install from file" else null,
						onAction = actions.onInstallFromFile,
					)
				} else {
					EmptyState("Nothing here", icon = data.filter.glyph())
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
				checked = if (data.selecting) m.key in data.selection else null,
				onClick = { if (!actions.onTapRow(m.key)) onOpen(m.key) },
			)
		}
	}
}

/** Contextual bar while picking rows: close, how many, then turn on, turn off and select all. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(data: ModulesState, actions: ModulesActions) {
	val colors = MaterialTheme.colorScheme
	Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
		BoxWithConstraints {
			val labels = maxWidth >= 560.dp
			Row(
				Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Space.S2),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(Space.S1),
			) {
				IconButton(onClick = actions.onClearSelection) { Icon(AppIcons.Close, "Cancel selection") }
				Text("${data.selection.size} selected", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
				if (data.selection.size < data.visible.size) BarAction(AppIcons.SelectAll, "Select all", labels, actions.onSelectAll)
				BarAction(AppIcons.Check, "Turn on", labels) { actions.onBulkEnable(true) }
				BarAction(AppIcons.Power, "Turn off", labels) { actions.onBulkEnable(false) }
			}
		}
	}
}

/** Icon with a tooltip when tight; icon and word when there is room. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarAction(glyph: ImageVector, label: String, withLabel: Boolean, onClick: () -> Unit) {
	if (withLabel) {
		TextButton(onClick, contentPadding = PaddingValues(horizontal = Space.S3)) {
			Icon(glyph, null, Modifier.size(20.dp))
			Spacer(Modifier.width(Space.S2))
			Text(label)
		}
	} else {
		TooltipBox(
			positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
			tooltip = { PlainTooltip { Text(label) } },
			state = rememberTooltipState(),
		) {
			IconButton(onClick = onClick) { Icon(glyph, label) }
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
	FilterChipRow(
		filters.map { f ->
			val n = data.count(f)
			ChipOption(f.name, if (f == ModuleFilter.ALL || n == 0) f.label else "${f.label} $n", f.glyph())
		},
		setOf(data.filter.name),
		onToggle = { id -> onFilter(ModuleFilter.valueOf(id)) },
	)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModuleDetail(item: ModuleItem, data: ModulesState, actions: ModulesActions, onBack: (() -> Unit)?) {
	Column(
		Modifier.verticalScroll(rememberScrollState()).padding(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4),
	) {
		ScreenHeader(
			item.name, onBack = onBack,
			subtitle = listOfNotNull(shortVersion(item.version).ifBlank { null }, item.author.ifBlank { null }, if (item.kind == ModuleKind.XPOSED && item.name != item.id) item.id else null).joinToString(" · ").ifBlank { null },
		)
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
			ToggleRow("Enabled", item.enabled, { actions.onToggle(item, it) })
			val showUpdate = item.update != null && data.canUpdate
			val showAction = item.kind == ModuleKind.ROOT && item.hasAction && data.canRunAction
			val showWebUi = item.kind == ModuleKind.ROOT && item.hasWebUi && data.canOpenWebUi
			val showScope = item.kind == ModuleKind.XPOSED && data.canScope
			if (showUpdate || showAction || showWebUi || showScope) {
				val buttons = buildList<@Composable (Modifier) -> Unit> {
					if (showUpdate) add { m -> ActionButton("Update", { actions.onUpdate(item) }, m, ActionStyle.Primary, AppIcons.Download) }
					if (showAction) add { m -> ActionButton("Run", { actions.onRunAction(item) }, m, glyph = AppIcons.Play) }
					if (showWebUi) add { m -> ActionButton("Settings", { actions.onOpenWebUi(item) }, m, glyph = AppIcons.Settings) }
					if (showScope) add { m -> ActionButton(item.scopeCount?.let { "Scope $it" } ?: "Scope", { actions.onOpenScope(item) }, m, glyph = AppIcons.Hooks) }
				}
				EqualButtonRow(*buttons.toTypedArray())
			}
		}
		if (item.kind == ModuleKind.ROOT && Capability.MODULES in data.capabilities) {
			if (item.pendingRemove) {
				ActionButton("Undo remove", { actions.onRemove(item, false) }, Modifier.fillMaxWidth(), glyph = AppIcons.Refresh)
			} else {
				HoldToConfirmButton("Remove module", onConfirmed = { actions.onRemove(item, true) })
			}
		}
	}
}
