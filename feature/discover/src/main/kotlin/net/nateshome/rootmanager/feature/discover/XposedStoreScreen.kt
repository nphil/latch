@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package net.nateshome.rootmanager.feature.discover

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import net.nateshome.rootmanager.ui.components.ErrorState
import net.nateshome.rootmanager.ui.components.LoadingState
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

class XposedActions(
	val onQuery: (String) -> Unit = {},
	val onSort: (XSort) -> Unit = {},
	val onSelect: (String?) -> Unit = {},
	val onInstall: (String) -> Unit = {},
	val onReload: () -> Unit = {},
	val onOpenUrl: (String) -> Unit = {}
)

/** The public Xposed module catalogue: a list, and the module page beside it or on top. */
@Composable
internal fun XposedStoreScreen(ui: XposedStoreUi, actions: XposedActions, modifier: Modifier = Modifier) {
	BoxWithConstraints(modifier.fillMaxSize()) {
		val wide = maxWidth >= WIDE
		val selected = ui.selected
		BackHandler(enabled = selected != null && !wide) { actions.onSelect(null) }
		if (wide) {
			Row(Modifier.fillMaxSize()) {
				XList(ui, actions, Modifier.width(this@BoxWithConstraints.maxWidth * 0.42f).fillMaxHeight())
				Box(Modifier.weight(1f).fillMaxHeight()) {
					if (selected == null) EmptyState("Pick a module", "", Modifier.fillMaxWidth().padding(top = Space.S8), icon = AppIcons.Hooks)
					else XDetail(selected, ui.busy[selected.entry.name], actions, onBack = null)
				}
			}
		} else if (selected != null) {
			XDetail(selected, ui.busy[selected.entry.name], actions, onBack = { actions.onSelect(null) })
		} else {
			XList(ui, actions, Modifier.fillMaxSize())
		}
	}
}

@Composable
private fun XList(ui: XposedStoreUi, actions: XposedActions, modifier: Modifier) {
	var menu by remember { mutableStateOf(false) }
	LazyColumn(modifier, contentPadding = PaddingValues(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
		item {
			ScreenTitle(
				"Xposed modules",
				summary = if (ui.loaded) "${ui.rows.size} found" else null,
				trailing = {
					Row {
						GlyphButton(AppIcons.Refresh, "Reload", actions.onReload, enabled = !ui.loading)
						Box {
							GlyphButton(Glyphs.Sort, "Sort", { menu = true })
							DropdownMenu(menu, { menu = false }) {
								listOf(XSort.UPDATED to "Updated", XSort.NAME to "Name", XSort.STARS to "Stars").forEach { (s, label) ->
									DropdownMenuItem(
										text = { Text("Sort by $label") },
										onClick = { actions.onSort(s); menu = false },
										trailingIcon = { if (ui.sort == s) Icon(AppIcons.Check, null, Modifier.size(20.dp)) }
									)
								}
							}
						}
					}
				}
			)
		}
		if (ui.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
		item {
			OutlinedTextField(
				ui.query, actions.onQuery, Modifier.fillMaxWidth(),
				placeholder = { Text("Search modules") }, singleLine = true,
				leadingIcon = { Icon(AppIcons.Discover, null, Modifier.size(20.dp)) },
				trailingIcon = { if (ui.query.isNotEmpty()) GlyphButton(AppIcons.Close, "Clear", { actions.onQuery("") }) }
			)
		}
		if (ui.error != null && !ui.loaded) {
			item { ErrorState(ui.error, onRetry = actions.onReload) }
		} else if (!ui.loaded) {
			item { LoadingState("Loading the module list") }
		} else if (ui.rows.isEmpty()) {
			item { EmptyState("Nothing found", "Try another word.", icon = AppIcons.Discover) }
		}
		if (ui.error != null && ui.loaded) item { Banner(ui.error, StatusKind.Warn) }
		items(ui.rows, key = { it.entry.name }) { row ->
			val e = row.entry
			TapCard(selected = e.name == ui.selectedPackage, onClick = { actions.onSelect(e.name) }) {
				Row(Modifier.padding(Space.S4), horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically) {
					Picture(null, AppIcons.Hooks)
					Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
						Text(e.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
						Text(
							listOf(e.version, e.name).filter { it.isNotBlank() }.joinToString(" · "),
							style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
						)
						if (!e.summary.isNullOrBlank()) {
							Text(e.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
						}
					}
					if (row.installed) StatusPill(StatusKind.Ok, "Installed", glyph = AppIcons.Check, labelVisible = false)
				}
			}
		}
	}
}

@Composable
private fun XDetail(row: XRow, busy: XInstall?, actions: XposedActions, onBack: (() -> Unit)?) {
	val e = row.entry
	Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
			if (onBack != null) GlyphButton(AppIcons.Back, "Back", onBack)
			Picture(null, AppIcons.Hooks, size = 56.dp)
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(e.title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
				Text(e.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		if (row.installed) StatusPill(StatusKind.Ok, "Installed", glyph = AppIcons.Check)
		when (busy) {
			is XInstall.Downloading ->
				Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
					if (busy.total > 0) LinearProgressIndicator(progress = { (busy.done.toFloat() / busy.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
					else LinearProgressIndicator(Modifier.fillMaxWidth())
					Text("Downloading " + Format.bytes(busy.done), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			XInstall.Installing -> Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				LinearProgressIndicator(Modifier.fillMaxWidth())
				Text("Installing", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
			}
			XInstall.Done -> Banner("Installed. Enable it in the module list, then restart the apps it hooks.", StatusKind.Ok)
			is XInstall.Failed -> Banner(busy.message, StatusKind.Bad)
			null -> {}
		}
		val working = busy is XInstall.Downloading || busy == XInstall.Installing
		ActionButton(
			(if (row.installed) "Reinstall " else "Install ") + e.version, AppIcons.Download,
			{ actions.onInstall(e.name) }, enabled = !working, filled = true
		)
		if (!e.summary.isNullOrBlank()) {
			Text(e.summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
		}
		e.scope.orEmpty().takeIf { it.isNotEmpty() }?.let { scope ->
			SectionCard("Works on") {
				FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
					scope.forEach { AssistChip(onClick = {}, label = { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }) }
				}
			}
		}
		e.release?.descriptionHTML?.let { Html.toText(it) }?.takeIf { it.isNotBlank() }?.let { notes ->
			SectionCard("Release notes") {
				Text(notes.take(2000), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
			}
		}
		SectionCard("Info") {
			Column {
				InfoRow("Package", e.name)
				if (e.version.isNotBlank()) InfoRow("Version", e.version)
				e.apk?.size?.takeIf { it > 0 }?.let { InfoRow("Size", Format.bytes(it)) }
				e.stargazerCount?.let { InfoRow("Stars", it.toString()) }
				e.latestReleaseTime?.takeIf { it.isNotBlank() }?.let { InfoRow("Updated", it.take(10)) }
				LinkRow(Glyphs.Link, "Source page", { actions.onOpenUrl(e.sourcePage) })
				e.homepageUrl?.takeIf { it.isNotBlank() }?.let { LinkRow(AppIcons.OpenOut, "Homepage", { actions.onOpenUrl(it) }) }
			}
		}
	}
}
