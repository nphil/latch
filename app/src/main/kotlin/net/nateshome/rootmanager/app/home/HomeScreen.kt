package net.nateshome.rootmanager.app.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.EqualButtonRow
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
import net.nateshome.rootmanager.ui.components.Tokens
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.icons.AppIcons

data class HomeActions(
	val onOpenEngines: () -> Unit = {},
	val onOpenModules: () -> Unit = {},
	val onOpenUpdates: () -> Unit = {},
	val onOpenRoot: () -> Unit = {},
	val onOpenSetup: () -> Unit = {},
	val onReboot: (RebootTarget) -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onRemoveManagerHook: (String) -> Unit = {}
)

/** Two columns from this width; the page is capped at [WIDE_MAX] so cards never stretch. */
private val WIDE_AT = 720.dp
private val WIDE_MAX = 960.dp

/**
 * Home: what needs attention, then the root tool, the Xposed framework, modules and root access.
 * Two columns when wide. The power button opens the reboot sheet (a grid of tiles); a tile asks
 * once more in a dialog before anything restarts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
	state: Loadable<HomeData>,
	modifier: Modifier = Modifier,
	actions: HomeActions = HomeActions(),
	message: String? = null,
	onDismissMessage: () -> Unit = {}
) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { data, staleAge ->
		var sheetOpen by remember { mutableStateOf(false) }
		var pending by remember { mutableStateOf<RebootTarget?>(null) }
		val options = RebootOptions.forEngine(data.capabilities)
		BoxWithConstraints(modifier) {
			val wide = maxWidth >= WIDE_AT
			Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = Space.S4)) {
				Column(
					Modifier.contentWidth(if (wide) WIDE_MAX else Tokens.ContentMaxWidth).padding(horizontal = if (wide) Space.S6 else Space.S4),
					verticalArrangement = Arrangement.spacedBy(Space.S5)
				) {
					ScreenHeader(
						"Home",
						actions = {
							if (data.rootGranted) HeaderAction(AppIcons.Power, "Reboot menu") { sheetOpen = true }
						}
					)
					if (message != null) Banner(message, kind = BannerKind.Blocked, actionLabel = "Dismiss", onAction = onDismissMessage)
					data.managerHooks.forEach { module ->
						Banner(
							"$module can reach this app's root",
							kind = BannerKind.Blocked,
							actionLabel = "Remove",
							onAction = { actions.onRemoveManagerHook(module) }
						)
					}
					if (staleAge != null) StaleBanner(staleAge, onRefresh = actions.onRefresh)
					if (wide) {
						Row(horizontalArrangement = Arrangement.spacedBy(Space.S5)) {
							Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S5)) {
								if (data.attention.isNotEmpty()) AttentionCard(data.attention, actions) { target -> pending = target }
								EngineCard(data, actions)
							}
							Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S5)) {
								FrameworkCard(data, actions)
								ModulesCard(data, actions)
								RootAccessCard(data, actions)
							}
						}
					} else {
						if (data.attention.isNotEmpty()) AttentionCard(data.attention, actions) { target -> pending = target }
						EngineCard(data, actions)
						FrameworkCard(data, actions)
						ModulesCard(data, actions)
						RootAccessCard(data, actions)
					}
					Text(
						"Version ${data.appVersion}",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}
			}
		}
		if (sheetOpen) {
			ModalBottomSheet(onDismissRequest = { sheetOpen = false }) {
				RebootSheetContent(options, onPick = { sheetOpen = false; pending = it.target })
			}
		}
		options.firstOrNull { it.target == pending }?.let { option ->
			BasicAlertDialog(onDismissRequest = { pending = null }) {
				Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
					RebootConfirmContent(option, onConfirm = { pending = null; actions.onReboot(option.target) }, onCancel = { pending = null })
				}
			}
		}
	}
}

/** The reboot choices as glyph tiles, three then two, so no tile sits alone. Picking one leads to [RebootConfirmContent]. */
@Composable
fun RebootSheetContent(options: List<RebootOption>, onPick: (RebootOption) -> Unit, modifier: Modifier = Modifier) {
	Column(modifier.fillMaxWidth().padding(start = Space.S5, end = Space.S5, top = Space.S2, bottom = Space.S7), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
		options.chunked(3).forEach { row ->
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				row.forEach { RebootTile(it, Modifier.weight(1f), onPick) }
			}
		}
	}
}

@Composable
private fun RebootTile(option: RebootOption, modifier: Modifier, onPick: (RebootOption) -> Unit) {
	Surface(
		modifier.heightIn(min = 96.dp).clickable(role = Role.Button) { onPick(option) },
		shape = MaterialTheme.shapes.large,
		color = MaterialTheme.colorScheme.secondaryContainer,
		contentColor = MaterialTheme.colorScheme.onSecondaryContainer
	) {
		Column(
			Modifier.fillMaxWidth().padding(horizontal = Space.S2, vertical = Space.S3),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterVertically)
		) {
			Icon(option.glyph, null, Modifier.size(28.dp))
			Text(option.label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 1)
		}
	}
}

