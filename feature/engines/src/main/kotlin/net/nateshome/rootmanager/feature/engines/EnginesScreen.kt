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
	/** Restarts the device so an installed update takes effect. */
	val onReboot: () -> Unit = {},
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

/** Why a card needs repair: the engine's own error, else the first severe health issue. */
internal fun problemReason(card: PluginCard): String? =
	card.problem ?: card.health?.issues()?.firstOrNull { it.severe }?.text

/** The one softer note a healthy-enough card may show: a health hint or the tested-range warning. */
internal fun cautionNote(card: PluginCard): String? =
	card.health?.issues()?.firstOrNull { !it.severe }?.text ?: TestedRange.warning(card.name, card.version, card.tested)

/** The single status of a card: Needs repair, Update available or Up to date. */
internal fun statusOf(card: PluginCard): Triple<StatusKind, String, androidx.compose.ui.graphics.vector.ImageVector?>? = when {
	!card.installed -> Triple(StatusKind.Off, "Not installed", null)
	problemReason(card) != null -> Triple(StatusKind.Bad, "Needs repair", null)
	card.updateAvailable -> Triple(StatusKind.Warn, "Update available", AppIcons.Download)
	card.pendingReboot != null -> Triple(StatusKind.Warn, "Reboot to apply", AppIcons.Power)
	card.feed is Feed.Checking -> null
	else -> Triple(StatusKind.Ok, "Up to date", null)
}

@Composable
private fun PluginCardView(card: PluginCard, nowMillis: Long, actions: OverviewActions) {
	val needsRepair = card.installed && problemReason(card) != null
	val update = card.updateAvailable && card.canUpdate
	SectionCard(
		title = card.name,
		trailing = { statusOf(card)?.let { (kind, label, glyph) -> if (glyph != null) StatusPill(kind, label, glyph = glyph) else StatusPill(kind, label) } }
	) {
		if (card.installed) {
			Text(card.version, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
		}
		// One banner, the same style for every engine: the reason it needs repair, else one softer note.
		val reason = problemReason(card)
		if (reason != null) Banner(reason, kind = BannerKind.Blocked)
		else cautionNote(card)?.let { Banner(it, kind = BannerKind.Caution) }
		if (card.pendingReboot != null && !card.updateAvailable) {
			Banner(
				"${card.pendingReboot} is installed. Reboot to start using it.", kind = BannerKind.Caution, glyph = AppIcons.Power,
				actionLabel = "Reboot", onAction = actions.onReboot
			)
		}
		FeedLine(card.feed, nowMillis, actions.onRefresh)
		when {
			needsRepair && card.canManage -> ActionButton("Repair", { actions.onManage(card) }, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Settings)
			update -> ActionButton(
				"Update to ${card.latest?.version.orEmpty()}", { actions.onUpdate(card) },
				Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Download
			)
			card.canManage -> NavRow("Install options", { actions.onManage(card) }, glyph = AppIcons.Settings)
		}
		if (card.kind == PluginKind.FRAMEWORK && card.installed) {
			actions.onOpenFrameworkLogs?.let { NavRow("${card.name} logs", it, glyph = AppIcons.Hooks) }
			actions.onOpenFrameworkSettings?.let { NavRow("${card.name} settings", it, glyph = AppIcons.Settings) }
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
