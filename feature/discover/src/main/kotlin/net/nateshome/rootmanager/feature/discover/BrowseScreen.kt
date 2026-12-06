@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package net.nateshome.rootmanager.feature.discover

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StaleBanner
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.shortVersion
import net.nateshome.rootmanager.ui.icons.AppIcons

/** Screen width from which the list and the module page sit side by side. */
internal val WIDE = 720.dp

/** MM-06..MM-11: browse and search across repositories; the module page is the detail pane. */
@Composable
internal fun BrowseScreen(
	ui: BrowseUi,
	page: ModulePageUi?,
	actions: DiscoverActions,
	onGoRepos: () -> Unit,
	modifier: Modifier = Modifier
) {
	BoxWithConstraints(modifier.fillMaxSize()) {
		val wide = maxWidth >= WIDE
		BackHandler(enabled = page != null && !wide) { actions.onOpen(null) }
		if (wide) {
			Row(Modifier.fillMaxSize()) {
				BrowseList(ui, actions, onGoRepos, Modifier.width(this@BoxWithConstraints.maxWidth * 0.42f).fillMaxHeight())
				Box(Modifier.weight(1f).fillMaxHeight()) {
					if (page == null) {
						EmptyState("Pick a module", "", Modifier.fillMaxWidth().padding(top = Space.S8), icon = AppIcons.Discover)
					} else {
						ModulePage(page, actions, onBack = null)
					}
				}
			}
		} else if (page != null) {
			ModulePage(page, actions, onBack = { actions.onOpen(null) })
		} else {
			BrowseList(ui, actions, onGoRepos, Modifier.fillMaxSize())
		}
	}
}

