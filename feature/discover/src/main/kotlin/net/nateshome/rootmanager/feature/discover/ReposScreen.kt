package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.shortVersion
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.NavRow
import net.nateshome.rootmanager.ui.components.ToggleRow
import net.nateshome.rootmanager.ui.components.HoldToConfirmButton
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.SelectableCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

/** MM-01..MM-05, MM-39: the repository list with the add field, suggestions, catalogue and blacklist switch; a repository's page is the detail pane. */
@Composable
internal fun ReposScreen(ui: ReposUi, actions: DiscoverActions, modifier: Modifier = Modifier) {
	val placeholder = PanePlaceholder("Pick a repository", Glyphs.Repo)
	PaneHost(
		selected = ui.selectedUrl, onSelect = actions.onSelectRepo, placeholder = placeholder,
		list = { open -> RepoList(ui, open, actions) },
		detail = { _, onBack ->
			val state = ui.selected
			if (state == null) Placeholder(placeholder) else RepoDetail(state, ui.nowMillis, actions, onBack)
		},
		modifier = modifier
	)
}

@Composable
private fun RepoList(ui: ReposUi, open: (String) -> Unit, actions: DiscoverActions) {
	var address by rememberSaveable { mutableStateOf("") }
	LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
		item {
			AddRow(address, { address = it }, ui.adding) {
				actions.onAddRepo(address)
				address = ""
			}
		}
		if (ui.refreshing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
		if (ui.repos.isEmpty()) {
			item { EmptyState("No repositories", icon = Glyphs.Repo) }
		}
		items(ui.repos, key = { it.repo.url }) { state ->
			RepoRow(state, ui.nowMillis, selected = state.repo.url == ui.selectedUrl, onClick = { open(state.repo.url) })
		}
		if (ui.suggestions.isNotEmpty()) {
			item {
				SectionCard("Suggested") {
					Column {
						ui.suggestions.forEach { AddableRow(it.name, Format.host(it.url), !ui.adding) { actions.onAddRepo(it.url) } }
					}
				}
			}
		}
		item { CatalogueCard(ui.catalogue, ui.adding, actions) }
		item {
			SectionCard {
				ToggleRow("Blacklist alerts", ui.blacklistAlerts, actions.onBlacklistAlerts, glyph = AppIcons.Warning)
			}
		}
	}
}

/** One repository's page: where it is, when it was read, on or off, refresh, remove, links, and its modules. */
@Composable
private fun RepoDetail(state: RepoState, nowMillis: Long, actions: DiscoverActions, onBack: (() -> Unit)?) {
	val repo = state.repo
	var asking by remember { mutableStateOf(false) }
	val modules = state.index?.modules.orEmpty()
	LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
		item { ScreenHeader("Repository", onBack = onBack, subtitle = repo.title) }
		item { RepoStatus(state, nowMillis) }
		item {
			SectionCard {
				Column {
					InfoRow("Address", repo.url)
					InfoRow("Modules", (if (modules.isEmpty()) repo.moduleCount else modules.size).toString())
					if (repo.fetchedAtMillis > 0) InfoRow("Refreshed", Format.ago(nowMillis, repo.fetchedAtMillis))
				}
				ToggleRow("Turn on", repo.enabled, { actions.onRepoEnabled(repo.url, it) }, glyph = AppIcons.Check)
			}
		}
		item {
			EqualButtonRow(
				{ m -> ActionButton("Refresh", { actions.onRefreshRepo(repo.url) }, m, glyph = AppIcons.Refresh, enabled = !state.loading) },
				{ m -> ActionButton("Remove", { asking = true }, m, ActionStyle.DangerTonal, AppIcons.Trash) }
			)
		}
		val links = listOfNotNull(
			repo.website?.takeIf { it.isNotBlank() }?.let { Triple(AppIcons.OpenOut, "Website", it) },
			repo.donate?.takeIf { it.isNotBlank() }?.let { Triple(Glyphs.Star, "Donate", it) },
			repo.support?.takeIf { it.isNotBlank() }?.let { Triple(AppIcons.Info, "Support", it) }
		)
		if (links.isNotEmpty()) {
			item { SectionCard { Column { links.forEach { (g, label, url) -> LinkRow(g, label, { actions.onOpenUrl(url) }) } } } }
		}
		if (modules.isNotEmpty()) {
			item { SectionCard("Modules") { Column { modules.forEach { m -> NavRow(m.name.ifBlank { m.id }, { actions.onOpen(m.id) }, value = shortVersion(m.latestVersion?.version ?: m.version)) } } } }
		}
	}
	if (asking) {
		AlertDialog(
			onDismissRequest = { asking = false },
			icon = { Icon(AppIcons.Trash, null) },
			title = { Text("Remove ${repo.title}?") },
			text = {
				Column(verticalArrangement = Arrangement.spacedBy(Space.S4)) {
					Text("Its modules disappear from the lists. Installed modules stay.")
					HoldToConfirmButton("Remove", { actions.onRemoveRepo(repo.url); asking = false }, Modifier.fillMaxWidth())
				}
			},
			confirmButton = {},
			dismissButton = { TextButton(onClick = { asking = false }, Modifier.heightIn(min = Space.Target)) { Text("Keep") } }
		)
	}
}

