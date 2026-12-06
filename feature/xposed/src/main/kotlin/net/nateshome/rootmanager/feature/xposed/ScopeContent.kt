package net.nateshome.rootmanager.feature.xposed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

data class ScopeActions(
	val onBack: () -> Unit = {},
	val onQuery: (String) -> Unit = {},
	val onToggle: (ScopeEntry) -> Unit = {},
	val onHideSystem: (Boolean) -> Unit = {},
	val onHideGames: (Boolean) -> Unit = {},
	val onHideModules: (Boolean) -> Unit = {},
	val onRecommendedOnly: (Boolean) -> Unit = {},
	val onSort: (ScopeSort) -> Unit = {},
	val onReverse: () -> Unit = {},
	val onSelectVisible: () -> Unit = {},
	val onClearVisible: () -> Unit = {},
	val onUseRecommended: () -> Unit = {},
	val onApply: () -> Unit = {},
	val onDiscard: () -> Unit = {},
	val onAutoAdd: (Boolean) -> Unit = {},
	val onBackup: () -> Unit = {},
	val onRestore: () -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onDismissMessage: () -> Unit = {},
)

private fun ScopeSort.title() = when (this) {
	ScopeSort.RELEVANCE -> "Relevance"
	ScopeSort.NAME -> "Name"
	ScopeSort.PACKAGE -> "Package"
	ScopeSort.INSTALLED -> "Installed"
	ScopeSort.UPDATED -> "Updated"
}

/** The scope picker for one module. Stateless; see [ScopeViewModel]. */
@Composable
fun ScopeContent(
	state: Loadable<ScopeState>,
	actions: ScopeActions,
	modifier: Modifier = Modifier,
	icons: IconLoader = IconLoader { null },
) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { s, _ ->
		Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			Header(s, actions)
			SearchField(s.filters.query, actions.onQuery)
			Filters(s, actions)
			Toolbar(s, actions)
			s.autoAdd?.let { on ->
				Row(
					Modifier.fillMaxWidth().heightIn(min = Space.Target),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(Space.S3),
				) {
					Icon(AppIcons.Plus, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
					Text("Add new apps automatically", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
					Switch(checked = on, onCheckedChange = actions.onAutoAdd)
				}
			}
			s.message?.let { MessageBar(it, actions.onDismissMessage) }
			if (s.rows.isEmpty()) {
				EmptyState("No apps", "", Modifier.weight(1f), icon = AppIcons.Discover)
			} else {
				LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S4), contentPadding = PaddingValues(bottom = Space.S2)) {
					items(s.rows, key = { it.entry.target }) { row -> ScopeRowItem(row, icons) { actions.onToggle(row.entry) } }
				}
			}
			if (s.dirty) ApplyBar(s, actions)
		}
	}
}

