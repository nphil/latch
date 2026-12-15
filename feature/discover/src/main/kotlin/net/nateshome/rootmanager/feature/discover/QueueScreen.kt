package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.NavRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.SelectableCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.shortVersion
import net.nateshome.rootmanager.ui.icons.AppIcons

/** MM-22..MM-26: modules with newer versions, update all, the hand-made queue, and muted modules; the picked one opens beside it. */
@Composable
internal fun QueueScreen(ui: QueueUi, actions: DiscoverActions, modifier: Modifier = Modifier) {
	val placeholder = PanePlaceholder("Pick an update", AppIcons.Download)
	PaneHost(
		selected = ui.selectedId, onSelect = actions.onSelectUpdate, placeholder = placeholder,
		list = { open -> QueueList(ui, open, actions) },
		detail = { _, onBack ->
			val row = ui.selected
			if (row == null) Placeholder(placeholder) else UpdateDetail(row, ui, actions, onBack)
		},
		modifier = modifier
	)
}

@Composable
private fun QueueList(ui: QueueUi, open: (String) -> Unit, actions: DiscoverActions) {
	LazyColumn(
		Modifier.fillMaxSize(),
		contentPadding = PaddingValues(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		if (ui.checking) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
		item {
			Row(Modifier.fillMaxWidth().heightIn(min = Space.Target), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				Text(
					if (ui.lastCheckedMillis > 0) "Checked " + Format.ago(ui.nowMillis, ui.lastCheckedMillis) else "Not checked yet",
					Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
				)
				ActionButton("Refresh", { actions.onRefresh(true) }, glyph = AppIcons.Refresh, enabled = !ui.checking)
			}
		}
		// One status row: blacklisted installed modules first, then lists that could not be read.
		val notes = listOfNotNull(
			ui.flagged.takeIf { it.isNotEmpty() }?.let { f ->
				if (f.size == 1) f[0].name + " is on the blacklist" + if (f[0].reason.isNotBlank()) ": " + f[0].reason else ""
				else "${f.size} installed modules are on the blacklist"
			},
			ui.failures.takeIf { it > 0 && !ui.checking }?.let { if (it == 1) "1 list could not be read" else "$it lists could not be read" }
		)
		if (notes.isNotEmpty()) {
			item { Banner(notes.joinToString("\n"), kind = if (ui.flagged.isNotEmpty()) BannerKind.Blocked else BannerKind.Caution) }
		}
		if (ui.rebootPending.isNotEmpty()) {
			item {
				val names = ui.rebootPending
				Banner(
					"Reboot to apply: " + if (names.size <= 3) names.joinToString(", ") else "${names.size} updated modules",
					kind = BannerKind.Caution, glyph = AppIcons.Power
				)
			}
		}
		if (ui.isEmpty && !ui.checking) {
			item { EmptyState("Up to date", icon = AppIcons.Check) }
		}
		if (ui.updates.isNotEmpty()) {
			item {
				GroupHeader("Ready", AppIcons.Download, ui.updates.size, "Update all", enabled = !ui.running && ui.updates.any { !it.blacklisted }, onClick = actions.onUpdateAll)
			}
			items(ui.updates, key = { "up:" + it.id }) { QueueItemRow(it, ui.running, it.id == ui.selectedId, actions, open) }
		}
		if (ui.approvals.isNotEmpty()) {
			item { GroupHeader("Source needs approval", AppIcons.Warning, ui.approvals.size, null, enabled = false, onClick = {}) }
			items(ui.approvals, key = { "appr:" + it.id }) { row ->
				SelectableCard(selected = row.id == ui.selectedId, onClick = { open(row.id) }) {
					Row(Modifier.heightIn(min = Space.Target).padding(start = Space.S4, top = Space.S2, bottom = Space.S2, end = Space.S2), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
						RowText(row, Modifier.weight(1f))
						ActionButton("Trust ${row.sourceName}", { actions.onApproveSource(row.id) }, glyph = AppIcons.Check)
					}
				}
			}
		}
		if (ui.added.isNotEmpty()) {
			item {
				GroupHeader("Queued", Glyphs.Queue, ui.added.size, "Install all", enabled = !ui.running && ui.added.any { !it.blacklisted }, onClick = actions.onInstallAdded)
			}
			items(ui.added, key = { "add:" + it.id }) { QueueItemRow(it, ui.running, it.id == ui.selectedId, actions, open) }
		}
		if (ui.muted.isNotEmpty()) {
			item { GroupHeader("Muted", Glyphs.Muted, ui.muted.size, null, enabled = false, onClick = {}) }
			items(ui.muted, key = { "mute:" + it.id }) { row ->
				SelectableCard(selected = row.id == ui.selectedId, onClick = { open(row.id) }) {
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
private fun QueueItemRow(row: QueueRow, running: Boolean, selected: Boolean, actions: DiscoverActions, onOpen: (String) -> Unit) {
	SelectableCard(selected = selected, onClick = { onOpen(row.id) }) {
		Column(Modifier.padding(start = Space.S4, top = Space.S2, bottom = Space.S3, end = Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			Row(Modifier.heightIn(min = Space.Target), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				RowText(row, Modifier.weight(1f))
				if (row.blacklisted) {
					StatusPill(StatusKind.Bad, "Blacklisted", glyph = AppIcons.Close, labelVisible = false, compact = true)
				}
				if (row.kind == QueueKind.UPDATE) {
					when (row.progress) {
						is ItemProgress.NeedsConfirm -> GlyphButton(AppIcons.Check, "Confirm and install ${row.name}", { actions.onConfirmDigest(row.id) }, enabled = !running && !row.blacklisted)
						is ItemProgress.Failed -> GlyphButton(AppIcons.Refresh, "Try again ${row.name}", { actions.onUpdateOne(row.id) }, enabled = !running && !row.blacklisted)
						else -> GlyphButton(AppIcons.Download, "Update ${row.name}", { actions.onUpdateOne(row.id) }, enabled = !running && !row.blacklisted)
					}
				} else {
					GlyphButton(AppIcons.Close, "Remove from queue", { actions.onQueueRemove(row.id) }, enabled = !running)
				}
			}
			ItemProgressView(row.progress, Modifier.padding(end = Space.S2))
		}
	}
}

@Composable
private fun ItemProgressView(progress: ItemProgress?, modifier: Modifier = Modifier) {
	when (val p = progress) {
		null, ItemProgress.Waiting -> {}
		is ItemProgress.Downloading ->
			if (p.total > 0) LinearProgressIndicator(progress = { (p.done.toFloat() / p.total).coerceIn(0f, 1f) }, modifier.fillMaxWidth())
			else LinearProgressIndicator(modifier.fillMaxWidth())
		is ItemProgress.Done -> StatusPill(StatusKind.Ok, if (p.reused) "Ready, already downloaded" else "Ready", glyph = AppIcons.Check, modifier = modifier, compact = true)
		ItemProgress.Installing -> Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S1)) {
			LinearProgressIndicator(Modifier.fillMaxWidth())
			Text("Installing in the Modules console", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		is ItemProgress.Failed -> StatusPill(StatusKind.Bad, p.message, glyph = AppIcons.Close, modifier = modifier, compact = true)
		is ItemProgress.NeedsConfirm -> Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S1)) {
			StatusPill(StatusKind.Warn, NO_DIGEST, glyph = AppIcons.Warning, compact = true)
			Text("SHA-256 ${p.sha256}", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

/** The picked update: what changes, the one button for it, and that version's changelog. */
@Composable
private fun UpdateDetail(row: QueueRow, ui: QueueUi, actions: DiscoverActions, onBack: (() -> Unit)?) {
	val from = shortVersion(row.installedVersion)
	val to = shortVersion(row.version.version)
	val muted = ui.muted.any { it.id == row.id }
	Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
		ScreenHeader(row.name, onBack = onBack, subtitle = (if (from.isBlank()) to else "$from → $to") + if (row.sourceName.isNotBlank()) " · " + row.sourceName else "")
		if (row.blacklisted) Banner("On the blacklist: install is off.", kind = BannerKind.Blocked)
		ItemProgressView(row.progress)
		if (row.needsApproval) {
			Banner(
				"${row.sourceName} offers this, but this module was not installed from it. Update only if you trust that repository's publisher.",
				kind = BannerKind.Caution
			)
		}
		when {
			row.needsApproval -> ActionButton("Trust ${row.sourceName} for updates", { actions.onApproveSource(row.id) }, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Check)
			muted -> ActionButton("Unmute", { actions.onIgnore(row.id, false) }, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Check)
			row.kind == QueueKind.UPDATE && row.progress is ItemProgress.NeedsConfirm ->
				ActionButton("Confirm and install", { actions.onConfirmDigest(row.id) }, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Check, enabled = !ui.running && !row.blacklisted)
			row.kind == QueueKind.UPDATE -> ActionButton(
				if (row.progress is ItemProgress.Failed) "Try again" else "Update to $to", { actions.onUpdateOne(row.id) }, Modifier.fillMaxWidth(), ActionStyle.Primary,
				if (row.progress is ItemProgress.Failed) AppIcons.Refresh else AppIcons.Download, enabled = !ui.running && !row.blacklisted
			)
			else -> ActionButton("Remove from queue", { actions.onQueueRemove(row.id) }, Modifier.fillMaxWidth(), ActionStyle.Tonal, AppIcons.Close, enabled = !ui.running)
		}
		SectionCard { NavRow("Open module", { actions.onOpen(row.id) }, glyph = AppIcons.Discover) }
		when (val d = ui.changelog) {
			DocState.None -> {}
			DocState.Loading -> SectionCard("Changelog") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
			is DocState.Ready -> SectionCard("Changelog") { MarkdownView(d.blocks, actions.onOpenUrl) }
			is DocState.Failed -> SectionCard("Changelog") { Text(d.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
		}
	}
}
