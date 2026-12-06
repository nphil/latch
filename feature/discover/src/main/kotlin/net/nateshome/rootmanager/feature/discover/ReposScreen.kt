package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.HoldToConfirmButton
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

/** MM-01..MM-05, MM-39: the repository list, add by address, suggestions, catalogue, and the blacklist switch. */
@Composable
internal fun ReposScreen(ui: ReposUi, actions: DiscoverActions, modifier: Modifier = Modifier) {
	var address by rememberSaveable { mutableStateOf("") }
	var asking by remember { mutableStateOf<Repo?>(null) }
	LazyColumn(
		modifier.fillMaxWidth(),
		contentPadding = PaddingValues(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		item {
			ScreenTitle("Repositories", summary = if (ui.repos.isEmpty()) null else "${ui.repos.count { it.repo.enabled }} of ${ui.repos.size} on")
		}
		item {
			AddRow(address, { address = it }, ui.adding) {
				actions.onAddRepo(address)
				address = ""
			}
		}
		if (ui.refreshing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
		if (ui.repos.isEmpty()) {
			item { EmptyState("No repositories", "Add an address, or pick a suggestion.", icon = Glyphs.Repo) }
		}
		items(ui.repos, key = { it.repo.url }) { state ->
			RepoCard(state, ui.nowMillis, actions, onDelete = { asking = state.repo })
		}
		if (ui.suggestions.isNotEmpty()) {
			item {
				SectionCard("Suggested") {
					Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
						ui.suggestions.forEach { s ->
							Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
								Column(Modifier.weight(1f)) {
									Text(s.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
									Text(Format.host(s.url), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
								}
								ActionButton("Add", AppIcons.Plus, { actions.onAddRepo(s.url) }, enabled = !ui.adding)
							}
						}
					}
				}
			}
		}
		item { CatalogueCard(ui.catalogue, actions) }
		item {
			SectionCard {
				Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
					Icon(AppIcons.Warning, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
					Text("Blacklist alerts", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
					Switch(ui.blacklistAlerts, actions.onBlacklistAlerts)
				}
			}
		}
	}
	asking?.let { repo ->
		AlertDialog(
			onDismissRequest = { asking = null },
			icon = { Icon(AppIcons.Trash, null) },
			title = { Text("Remove ${repo.title}?") },
			text = {
				Column(verticalArrangement = Arrangement.spacedBy(Space.S4)) {
					Text("Its modules disappear from the lists. Installed modules stay.")
					HoldToConfirmButton("Remove", { actions.onRemoveRepo(repo.url); asking = null }, Modifier.fillMaxWidth())
				}
			},
			confirmButton = {},
			dismissButton = { TextButton(onClick = { asking = null }, Modifier.heightIn(min = Space.Target)) { Text("Keep") } }
		)
	}
}

@Composable
private fun AddRow(value: String, onChange: (String) -> Unit, busy: Boolean, onAdd: () -> Unit) {
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
		OutlinedTextField(
			value, onChange, Modifier.weight(1f),
			label = { Text("Repository address") },
			placeholder = { Text("https://") },
			singleLine = true,
			leadingIcon = { Icon(Glyphs.Link, null, Modifier.size(20.dp)) },
			keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done)
		)
		ActionButton("Add", AppIcons.Plus, onAdd, enabled = value.isNotBlank() && !busy, filled = true)
	}
}

@Composable
private fun RepoCard(state: RepoState, nowMillis: Long, actions: DiscoverActions, onDelete: () -> Unit) {
	val repo = state.repo
	var menu by remember { mutableStateOf(false) }
	TapCard {
		Row(Modifier.padding(start = Space.Inset, top = Space.S2, bottom = Space.S2, end = Space.S2), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
			Picture(state.index?.cover, Glyphs.Repo)
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(repo.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(
					listOf(Format.host(repo.url), if (repo.moduleCount > 0) "${repo.moduleCount} modules" else "").filter { it.isNotBlank() }.joinToString(" · "),
					style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
				)
				when {
					state.loading -> StatusPill(StatusKind.Info, "Updating", glyph = AppIcons.Refresh)
					state.error != null && state.index == null -> StatusPill(StatusKind.Bad, "Failed", description = state.error)
					state.stale -> StatusPill(StatusKind.Warn, "Old copy, " + Format.ago(nowMillis, repo.fetchedAtMillis), glyph = AppIcons.Clock)
					repo.fetchedAtMillis > 0 -> StatusPill(StatusKind.Ok, Format.ago(nowMillis, repo.fetchedAtMillis), glyph = AppIcons.Clock)
				}
			}
			Switch(repo.enabled, { actions.onRepoEnabled(repo.url, it) })
			Box {
				GlyphButton(AppIcons.More, "Options", { menu = true })
				DropdownMenu(menu, { menu = false }) {
					DropdownMenuItem(text = { Text("Refresh") }, leadingIcon = { Icon(AppIcons.Refresh, null, Modifier.size(20.dp)) }, onClick = { menu = false; actions.onRefreshRepo(repo.url) })
					repo.website?.takeIf { it.isNotBlank() }?.let { link ->
						DropdownMenuItem(text = { Text("Website") }, leadingIcon = { Icon(AppIcons.OpenOut, null, Modifier.size(20.dp)) }, onClick = { menu = false; actions.onOpenUrl(link) })
					}
					repo.donate?.takeIf { it.isNotBlank() }?.let { link ->
						DropdownMenuItem(text = { Text("Donate") }, leadingIcon = { Icon(Glyphs.Star, null, Modifier.size(20.dp)) }, onClick = { menu = false; actions.onOpenUrl(link) })
					}
					repo.support?.takeIf { it.isNotBlank() }?.let { link ->
						DropdownMenuItem(text = { Text("Support") }, leadingIcon = { Icon(AppIcons.Info, null, Modifier.size(20.dp)) }, onClick = { menu = false; actions.onOpenUrl(link) })
					}
					DropdownMenuItem(text = { Text("Remove") }, leadingIcon = { Icon(AppIcons.Trash, null, Modifier.size(20.dp)) }, onClick = { menu = false; onDelete() })
				}
			}
		}
	}
}

@Composable
private fun CatalogueCard(state: CatalogueUi, actions: DiscoverActions) {
	SectionCard("Catalogue") {
		Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			when (state) {
				CatalogueUi.Closed -> ActionButton("Browse repository list", AppIcons.Discover, actions.onOpenCatalogue)
				CatalogueUi.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
				is CatalogueUi.Failed -> {
					Text(state.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
					ActionButton("Try again", AppIcons.Refresh, actions.onOpenCatalogue)
				}
				is CatalogueUi.Ready -> {
					if (state.repos.isEmpty()) Text("Nothing new to add.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
					state.repos.forEach { r ->
						Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
							Column(Modifier.weight(1f)) {
								Text(r.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
								Text(
									listOfNotNull(Format.host(r.url), r.modulesCount?.let { "$it modules" }).joinToString(" · "),
									style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
								)
							}
							ActionButton("Add", AppIcons.Plus, { actions.onAddRepo(r.url) })
						}
					}
					ActionButton("Close list", AppIcons.Close, actions.onCloseCatalogue)
				}
			}
		}
	}
}