@Composable
private fun Header(s: ScopeState, a: ScopeActions) {
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
		IconButton(onClick = a.onBack, Modifier.size(Space.Target)) { Icon(AppIcons.Back, "Back") }
		Column(Modifier.weight(1f)) {
			Text(s.moduleLabel, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text("${s.selectedCount} in scope", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		var menu by remember { mutableStateOf(false) }
		IconButton(onClick = { menu = true }, Modifier.size(Space.Target)) { Icon(AppIcons.More, "More") }
		DropdownMenu(menu, onDismissRequest = { menu = false }) {
			DropdownMenuItem(
				text = { Text("Back up scope") },
				leadingIcon = { Icon(AppIcons.Download, null) },
				onClick = { menu = false; a.onBackup() },
			)
			DropdownMenuItem(
				text = { Text("Restore scope") },
				leadingIcon = { Icon(AppIcons.OpenOut, null) },
				onClick = { menu = false; a.onRestore() },
			)
		}
	}
}

@Composable
private fun Filters(s: ScopeState, a: ScopeActions) {
	val f = s.filters
	// A locked or recommended-only list is exactly what the module asks for; the hide filters do not apply.
	val hideOff = s.locked || f.recommendedOnly
	Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
		if (s.hasRecommended) {
			FilterChip(
				selected = f.recommendedOnly || s.locked, onClick = { a.onRecommendedOnly(!f.recommendedOnly) }, enabled = !s.locked,
				label = { Text("Recommended") }, leadingIcon = { Icon(AppIcons.Check, null, Modifier.size(18.dp)) },
			)
		}
		FilterChip(f.hideSystem && !hideOff, { a.onHideSystem(!f.hideSystem) }, { Text("No system") }, enabled = !hideOff)
		FilterChip(f.hideGames && !hideOff, { a.onHideGames(!f.hideGames) }, { Text("No games") }, enabled = !hideOff)
		FilterChip(f.hideModules && !hideOff, { a.onHideModules(!f.hideModules) }, { Text("No modules") }, enabled = !hideOff)
	}
}

@Composable
private fun Toolbar(s: ScopeState, a: ScopeActions) {
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
		var menu by remember { mutableStateOf(false) }
		FilledTonalButton(onClick = { menu = true }, Modifier.heightIn(min = Space.Target)) {
			Text(s.filters.sort.title())
			Icon(AppIcons.ChevronDown, null, Modifier.padding(start = Space.S1).size(18.dp))
		}
		DropdownMenu(menu, onDismissRequest = { menu = false }) {
			ScopeSort.entries.forEach { sort ->
				DropdownMenuItem(
					text = { Text(sort.title()) },
					trailingIcon = { if (sort == s.filters.sort) Icon(AppIcons.Check, "Selected") },
					onClick = { menu = false; a.onSort(sort) },
				)
			}
			DropdownMenuItem(
				text = { Text("Reverse order") },
				trailingIcon = { if (s.filters.reverse) Icon(AppIcons.Check, "On") },
				onClick = { menu = false; a.onReverse() },
			)
		}
		Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
			if (s.hasRecommended && !s.locked) {
				FilledTonalIconButton(onClick = a.onUseRecommended, Modifier.size(Space.Target)) { Icon(AppIcons.Plus, "Use recommended scope") }
			}
			IconButton(onClick = a.onSelectVisible, Modifier.size(Space.Target)) { Icon(AppIcons.Check, "Select visible") }
			IconButton(onClick = a.onClearVisible, Modifier.size(Space.Target)) { Icon(AppIcons.Close, "Clear visible") }
		}
	}
}

@Composable
private fun ScopeRowItem(row: ScopeRow, icons: IconLoader, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(
		Modifier.fillMaxWidth(),
		shape = MaterialTheme.shapes.large,
		color = if (row.selected) colors.secondaryContainer else colors.surfaceContainer,
	) {
		Row(
			Modifier.clickable(role = Role.Checkbox, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = Space.S4, vertical = Space.S2),
			horizontalArrangement = Arrangement.spacedBy(Space.S4),
			verticalAlignment = Alignment.CenterVertically,
		) {
			AppAvatar(row.packageName, icons, glyph = if (row.isFramework) AppIcons.Hooks else AppIcons.Modules)
			Column(Modifier.weight(1f)) {
				Text(row.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(row.packageName, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
			if (row.recommended) StatusPill(StatusKind.Info, "Recommended", glyph = AppIcons.Check, labelVisible = false)
			Checkbox(checked = row.selected, onCheckedChange = null)
		}
	}
}

@Composable
private fun ApplyBar(s: ScopeState, a: ScopeActions) {
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalAlignment = Alignment.CenterVertically) {
		TextButton(onClick = a.onDiscard, Modifier.heightIn(min = 52.dp)) {
			Icon(AppIcons.Close, null, Modifier.size(20.dp))
			Text("Discard", Modifier.padding(start = Space.S2))
		}
		Button(onClick = a.onApply, Modifier.weight(1f).heightIn(min = 52.dp), enabled = !s.applying) {
			Icon(AppIcons.Check, null, Modifier.size(20.dp))
			Text("Apply  +${s.added}  \u2212${s.removed}", Modifier.padding(start = Space.S2))
		}
	}
}