@Composable
private fun BrowseList(ui: BrowseUi, actions: DiscoverActions, onGoRepos: () -> Unit, modifier: Modifier = Modifier) {
	LazyColumn(modifier, contentPadding = PaddingValues(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
		item {
			ScreenTitle(
				"Browse",
				summary = if (ui.hasRepos) "${ui.entries.size} of ${ui.total}" else null,
				trailing = {
					Row {
						GlyphButton(AppIcons.Refresh, "Refresh", { actions.onRefresh(true) })
						ViewMenu(ui.prefs, actions)
					}
				}
			)
		}
		if (ui.refreshing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
		item { SearchField(ui.query, actions.onQuery) }
		if (ui.repoChoices.size > 1) item { RepoChips(ui, actions) }
		if (ui.staleAge != null) item { StaleBanner(ui.staleAge, onRefresh = { actions.onRefresh(true) }) }
		if (ui.failedRepos > 0 && !ui.refreshing) item { Banner(if (ui.failedRepos == 1) "1 repository could not be loaded" else "${ui.failedRepos} repositories could not be loaded", StatusKind.Warn) }
		if (!ui.hasRepos) {
			item {
				EmptyState("No repositories", "Add one to see its modules.", icon = Glyphs.Repo, actionLabel = "Add a repository", onAction = onGoRepos)
			}
		} else if (ui.entries.isEmpty() && !ui.refreshing) {
			item { EmptyState("Nothing found", if (ui.query.isBlank()) "These repositories list no modules." else "Try another word.", icon = AppIcons.Discover) }
		}
		items(ui.entries, key = { it.repoUrl + "|" + it.id }) { e ->
			DiscoverRow(e, ui.prefs, selected = e.id == ui.selectedId, onClick = { actions.onOpen(e.id) })
		}
	}
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
	OutlinedTextField(
		value, onChange, Modifier.fillMaxWidth(),
		placeholder = { Text("Search modules") },
		singleLine = true,
		leadingIcon = { Icon(AppIcons.Discover, null, Modifier.size(20.dp)) },
		trailingIcon = { if (value.isNotEmpty()) GlyphButton(AppIcons.Close, "Clear", { onChange("") }) }
	)
}

@Composable
private fun RepoChips(ui: BrowseUi, actions: DiscoverActions) {
	Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
		FilterChip(
			selected = ui.repoFilter == null, onClick = { actions.onRepoFilter(null) },
			label = { Text("All", maxLines = 1) }, leadingIcon = { Icon(Glyphs.Repo, null, Modifier.size(18.dp)) }
		)
		for (r in ui.repoChoices) {
			FilterChip(
				selected = ui.repoFilter == r.url, onClick = { actions.onRepoFilter(r.url) },
				label = { Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
			)
		}
	}
}

@Composable
private fun ViewMenu(prefs: ViewPrefs, actions: DiscoverActions) {
	var open by remember { mutableStateOf(false) }
	Box {
		GlyphButton(Glyphs.Sort, "Sort and view", { open = true })
		DropdownMenu(open, { open = false }) {
			@Composable
			fun entry(label: String, on: Boolean, change: (ViewPrefs) -> ViewPrefs) = DropdownMenuItem(
				text = { Text(label) },
				onClick = { actions.onView(change) },
				trailingIcon = { if (on) Icon(AppIcons.Check, null, Modifier.size(20.dp)) }
			)
			entry("Sort by name", prefs.sort == SortBy.NAME) { it.copy(sort = SortBy.NAME) }
			entry("Sort by updated", prefs.sort == SortBy.UPDATED) { it.copy(sort = SortBy.UPDATED) }
			entry("Sort by size", prefs.sort == SortBy.SIZE) { it.copy(sort = SortBy.SIZE) }
			entry("Reverse order", prefs.reverse) { it.copy(reverse = !it.reverse) }
			HorizontalDivider()
			entry("Installed first", Pin.INSTALLED in prefs.pins) { it.copy(pins = it.pins.toggle(Pin.INSTALLED)) }
			entry("Updates first", Pin.UPDATABLE in prefs.pins) { it.copy(pins = it.pins.toggle(Pin.UPDATABLE)) }
			entry("Needs root first", Pin.HAS_ROOT in prefs.pins) { it.copy(pins = it.pins.toggle(Pin.HAS_ROOT)) }
			HorizontalDivider()
			entry("Detailed rows", prefs.detailed) { it.copy(detailed = !it.detailed) }
			entry("Icons", prefs.showIcons) { it.copy(showIcons = !it.showIcons) }
			entry("Cover pictures", prefs.showCover) { it.copy(showCover = !it.showCover) }
			entry("License", prefs.showLicense) { it.copy(showLicense = !it.showLicense) }
			entry("Verified mark", prefs.showVerified) { it.copy(showVerified = !it.showVerified) }
		}
	}
}

private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

/** One module in a list: compact is a title and one line; detailed adds the description and facts (MM-07, MM-11). */
@Composable
internal fun DiscoverRow(entry: CatalogEntry, prefs: ViewPrefs, selected: Boolean, onClick: () -> Unit) {
	val m = entry.module
	val colors = MaterialTheme.colorScheme
	TapCard(selected = selected, onClick = onClick) {
		Column {
			val cover = m.cover
			if (prefs.detailed && prefs.showCover && cover != null && Urls.parse(cover, UrlPolicy.HTTPS_ONLY) != null) {
				Cover(cover)
			}
			Row(
				Modifier.heightIn(min = Space.Target).padding(Space.S4),
				horizontalArrangement = Arrangement.spacedBy(Space.S4),
				verticalAlignment = Alignment.CenterVertically
			) {
				Picture(m.icon, AppIcons.Modules, show = prefs.showIcons)
				Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
						Text(m.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
						if (prefs.showVerified && m.isVerified) Icon(Glyphs.Verified, "Verified", Modifier.size(18.dp), tint = colors.primary)
					}
					Text(
						listOf(shortVersion(m.latestVersion?.version ?: m.version), m.author).filter { it.isNotBlank() }.joinToString(" · "),
						style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
					)
					if (prefs.detailed && !m.description.isNullOrBlank()) {
						Text(m.description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
					}
					val facts = rowFacts(entry, prefs)
					if (facts.isNotEmpty()) {
						androidx.compose.foundation.layout.FlowRow(
							Modifier.fillMaxWidth().padding(top = Space.S1),
							horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)
						) {
							facts.forEach { StatusPill(it.kind, it.label, glyph = it.glyph ?: it.kind.glyph, labelVisible = !it.glyphOnly) }
						}
					}
				}
			}
		}
	}
}

private class Fact(val kind: StatusKind, val label: String, val glyph: androidx.compose.ui.graphics.vector.ImageVector? = null, val glyphOnly: Boolean = false)

private fun rowFacts(e: CatalogEntry, prefs: ViewPrefs): List<Fact> = buildList {
	if (e.blacklisted != null) add(Fact(StatusKind.Bad, "Blacklisted", AppIcons.Close, glyphOnly = true))
	if (e.hasUpdate) add(Fact(StatusKind.Info, "Update " + shortVersion(e.module.latestVersion?.version.orEmpty()), AppIcons.Download))
	else if (e.isInstalled) add(Fact(StatusKind.Ok, "Installed", AppIcons.Check, glyphOnly = true))
	if (e.module.antifeatures.isNotEmpty()) add(Fact(StatusKind.Warn, "${e.module.antifeatures.size} anti-features", AppIcons.Warning, glyphOnly = true))
	if (prefs.detailed) {
		if (prefs.showLicense && e.module.hasLicense) add(Fact(StatusKind.Off, e.module.license.orEmpty(), AppIcons.Info))
		e.module.sizeBytes?.takeIf { it > 0 }?.let { add(Fact(StatusKind.Off, Format.bytes(it), AppIcons.Download)) }
	}
}

@Composable
private fun Cover(url: String) {
	coil3.compose.AsyncImage(
		url, null,
		Modifier.fillMaxWidth().heightIn(max = 120.dp),
		contentScale = androidx.compose.ui.layout.ContentScale.Crop
	)
}