@Composable
private fun RepoStatus(state: RepoState, nowMillis: Long) {
	val repo = state.repo
	when {
		state.loading -> StatusPill(StatusKind.Info, "Updating", glyph = AppIcons.Refresh)
		state.error != null && state.index == null -> StatusPill(StatusKind.Bad, "Failed", description = state.error)
		state.stale -> StatusPill(StatusKind.Warn, "Old copy, " + Format.ago(nowMillis, repo.fetchedAtMillis), glyph = AppIcons.Clock)
		repo.fetchedAtMillis > 0 -> StatusPill(StatusKind.Ok, Format.ago(nowMillis, repo.fetchedAtMillis), glyph = AppIcons.Clock)
	}
}

@Composable
private fun AddRow(value: String, onChange: (String) -> Unit, busy: Boolean, onAdd: () -> Unit) {
	OutlinedTextField(
		value, onChange, Modifier.fillMaxWidth(),
		placeholder = { Text("https://") },
		singleLine = true,
		leadingIcon = { Icon(Glyphs.Link, null, Modifier.size(20.dp)) },
		trailingIcon = { GlyphButton(AppIcons.Plus, "Add repository", onAdd, enabled = value.isNotBlank() && !busy) },
		keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done)
	)
}

/** The one row for anything that can be added: name, address, and a plus. */
@Composable
private fun AddableRow(name: String, host: String, enabled: Boolean, onAdd: () -> Unit) {
	Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
		Column(Modifier.weight(1f)) {
			Text(name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text(host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
		GlyphButton(AppIcons.Plus, "Add $name", onAdd, enabled = enabled)
	}
}

@Composable
private fun RepoRow(state: RepoState, nowMillis: Long, selected: Boolean, onClick: () -> Unit) {
	val repo = state.repo
	SelectableCard(selected = selected, onClick = onClick) {
		Row(Modifier.padding(Space.S4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
			Picture(state.index?.cover, Glyphs.Repo)
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(repo.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(
					listOf(Format.host(repo.url), if (repo.moduleCount > 0) "${repo.moduleCount} modules" else "").filter { it.isNotBlank() }.joinToString(" · "),
					style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
				)
				RepoStatus(state, nowMillis)
			}
			if (!repo.enabled) Icon(Glyphs.Muted, "Off", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

@Composable
private fun CatalogueCard(state: CatalogueUi, adding: Boolean, actions: DiscoverActions) {
	SectionCard("Catalogue", trailing = if (state is CatalogueUi.Ready) ({ GlyphButton(AppIcons.Close, "Close list", actions.onCloseCatalogue) }) else null) {
		when (state) {
			CatalogueUi.Closed -> NavRow("Browse repository list", actions.onOpenCatalogue, glyph = AppIcons.Discover)
			CatalogueUi.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
			is CatalogueUi.Failed -> Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
				Text(state.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
				ActionButton("Try again", actions.onOpenCatalogue, glyph = AppIcons.Refresh)
			}
			is CatalogueUi.Ready -> Column {
				if (state.repos.isEmpty()) Text("Nothing new to add.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
				state.repos.forEach { r ->
					AddableRow(r.name, listOfNotNull(Format.host(r.url), r.modulesCount?.let { "$it modules" }).joinToString(" · "), !adding) { actions.onAddRepo(r.url) }
				}
			}
		}
	}
}
