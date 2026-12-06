package net.nateshome.rootmanager.feature.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.registry.PluginKind
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.NavRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StaleBanner
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

data class OverviewActions(
	val onUpdate: (PluginCard) -> Unit = {},
	val onManage: (PluginCard) -> Unit = {},
	val onRefresh: () -> Unit = {},
	/** The framework card's own pages, when the host has them. */
	val onOpenFrameworkLogs: (() -> Unit)? = null,
	val onOpenFrameworkSettings: (() -> Unit)? = null
)

/**
 * Engine and framework cards. Each says one thing (its status pill), shows the installed version and
 * offers one action. Facts, tested range and warnings live on the package page the action opens.
 */
@Composable
fun EnginesScreen(
	cards: Loadable<List<PluginCard>>,
	nowMillis: Long,
	modifier: Modifier = Modifier,
	actions: OverviewActions = OverviewActions()
) {
	PageColumn(modifier) {
		ScreenHeader("Engines", actions = { HeaderAction(AppIcons.Refresh, "Check for updates", actions.onRefresh) })
		LoadableContent(cards, loadingLabel = "Reading engines", onRetry = actions.onRefresh) { list, _ ->
			list.forEach { PluginCardView(it, nowMillis, actions) }
		}
	}
}

/** Why a card shows "Problem": the engine's own error, else the first severe health issue. */
internal fun problemReason(card: PluginCard): String? =
	card.problem ?: card.health?.issues()?.firstOrNull { it.severe }?.text

/** The single status of a card: the most important thing first. */
internal fun statusOf(card: PluginCard): Triple<StatusKind, String, androidx.compose.ui.graphics.vector.ImageVector?>? = when {
	!card.installed -> Triple(StatusKind.Off, "Not installed", null)
	card.problem != null || card.health?.issues()?.any { it.severe } == true -> Triple(StatusKind.Bad, "Problem", null)
	card.updateAvailable -> Triple(StatusKind.Warn, "Update ${card.latest?.version.orEmpty()}", AppIcons.Download)
	TestedRange.warning(card.name, card.version, card.tested) != null || card.health?.issues()?.isNotEmpty() == true ->
		Triple(StatusKind.Warn, "Check", null)
	card.feed is Feed.Fresh -> Triple(StatusKind.Ok, "Up to date", null)
	else -> null
}

@Composable
private fun PluginCardView(card: PluginCard, nowMillis: Long, actions: OverviewActions) {
	SectionCard(
		title = card.name,
		trailing = { statusOf(card)?.let { (kind, label, glyph) -> if (glyph != null) StatusPill(kind, label, glyph = glyph) else StatusPill(kind, label) } }
	) {
		// The Problem pill says what is wrong, once, right here; Repair opens the page that can fix it.
		problemReason(card)?.let { reason ->
			Banner(
				reason, kind = BannerKind.Blocked,
				actionLabel = if (card.canManage) "Repair" else null, onAction = { actions.onManage(card) }
			)
		}
		if (card.installed) {
			Text(card.version, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
		}
		FeedLine(card.feed, nowMillis, actions.onRefresh)
		if (card.updateAvailable && card.canUpdate) {
			ActionButton(
				"Update to ${card.latest?.version.orEmpty()}", { actions.onUpdate(card) },
				Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Download
			)
		}
		if (card.canManage) {
			NavRow("Install and repair", { actions.onManage(card) }, glyph = AppIcons.Settings)
		}
		if (card.kind == PluginKind.FRAMEWORK && card.installed) {
			actions.onOpenFrameworkLogs?.let { NavRow("Logs", it, glyph = AppIcons.Hooks) }
			actions.onOpenFrameworkSettings?.let { NavRow("Settings", it, glyph = AppIcons.Settings) }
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
		is Feed.Stale -> StaleBanner("Release list from ${ageText(nowMillis, feed.fetchedAtMillis)}", onRefresh = onRefresh)
		is Feed.Offline -> Banner("Can't check for updates", kind = BannerKind.Caution, glyph = AppIcons.Clock, actionLabel = "Retry", onAction = onRefresh)
	}
}
