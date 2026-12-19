package net.nateshome.rootmanager.feature.root

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.ui.components.ResizableListDetailScaffold
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.HoldToConfirmButton
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.ChipOption
import net.nateshome.rootmanager.ui.components.FilterChipRow
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.ToggleRow
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.components.NavRow
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StaleBanner
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

data class RootActions(
	val onAllow: (uid: Int, allowed: Boolean) -> Unit = { _, _ -> },
	val onRestrict: (uid: Int, restricted: Boolean) -> Unit = { _, _ -> },
	/** Seconds from now; [Expiry.FOREVER] clears the expiry. */
	val onExpiry: (uid: Int, seconds: Long) -> Unit = { _, _ -> },
	val onLogging: (uid: Int, on: Boolean) -> Unit = { _, _ -> },
	/** This app's own per-app notice when it uses root (not the engine's alert). */
	val onUseNotice: (uid: Int, on: Boolean) -> Unit = { _, _ -> },
	val onRevoke: (uid: Int) -> Unit = {},
	/** Start allowing a refused app; the screen then shows who would get root. */
	val onAllowRefused: (uid: Int) -> Unit = {},
	val onConfirmAllow: () -> Unit = {},
	val onCancelAllow: () -> Unit = {},
	val onClearRefused: () -> Unit = {},
	val onAdd: () -> Unit = {},
	/** Null hides the "Hide root" entry. */
	val onOpenHide: (() -> Unit)? = null,
	val onOpenBridge: (() -> Unit)? = null,
	val onRefresh: () -> Unit = {}
)

internal fun RootRow.isLive(now: Long): Boolean = grant.isAllowed && !grant.isExpired(now)

/** Only what the switch does not already say: expired, restricted, time left, shared. Allowed and denied are the switch. */
private fun RootRow.badges(now: Long): List<RowBadge> = buildList {
	when {
		grant.isExpired(now) -> add(RowBadge(StatusKind.Warn, "Expired", AppIcons.Clock))
		grant.policy == Policy.RESTRICT -> add(RowBadge(StatusKind.Warn, "Restricted", AppIcons.Root))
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
	initialSelectedUid: Int? = null,
	/** An allow waiting for the owner's OK. */
	confirm: GrantConfirm? = null
) {
	confirm?.let { GrantConfirmDialog(it, actions.onConfirmAllow, actions.onCancelAllow) }
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { data, staleAge ->
		val scope = rememberCoroutineScope()
		val navigator = rememberListDetailPaneScaffoldNavigator<Int>(
			initialDestinationHistory = listOfNotNull(
				ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.List),
				initialSelectedUid?.let { ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.Detail, it) }
			)
		)
		val selected = navigator.currentDestination?.takeIf { it.pane == ListDetailPaneScaffoldRole.Detail }?.contentKey
		Column(Modifier.fillMaxSize()) {
		// A list that could not be read again stays, with its age above it.
		if (staleAge != null) StaleBanner(staleAge, Modifier.padding(horizontal = Space.S4, vertical = Space.S3))
		ResizableListDetailScaffold(
			navigator = navigator,
			modifier = modifier.weight(1f),
			listPane = {
				AnimatedPane {
					RootList(data, selected, actions) { uid -> scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, uid) } }
				}
			},
			detailPane = {
				AnimatedPane {
					val row = data.rows.firstOrNull { it.uid == selected }
					if (row == null) {
						EmptyState("Pick an app", modifier = Modifier.fillMaxWidth().padding(top = Space.S8), icon = AppIcons.Root)
					} else {
						val twoPane = navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] != PaneAdaptedValue.Hidden
						RootDetail(
							row, data.capabilities, data.nowSeconds,
							actions.copy(onRevoke = { uid -> actions.onRevoke(uid); scope.launch { navigator.navigateBack() } }),
							onBack = if (twoPane) null else ({ scope.launch { navigator.navigateBack() }; Unit }),
							noticeOff = data.noticeOff
						)
					}
				}
			}
		)
		}
	}
}

