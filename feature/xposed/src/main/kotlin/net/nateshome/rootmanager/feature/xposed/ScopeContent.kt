package net.nateshome.rootmanager.feature.xposed

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.ChipOption
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.FilterChipRow
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.ToggleRow
import net.nateshome.rootmanager.ui.components.Tokens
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
	val onRemoveManager: () -> Unit = {},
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
			ScreenHeader("Apps", onBack = actions.onBack, subtitle = s.moduleLabel) { ScopeMenu(s, actions) }
			SearchField(s.filters.query, actions.onQuery)
			Filters(s, actions)
			s.autoAdd?.let { ToggleRow("Add new apps automatically", it, actions.onAutoAdd, glyph = AppIcons.Plus, caption = "New apps join this module's apps list") }
			s.message?.let { Banner(it, kind = BannerKind.Caution, actionLabel = "Dismiss", onAction = actions.onDismissMessage) }
			if (s.managerScoped.isNotEmpty()) {
				Banner(
					"This module hooks the root manager itself, so it could run with its root access",
					kind = BannerKind.Caution, actionLabel = "Remove", onAction = actions.onRemoveManager,
				)
			}
			ListHeader(s, actions)
			if (s.rows.isEmpty()) {
				EmptyState("No apps", modifier = Modifier.weight(1f), icon = AppIcons.Discover)
			} else {
				LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S4), contentPadding = PaddingValues(bottom = if (s.dirty) Tokens.PrimaryButtonHeight else Space.S4)) {
					items(s.rows, key = { it.entry.target }) { row -> ScopeRowItem(row, icons) { actions.onToggle(row.entry) } }
				}
			}
			if (s.dirty) ApplyBar(s, actions)
		}
	}
}

/** Sort, bulk actions and backup, all behind one overflow glyph. */
@Composable
private fun ScopeMenu(s: ScopeState, a: ScopeActions) {
	var open by remember { mutableStateOf(false) }
	Box {
		HeaderAction(AppIcons.More, "More") { open = true }
		DropdownMenu(open, onDismissRequest = { open = false }) {
			@Composable fun item(text: String, glyph: androidx.compose.ui.graphics.vector.ImageVector?, checked: Boolean = false, enabled: Boolean = true, run: () -> Unit) =
				DropdownMenuItem(
					text = { Text(text) },
					enabled = enabled,
					leadingIcon = glyph?.let { { Icon(it, null) } },
					trailingIcon = if (checked) ({ Icon(AppIcons.Check, "Selected") }) else null,
					onClick = { open = false; run() },
				)
			ScopeSort.entries.forEach { sort -> item(sort.title(), null, checked = sort == s.filters.sort) { a.onSort(sort) } }
			item("Reverse order", null, checked = s.filters.reverse) { a.onReverse() }
			HorizontalDivider()
			if (s.hasRecommended && !s.locked) item("Select suggested", AppIcons.Plus) { a.onUseRecommended() }
			HorizontalDivider()
			item("Back up apps list", AppIcons.Download) { a.onBackup() }
			item("Restore apps list", AppIcons.OpenOut) { a.onRestore() }
		}
	}
}

@Composable
private fun Filters(s: ScopeState, a: ScopeActions) {
	val f = s.filters
	// A locked or recommended-only list is exactly what the module asks for; the hide filters do not apply.
	val hideApplies = !s.locked && !f.recommendedOnly
	val options = buildList {
		if (s.hasRecommended) add(ChipOption("rec", "Suggested", AppIcons.Check))
		add(ChipOption("sys", "No system"))
		add(ChipOption("games", "No games"))
		add(ChipOption("mods", "No modules"))
	}.filter { hideApplies || it.id == "rec" }
	val on = buildSet {
		if (f.recommendedOnly || s.locked) add("rec")
		if (f.hideSystem) add("sys")
		if (f.hideGames) add("games")
		if (f.hideModules) add("mods")
	}
	FilterChipRow(options, on, {
		when (it) {
			"rec" -> if (!s.locked) a.onRecommendedOnly(!f.recommendedOnly)
			"sys" -> a.onHideSystem(!f.hideSystem)
			"games" -> a.onHideGames(!f.hideGames)
			"mods" -> a.onHideModules(!f.hideModules)
		}
	})
}

@Composable
private fun ScopeRowItem(row: ScopeRow, icons: IconLoader, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(
		Modifier.fillMaxWidth(),
		shape = MaterialTheme.shapes.large,
		color = if (row.selected) colors.primaryContainer else colors.surfaceContainer,
		border = if (row.selected) BorderStroke(2.dp, colors.primary) else null,
	) {
		Row(
			Modifier.clickable(role = Role.Checkbox, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = Space.S4, vertical = Space.S2),
			horizontalArrangement = Arrangement.spacedBy(Space.S4),
			verticalAlignment = Alignment.CenterVertically,
		) {
			AppAvatar(row.packageName, icons, glyph = if (row.isFramework) AppIcons.Hooks else AppIcons.Modules)
			Column(Modifier.weight(1f)) {
				Text(row.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(row.packageName, style = MaterialTheme.typography.labelMedium, color = if (row.selected) colors.onPrimaryContainer else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
			if (row.recommended) StatusPill(StatusKind.Info, "Suggested", glyph = AppIcons.Plus)
			Checkbox(checked = row.selected, onCheckedChange = null)
		}
	}
}

@Composable
private fun ApplyBar(s: ScopeState, a: ScopeActions) {
	EqualButtonRow(
		{ ActionButton("Discard", a.onDiscard, it, glyph = AppIcons.Close) },
		{ ActionButton("Apply ${s.added + s.removed} ${if (s.added + s.removed == 1) "change" else "changes"}", a.onApply, it, style = ActionStyle.Primary, glyph = AppIcons.Check, enabled = !s.applying) },
	)
}

/** "N selected" with Select all and Clear always in view (they act on the rows shown). */
@Composable
private fun ListHeader(s: ScopeState, a: ScopeActions) {
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
		Text("${s.selectedCount} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
		TextButton(onClick = a.onSelectVisible, Modifier.heightIn(min = Space.Target)) { Text("Select all") }
		TextButton(onClick = a.onClearVisible, Modifier.heightIn(min = Space.Target)) { Text("Clear") }
	}
}
