package net.nateshome.rootmanager.feature.root

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.HoldToConfirmButton
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

data class RootActions(
	val onAllow: (uid: Int, allowed: Boolean) -> Unit = { _, _ -> },
	val onRestrict: (uid: Int, restricted: Boolean) -> Unit = { _, _ -> },
	/** Seconds from now; [Expiry.FOREVER] clears the expiry. */
	val onExpiry: (uid: Int, seconds: Long) -> Unit = { _, _ -> },
	val onLogging: (uid: Int, on: Boolean) -> Unit = { _, _ -> },
	val onNotify: (uid: Int, on: Boolean) -> Unit = { _, _ -> },
	val onRevoke: (uid: Int) -> Unit = {},
	val onAllowRefused: (uid: Int) -> Unit = {},
	val onClearRefused: () -> Unit = {},
	val onAdd: () -> Unit = {},
	val onOpenDenyList: () -> Unit = {},
	val onOpenSettings: () -> Unit = {},
	val onOpenLogs: () -> Unit = {},
	val onRefresh: () -> Unit = {}
)

internal fun RootRow.isLive(now: Long): Boolean = grant.isAllowed && !grant.isExpired(now)

private fun RootRow.badges(now: Long): List<RowBadge> = buildList {
	when {
		grant.isExpired(now) -> add(RowBadge(StatusKind.Warn, "Expired", AppIcons.Clock))
		grant.policy == Policy.ALLOW -> add(RowBadge(StatusKind.Ok, "Allowed", glyphOnly = true))
		grant.policy == Policy.RESTRICT -> add(RowBadge(StatusKind.Warn, "Restricted", AppIcons.Root))
		else -> add(RowBadge(StatusKind.Bad, "Denied", glyphOnly = true))
	}
	if (grant.until > 0 && !grant.isExpired(now)) {
		add(RowBadge(StatusKind.Info, formatRemaining(grant.until - now), AppIcons.Clock))
	}
	if (grant.isShared) add(RowBadge(StatusKind.Off, "Shared by ${grant.packages.size} apps", AppIcons.Modules, glyphOnly = true))
}