/** The last question before a restart: what it does, then Cancel or go. */
@Composable
fun RebootConfirmContent(option: RebootOption, onConfirm: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
	Column(modifier.padding(Space.S5), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
		Text("${option.label}?", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
		Text(option.effect, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
		EqualButtonRow(
			{ ActionButton("Cancel", onCancel, it, ActionStyle.Tonal, AppIcons.Close) },
			{ ActionButton(option.label, onConfirm, it, ActionStyle.Primary, option.glyph) }
		)
	}
}

@Composable
private fun AttentionCard(items: List<Attention>, actions: HomeActions, askReboot: (RebootTarget) -> Unit) {
	SectionCard("Needs attention") {
		Column {
			items.forEach { item ->
				val open = when (item.action) {
					AttentionAction.OPEN_ENGINES -> actions.onOpenEngines
					AttentionAction.OPEN_UPDATES -> actions.onOpenUpdates
					AttentionAction.OPEN_SETUP -> actions.onOpenSetup
					AttentionAction.REBOOT -> ({ askReboot(RebootTarget.SYSTEM) })
				}
				Row(
					Modifier
						.fillMaxWidth()
						.heightIn(min = 56.dp)
						.clickable(role = Role.Button, onClick = open),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(Space.S3)
				) {
					StatusPill(item.kind, item.title, labelVisible = false, description = "Needs attention")
					Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
					Icon(AppIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}
		}
	}
}

@Composable
private fun EngineCard(data: HomeData, actions: HomeActions) {
	SectionCard(
		"Root",
		trailing = {
			when {
				!data.rootGranted -> StatusPill(StatusKind.Bad, "No access", description = "Root: no access")
				data.engine.installed -> StatusPill(StatusKind.Ok, "Active", description = "Root: active")
				else -> StatusPill(StatusKind.Off, "Not installed", description = "Root: not installed")
			}
		}
	) {
		if (!data.rootGranted) {
			Text("Allow this app in your root manager.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
			ActionButton("Check setup", actions.onOpenSetup, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Check)
			return@SectionCard
		}
		if (!data.engine.installed) {
			ActionButton("Install ${data.engineName}", actions.onOpenEngines, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Download)
			return@SectionCard
		}
		LinkRow("${data.engineName} ${data.engine.version}", actions.onOpenEngines)
		data.engineUpdate?.let { u ->
			ActionButton("Update to ${u.latest}", actions.onOpenEngines, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Download)
		}
	}
}

@Composable
private fun FrameworkCard(data: HomeData, actions: HomeActions) {
	SectionCard(
		"Xposed",
		trailing = {
			if (data.framework != null) StatusPill(StatusKind.Ok, "Active", labelVisible = false, description = "Xposed: active") else StatusPill(StatusKind.Off, "Not installed", labelVisible = false, description = "Xposed: not installed")
		}
	) {
		val f = data.framework
		if (f == null) {
			LinkRow("No framework running", actions.onOpenEngines)
		} else {
			NavRow("${data.frameworkName} ${f.version}", actions.onOpenEngines, value = "${f.enabledModules} modules on")
		}
	}
}

@Composable
private fun ModulesCard(data: HomeData, actions: HomeActions) {
	val off = data.modules.count { !it.enabled }
	SectionCard(
		"Modules",
		trailing = {
			if (data.moduleUpdateCount > 0) {
				val n = data.moduleUpdateCount
				StatusPill(StatusKind.Warn, if (n == 1) "1 update" else "$n updates", glyph = AppIcons.Download)
			}
		}
	) {
		if (data.modules.isEmpty()) {
			Text("None installed", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
		} else {
			LinkRow("${data.modules.size} installed", actions.onOpenModules) {
				CountChip(AppIcons.Check, data.modules.size - off, "on", StatusKind.Ok)
				if (off > 0) CountChip(AppIcons.Close, off, "off")
			}
		}
	}
}

@Composable
private fun RootAccessCard(data: HomeData, actions: HomeActions) {
	val counts = data.grantCounts
	SectionCard("Root access") {
		if (counts == null) {
			Text("Unavailable: the list of apps could not be read", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
		} else if (counts.allowed + counts.restricted + counts.denied == 0) {
			Text("No app has asked yet", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
		} else {
			LinkRow(null, actions.onOpenRoot) {
				CountChip(AppIcons.Check, counts.allowed, "allowed", StatusKind.Ok)
				if (counts.restricted > 0) CountChip(AppIcons.Info, counts.restricted, "restricted", StatusKind.Info)
				CountChip(AppIcons.Close, counts.denied, "denied", StatusKind.Bad)
			}
		}
	}
}

/** A count with its glyph and one word: "4 allowed". */
@Composable
private fun CountChip(glyph: ImageVector, count: Int, word: String, kind: StatusKind = StatusKind.Off) {
	StatusPill(kind, "$count $word", glyph = glyph)
}

/** A whole row that opens a screen: one title line, optional glyph chips, a chevron. Never shorter than 56dp. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun LinkRow(title: String?, onClick: () -> Unit, chips: @Composable () -> Unit = {}) {
	Row(
		Modifier
			.fillMaxWidth()
			.heightIn(min = 56.dp)
			.clickable(role = Role.Button, onClick = onClick),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S2)
	) {
		if (title != null) {
			Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
			chips()
		} else {
			FlowRow(Modifier.weight(1f).padding(vertical = Space.S2), horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) { chips() }
		}
		Icon(AppIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}
