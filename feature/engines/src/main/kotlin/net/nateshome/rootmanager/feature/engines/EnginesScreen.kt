package net.nateshome.rootmanager.feature.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StaleBanner
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

data class OverviewActions(
	val onUpdate: (PluginCard) -> Unit = {},
	val onManage: (PluginCard) -> Unit = {},
	val onRefresh: () -> Unit = {}
)

/** Engine and framework status cards: version, latest release, tested range, update and repair entries. */
@Composable
fun EnginesScreen(
	cards: Loadable<List<PluginCard>>,
	nowMillis: Long,
	modifier: Modifier = Modifier,
	actions: OverviewActions = OverviewActions()
) {
	PageColumn(modifier) {
		ScreenTitle(
			"Engines",
			summary = "Root engine and Xposed framework",
			trailing = {
				IconButton(onClick = actions.onRefresh, Modifier.size(Space.Target)) { Icon(AppIcons.Refresh, "Check for updates") }
			}
		)
		LoadableContent(cards, loadingLabel = "Reading engines", onRetry = actions.onRefresh) { list, _ ->
			list.forEach { PluginCardView(it, nowMillis, actions) }
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PluginCardView(card: PluginCard, nowMillis: Long, actions: OverviewActions) {
	SectionCard(
		title = card.name,
		trailing = {
			when {
				!card.installed -> StatusPill(StatusKind.Off, "Not installed")
				card.updateAvailable -> StatusPill(StatusKind.Warn, "Update", glyph = AppIcons.Download)
				card.feed is Feed.Fresh -> StatusPill(StatusKind.Ok, "Up to date")
				else -> Unit
			}
		}
	) {
		if (card.problem != null) NoteRow(StatusKind.Bad, card.problem)
		if (card.installed) {
			LabeledValue("Installed") {
				Text(card.version, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
			}
		}
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			if (card.installed) card.facts.forEach { StatusPill(it.kind, it.text) }
			StatusPill(StatusKind.Info, "Tested ${TestedRange.rangeText(card.tested)}", glyph = AppIcons.Check)
			card.latest?.let { StatusPill(if (card.updateAvailable) StatusKind.Warn else StatusKind.Info, "Latest ${it.version}", glyph = AppIcons.Download) }
		}
		if (card.installed) {
			card.health?.issues()?.forEach { NoteRow(if (it.severe) StatusKind.Bad else StatusKind.Warn, it.text) }
			TestedRange.warning(card.name, card.version, card.tested)?.let { NoteRow(StatusKind.Warn, it) }
		}
		if (card.updateAvailable) {
			card.latest?.let { latest ->
				TestedRange.warning("Release", latest.version, card.tested)?.let { NoteRow(StatusKind.Warn, it) }
			}
		}
		FeedLine(card.feed, nowMillis, actions.onRefresh)
		if (card.canUpdate || card.canManage) {
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				if (card.updateAvailable && card.canUpdate) {
					Button(onClick = { actions.onUpdate(card) }, Modifier.heightIn(min = 52.dp)) {
						Icon(AppIcons.Download, null, Modifier.size(20.dp))
						Text("Update to ${card.latest?.version.orEmpty()}", Modifier.padding(start = Space.S2))
					}
				}
				if (card.canManage) {
					FilledTonalButton(onClick = { actions.onManage(card) }, Modifier.heightIn(min = 52.dp)) {
						Icon(AppIcons.Settings, null, Modifier.size(20.dp))
						Text("Install and repair", Modifier.padding(start = Space.S2))
					}
				}
			}
		}
	}
}

@Composable
private fun FeedLine(feed: Feed, nowMillis: Long, onRefresh: () -> Unit) {
	when (feed) {
		Feed.Checking -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
			CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
			SubtleText("Checking for updates")
		}
		is Feed.Fresh -> Unit
		is Feed.Stale -> StaleBanner("Release list from ${ageText(nowMillis, feed.fetchedAtMillis)} (${feed.reason})", onRefresh = onRefresh)
		is Feed.Offline -> Row(
			Modifier.fillMaxWidth(),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3)
		) {
			Icon(AppIcons.Clock, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
			SubtleText("Can't check for updates: ${feed.reason}", Modifier.weight(1f))
			FilledTonalButton(onClick = onRefresh, Modifier.heightIn(min = Space.Target)) { Text("Retry") }
		}
	}
}
