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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.EmptyState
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
		if (!ui.checking && ui.lastCheckedMillis > 0) {
			item { Text("Checked " + Format.ago(ui.nowMillis, ui.lastCheckedMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
		}
		if (ui.checking) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
		items(ui.flagged, key = { "flag:" + it.id }) { f ->
			Banner(f.name + " is on the blacklist" + if (f.reason.isNotBlank()) ": " + f.reason else "", kind = BannerKind.Blocked)
		}
		if (ui.failures > 0 && !ui.checking) item { Banner(if (ui.failures == 1) "1 update list could not be read" else "${ui.failures} update lists could not be read", kind = BannerKind.Caution) }
		if (ui.isEmpty && !ui.checking) {
			item { EmptyState("Up to date", icon = AppIcons.Check) }
		}
		if (ui.updates.isNotEmpty()) {
			item {
				GroupHeader("Updates", AppIcons.Download, ui.updates.size, "Update all", enabled = !ui.running && ui.updates.any { !it.blacklisted }, onClick = actions.onUpdateAll)
			}
			items(ui.updates, key = { "up:" + it.id }) { QueueItemRow(it, ui.running, actions, onOpen) }
		}
		if (ui.added.isNotEmpty()) {
			item {
				GroupHeader("Queued", Glyphs.Queue, ui.added.size, "Install all", enabled = !ui.running && ui.added.any { !it.blacklisted }, onClick = actions.onInstallAdded)
			}
			items(ui.added, key = { "add:" + it.id }) { QueueItemRow(it, ui.running, actions, onOpen) }
		}
		if (ui.muted.isNotEmpty()) {
			item { GroupHeader("Muted", Glyphs.Muted, ui.muted.size, null, enabled = false, onClick = {}) }
			items(ui.muted, key = { "mute:" + it.id }) { row ->
				TapCard(onClick = { onOpen(row.id) }) {
					Row(Modifier.heightIn(min = Space.Target).padding(start = Space.S4, top = Space.S2, bottom = Space.S2, end = Space.S2), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
						RowText(row, Modifier.weight(1f))
						ActionButton("Unmute", { actions.onIgnore(row.id, false) }, glyph = AppIcons.Check)
					}
				}
			}
		}
	}
}

/** One section header for every group: glyph, title and count, and an optional action. */
@Composable
private fun GroupHeader(title: String, glyph: ImageVector, count: Int, action: String?, enabled: Boolean, onClick: () -> Unit) {
	Row(Modifier.fillMaxWidth().heightIn(min = Space.Target).padding(top = Space.S2), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
		Icon(glyph, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		Text("$title $count", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground, maxLines = 1)
		if (action != null) ActionButton(action, onClick, glyph = glyph, enabled = enabled)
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