@Composable
private fun RootList(data: RootData, selected: Int?, actions: RootActions, onOpen: (Int) -> Unit) {
	val caps = data.capabilities
	LazyColumn(
		Modifier.contentWidth(),
		contentPadding = PaddingValues(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		item {
			ScreenHeader("Root", actions = {
				if (Capability.GRANTS in caps) ActionButton("Add app", actions.onAdd, glyph = AppIcons.AddApp)
			})
		}
		if (actions.onOpenHide != null || actions.onOpenBridge != null) {
			item {
				SectionCard {
					actions.onOpenHide?.let { NavRow("Hide root", it, glyph = AppIcons.HideRoot, caption = "Hide root from chosen apps") }
					actions.onOpenBridge?.let { NavRow("Hardware bridge", it, glyph = AppIcons.Usb, caption = "Let Chrome flash USB devices") }
				}
			}
		}
		if (Capability.REFUSED_ATTEMPTS in caps && data.refused.isNotEmpty()) {
			item { RefusedCard(data.refused, actions) }
		}
		if (Capability.GRANTS !in caps) {
			item { EmptyState("Root access is not managed here", icon = AppIcons.Root) }
		} else if (data.rows.isEmpty()) {
			item { EmptyState("No apps have asked for root", icon = AppIcons.Root, actionLabel = "Add app", onAction = actions.onAdd) }
		}
		items(data.rows, key = { it.uid }) { row ->
			AppRow(
				title = row.label,
				packageName = row.packageName,
				subtitle = data.lastUsed[row.uid]
					?.let { "${row.packageName} · Last used ${formatAgo(data.nowSeconds - it / 1000)}" } ?: row.packageName,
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
	SectionCard(
		"Refused",
		glyph = AppIcons.Warning,
		glyphTint = MaterialTheme.colorScheme.error,
		trailing = { ActionButton("Dismiss", actions.onClearRefused, glyph = AppIcons.Close) }
	) {
		Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			refused.take(5).forEach { r ->
				Row(Modifier.fillMaxWidth().heightIn(min = Space.Target), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
					Column(Modifier.weight(1f)) {
						Text(r.label, style = MaterialTheme.typography.titleMedium, maxLines = 1)
						Text(formatClock(r.timeMillis), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
					}
					ActionButton("Allow", { actions.onAllowRefused(r.uid) }, glyph = AppIcons.Check)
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
	noticeOff: Set<Int> = emptySet(),
	modifier: Modifier = Modifier
) {
	val g = row.grant
	Column(
		modifier.contentWidth().verticalScroll(rememberScrollState()).padding(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		ScreenHeader(row.label, onBack = onBack, subtitle = "${row.packageName} · uid ${row.uid}")
		val badges = row.badges(nowSeconds)
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			badges.forEach { StatusPill(it.kind, it.label, glyph = it.glyph ?: it.kind.glyph, labelVisible = !it.glyphOnly) }
		}
		if (g.isShared) Text(g.packages.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		SectionCard("Access") {
			ToggleRow("Allow root", row.isLive(nowSeconds), { actions.onAllow(row.uid, it) })
			if (Capability.GRANT_RESTRICT in capabilities && g.isAllowed) {
				HorizontalDivider()
				ToggleRow("Restricted", g.isRestricted, { actions.onRestrict(row.uid, it) })
			}
			HorizontalDivider()
			ToggleRow("Notify when it uses root", row.uid !in noticeOff, { actions.onUseNotice(row.uid, it) })
			HorizontalDivider()
			ToggleRow("Log requests", g.logging, { actions.onLogging(row.uid, it) })
		}
		if (Capability.GRANT_EXPIRY in capabilities && g.isAllowed) {
			SectionCard("Duration") {
				FilterChipRow(
					Expiry.choices.map { ChipOption(it.toString(), expiryLabels.getValue(it)) },
					selectedIds = setOf(
						if (g.until == 0L) Expiry.FOREVER.toString()
						else (Expiry.choices.filter { it > 0 && it >= g.until - nowSeconds }.minOrNull() ?: Expiry.choices.max()).toString()
					),
					onToggle = { actions.onExpiry(row.uid, it.toLong()) }
				)
			}
		}
		HoldToConfirmButton("Revoke root", onConfirmed = { actions.onRevoke(row.uid) }, hint = "Hold to revoke")
	}
}
