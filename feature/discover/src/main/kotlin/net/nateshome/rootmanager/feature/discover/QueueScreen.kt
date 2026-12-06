package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.shortVersion
import net.nateshome.rootmanager.ui.icons.AppIcons

/** MM-22..MM-26: modules with newer versions, update all, the hand-made queue, and muted modules. */
@Composable
internal fun QueueScreen(ui: QueueUi, actions: DiscoverActions, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
	LazyColumn(
		modifier.fillMaxWidth(),
		contentPadding = PaddingValues(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		item {
			ScreenTitle(
				"Updates",
				summary = when {
					ui.checking -> "Checking"
					ui.lastCheckedMillis > 0 -> "Checked " + Format.ago(ui.nowMillis, ui.lastCheckedMillis)
					else -> null
				},
				trailing = { GlyphButton(AppIcons.Refresh, "Check now", { actions.onRefresh(true) }, enabled = !ui.checking) }
			)
		}
		if (ui.checking) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
		items(ui.flagged, key = { "flag:" + it.id }) { f ->
			Banner(f.name + " is on the blacklist" + if (f.reason.isNotBlank()) ": " + f.reason else "", StatusKind.Bad)
		}
		if (ui.failures > 0 && !ui.checking) item { Banner("${ui.failures} update lists could not be read", StatusKind.Warn) }
		if (ui.isEmpty && !ui.checking) {
			item { EmptyState("Up to date", "No newer versions found.", icon = AppIcons.Check) }
		}
		if (ui.updates.isNotEmpty()) {
			item {
				GroupHeader("Updates", ui.updates.size, "Update all", AppIcons.Download, enabled = !ui.running && ui.updates.any { !it.blacklisted }, onClick = actions.onUpdateAll)
			}
			items(ui.updates, key = { "up:" + it.id }) { QueueItemRow(it, ui.running, actions, onOpen) }
		}
		if (ui.added.isNotEmpty()) {
			item {
				GroupHeader("Queued", ui.added.size, "Install all", Glyphs.Queue, enabled = !ui.running && ui.added.any { !it.blacklisted }, onClick = actions.onInstallAdded)
			}
			items(ui.added, key = { "add:" + it.id }) { QueueItemRow(it, ui.running, actions, onOpen) }
		}
		if (ui.muted.isNotEmpty()) {
			item { Text("Muted ${ui.muted.size}", Modifier.padding(top = Space.S3), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
			items(ui.muted, key = { "mute:" + it.id }) { row ->
				TapCard(onClick = { onOpen(row.id) }) {
					Row(Modifier.heightIn(min = Space.Target).padding(start = Space.S4, top = Space.S2, bottom = Space.S2, end = Space.S2), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
						RowText(row, Modifier.weight(1f))
						ActionButton("Unmute", AppIcons.Check, { actions.onIgnore(row.id, false) })
					}
				}
			}
		}
	}
}

@Composable
private fun GroupHeader(title: String, count: Int, action: String, glyph: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
	Row(Modifier.fillMaxWidth().padding(top = Space.S2), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
		Text("$title $count", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
		ActionButton(action, glyph, onClick, enabled = enabled, filled = true)
	}
}

@Composable
private fun RowText(row: QueueRow, modifier: Modifier) {
	Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S1)) {
		Text(row.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
		val from = shortVersion(row.installedVersion)
		val to = shortVersion(row.version.version)
		Text(
			(if (from.isBlank()) to else "$from → $to") + if (row.sourceName.isNotBlank()) " · " + row.sourceName else "",
			style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
		)
	}
}

@Composable
private fun QueueItemRow(row: QueueRow, running: Boolean, actions: DiscoverActions, onOpen: (String) -> Unit) {
	TapCard(onClick = { onOpen(row.id) }) {
		Column(Modifier.padding(start = Space.S4, top = Space.S2, bottom = Space.S3, end = Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			Row(Modifier.heightIn(min = Space.Target), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				RowText(row, Modifier.weight(1f))
				if (row.blacklisted) {
					StatusPill(StatusKind.Bad, "Blacklisted", glyph = AppIcons.Close, labelVisible = false)
				}
				if (row.kind == QueueKind.UPDATE) {
					GlyphButton(AppIcons.Download, "Update ${row.name}", { actions.onUpdateOne(row.id) }, enabled = !running && !row.blacklisted)
				} else {
					GlyphButton(AppIcons.Close, "Remove from queue", { actions.onQueueRemove(row.id) }, enabled = !running)
				}
			}
			when (val p = row.progress) {
				null, ItemProgress.Waiting -> {}
				is ItemProgress.Downloading ->
					if (p.total > 0) LinearProgressIndicator(progress = { (p.done.toFloat() / p.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(end = Space.S2))
					else LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = Space.S2))
				is ItemProgress.Done -> StatusPill(StatusKind.Ok, if (p.reused) "Ready, already downloaded" else "Ready", glyph = AppIcons.Check)
				is ItemProgress.Failed -> StatusPill(StatusKind.Bad, p.message, glyph = AppIcons.Close)
			}
		}
	}
}