/**
 * Root access: the app list and one app's detail. One pane on a phone (a tap opens the detail,
 * Back returns), both panes side by side when wide. [initialSelectedUid] opens a detail first.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun RootScreen(
	state: Loadable<RootData>,
	modifier: Modifier = Modifier,
	actions: RootActions = RootActions(),
	initialSelectedUid: Int? = null
) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { data, _ ->
		val scope = rememberCoroutineScope()
		val navigator = rememberListDetailPaneScaffoldNavigator<Int>(
			initialDestinationHistory = listOfNotNull(
				ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.List),
				initialSelectedUid?.let { ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.Detail, it) }
			)
		)
		val selected = navigator.currentDestination?.takeIf { it.pane == ListDetailPaneScaffoldRole.Detail }?.contentKey
		NavigableListDetailPaneScaffold(
			navigator = navigator,
			modifier = modifier,
			listPane = {
				AnimatedPane {
					RootList(data, selected, actions) { uid -> scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, uid) } }
				}
			},
			detailPane = {
				AnimatedPane {
					val row = data.rows.firstOrNull { it.uid == selected }
					if (row == null) {
						EmptyState("Pick an app", "", Modifier.fillMaxWidth().padding(top = Space.S8), icon = AppIcons.Root)
					} else {
						val twoPane = navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] != PaneAdaptedValue.Hidden
						RootDetail(
							row, data.capabilities, data.nowSeconds,
							actions.copy(onRevoke = { uid -> actions.onRevoke(uid); scope.launch { navigator.navigateBack() } }),
							onBack = if (twoPane) null else ({ scope.launch { navigator.navigateBack() }; Unit })
						)
					}
				}
			}
		)
	}
}

@Composable
private fun RootList(data: RootData, selected: Int?, actions: RootActions, onOpen: (Int) -> Unit) {
	val caps = data.capabilities
	LazyColumn(
		Modifier.fillMaxWidth(),
		contentPadding = PaddingValues(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		item {
			ScreenTitle("Root", trailing = {
				Row {
					if (Capability.GRANTS in caps) GlyphButton(AppIcons.Plus, "Add an app", actions.onAdd)
					if (Capability.DENYLIST in caps) GlyphButton(AppIcons.Hooks, "DenyList", actions.onOpenDenyList)
					if (Capability.SU_SETTINGS in caps || Capability.ZYGISK in caps) GlyphButton(AppIcons.Settings, "Engine settings", actions.onOpenSettings)
					if (Capability.SU_LOG in caps || Capability.ENGINE_LOG in caps) GlyphButton(AppIcons.Clock, "Logs", actions.onOpenLogs)
				}
			})
		}
		if (Capability.REFUSED_ATTEMPTS in caps && data.refused.isNotEmpty()) {
			item { RefusedCard(data.refused, actions) }
		}
		if (Capability.GRANTS !in caps) {
			item { EmptyState("Root access is not managed here", "") }
		} else if (data.rows.isEmpty()) {
			item { EmptyState("No apps yet", "Apps that ask for root show up here.", icon = AppIcons.Root, actionLabel = "Add an app", onAction = actions.onAdd) }
		}
		items(data.rows, key = { it.uid }) { row ->
			AppRow(
				title = row.label,
				subtitle = row.packageName,
				badges = row.badges(data.nowSeconds),
				selected = row.uid == selected,
				onClick = { onOpen(row.uid) },
				trailing = { Switch(checked = row.isLive(data.nowSeconds), onCheckedChange = { actions.onAllow(row.uid, it) }) }
			)
		}
	}
}

@Composable
private fun RefusedCard(refused: List<RefusedRow>, actions: RootActions) {
	SectionCard("Refused", trailing = { GlyphButton(AppIcons.Close, "Clear refused list", actions.onClearRefused) }) {
		refused.take(5).forEach { r ->
			Row(Modifier.fillMaxWidth().heightIn(min = Space.Target), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				Icon(AppIcons.Warning, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
				Column(Modifier.weight(1f)) {
					Text(r.label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
					SubtleText(formatClock(r.timeMillis))
				}
				FilledTonalButton(onClick = { actions.onAllowRefused(r.uid) }, Modifier.heightIn(min = Space.Target)) {
					Icon(AppIcons.Check, null, Modifier.size(18.dp))
					Text("Allow", Modifier.padding(start = Space.S2))
				}
			}
		}
	}
}

private val expiryLabels = mapOf(Expiry.FOREVER to "Forever", Expiry.TEN_MINUTES to "10 min", Expiry.ONE_HOUR to "1 h", Expiry.ONE_DAY to "24 h")

/** One app's root: allow, restriction, expiry, notification, logging and revoke. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RootDetail(
	row: RootRow,
	capabilities: Set<Capability>,
	nowSeconds: Long,
	actions: RootActions,
	onBack: (() -> Unit)?,
	modifier: Modifier = Modifier
) {
	val g = row.grant
	Column(
		modifier.verticalScroll(rememberScrollState()).padding(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			if (onBack != null) GlyphButton(AppIcons.Back, "Back", onBack)
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(row.label, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
				SubtleText("${row.packageName} · uid ${row.uid}")
			}
		}
		val badges = row.badges(nowSeconds)
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			badges.forEach { StatusPill(it.kind, it.label, glyph = it.glyph ?: it.kind.glyph, labelVisible = !it.glyphOnly) }
		}
		if (g.isShared) SubtleText(g.packages.joinToString(", "))
		SectionCard {
			SwitchRow("Allow root", row.isLive(nowSeconds), { actions.onAllow(row.uid, it) })
			if (Capability.GRANT_RESTRICT in capabilities && g.isAllowed) {
				SwitchRow("Restricted", g.isRestricted, { actions.onRestrict(row.uid, it) })
			}
			SwitchRow("Notify", g.notify, { actions.onNotify(row.uid, it) })
			SwitchRow("Log requests", g.logging, { actions.onLogging(row.uid, it) })
			if (Capability.GRANT_EXPIRY in capabilities && g.isAllowed) {
				ChoiceRow(
					"Access lasts",
					Expiry.choices.map { it to expiryLabels.getValue(it) },
					selected = if (g.until == 0L) Expiry.FOREVER else null,
					onSelect = { actions.onExpiry(row.uid, it) }
				)
			}
		}
		HoldToConfirmButton("Revoke root", onConfirmed = { actions.onRevoke(row.uid) })
	}
}
