package net.nateshome.rootmanager.app.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StaleBanner
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

data class HomeActions(
	val onOpenEngines: () -> Unit = {},
	val onOpenModules: () -> Unit = {},
	val onOpenUpdates: () -> Unit = {},
	val onOpenRoot: () -> Unit = {},
	val onOpenSetup: () -> Unit = {},
	val onReboot: (RebootTarget) -> Unit = {},
	val onRefresh: () -> Unit = {}
)

/**
 * Home: what needs attention, then the root tool, the Xposed framework, modules and root access.
 * Two columns when wide. The power button opens the reboot panel; every target asks once more.
 * [initialRebootOpen] and [initialRebootTarget] only set how the screen starts (for screenshots).
 */
@Composable
fun HomeScreen(
	state: Loadable<HomeData>,
	modifier: Modifier = Modifier,
	actions: HomeActions = HomeActions(),
	message: String? = null,
	onDismissMessage: () -> Unit = {},
	initialRebootOpen: Boolean = false,
	initialRebootTarget: RebootTarget? = null
) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { data, staleAge ->
		var rebootOpen by remember { mutableStateOf(initialRebootOpen || initialRebootTarget != null) }
		var pending by remember { mutableStateOf(initialRebootTarget) }
		val options = RebootOptions.forEngine(data.capabilities)
		BoxWithConstraints(modifier) {
			val wide = maxWidth >= 720.dp
			Column(
				Modifier
					.verticalScroll(rememberScrollState())
					.padding(horizontal = if (wide) Space.S6 else Space.S4, vertical = Space.S4),
				verticalArrangement = Arrangement.spacedBy(Space.S5)
			) {
				ScreenTitle(
					"Home",
					summary = if (data.attention.isEmpty()) null else "${data.attention.size} to look at",
					trailing = {
						if (data.rootGranted) {
							FilledTonalIconButton(
								onClick = { rebootOpen = !rebootOpen; pending = null },
								Modifier.size(52.dp)
							) { Icon(AppIcons.Power, "Reboot menu", Modifier.size(24.dp)) }
						}
					}
				)
				if (message != null) MessageBanner(message, onDismissMessage)
				if (staleAge != null) StaleBanner(staleAge, onRefresh = actions.onRefresh)
				if (rebootOpen) {
					RebootPanel(
						options, options.firstOrNull { it.target == pending },
						onPick = { pending = it.target },
						onConfirm = { pending?.let(actions.onReboot); pending = null; rebootOpen = false },
						onCancel = { if (pending != null) pending = null else rebootOpen = false }
					)
				}
				if (data.attention.isNotEmpty()) AttentionCard(data.attention, actions) { target -> rebootOpen = true; pending = target }
				if (wide) {
					Row(horizontalArrangement = Arrangement.spacedBy(Space.S5)) {
						Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S5)) {
							EngineCard(data, actions)
							FrameworkCard(data, actions)
						}
						Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S5)) {
							ModulesCard(data, actions)
							RootAccessCard(data, actions)
						}
					}
				} else {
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
}

/**
 * The reboot choices, or, once one is picked ([pending]), the question to confirm it.
 * A panel in the page, not a popup, so it is part of the screen and of its screenshots.
 */
@Composable
fun RebootPanel(
	options: List<RebootOption>,
	pending: RebootOption?,
	onPick: (RebootOption) -> Unit,
	onConfirm: () -> Unit,
	onCancel: () -> Unit,
	modifier: Modifier = Modifier
) {
	SectionCard(if (pending == null) "Reboot" else "${pending.label}?", modifier) {
		if (pending == null) {
			Column {
				options.forEach { option ->
					Row(
						Modifier
							.fillMaxWidth()
							.heightIn(min = 56.dp)
							.clickable(role = Role.Button) { onPick(option) },
						verticalAlignment = Alignment.CenterVertically,
						horizontalArrangement = Arrangement.spacedBy(Space.S3)
					) {
						Icon(AppIcons.Power, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
						Column(Modifier.weight(1f)) {
							Text(option.label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
							Text(option.effect, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
						}
						Icon(AppIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
					}
				}
			}
		} else {
			Text(pending.effect, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				OutlinedButton(onClick = onCancel, Modifier.weight(1f).heightIn(min = 52.dp)) {
					Icon(AppIcons.Close, null, Modifier.size(20.dp))
					Text("Cancel", Modifier.padding(start = Space.S2))
				}
				Button(onClick = onConfirm, Modifier.weight(1f).heightIn(min = 52.dp)) {
					Icon(AppIcons.Power, null, Modifier.size(20.dp))
					Text(pending.label, Modifier.padding(start = Space.S2), maxLines = 1)
				}
			}
		}
	}
}

@Composable
private fun MessageBanner(text: String, onDismiss: () -> Unit) {
	Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.errorContainer) {
		Row(
			Modifier.padding(start = Space.Inset, top = Space.S1, bottom = Space.S1, end = Space.S1),
			verticalAlignment = Alignment.CenterVertically
		) {
			Icon(AppIcons.Warning, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
			Text(text, Modifier.weight(1f).padding(horizontal = Space.S3), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
			IconButton(onClick = onDismiss) { Icon(AppIcons.Close, "Dismiss", tint = MaterialTheme.colorScheme.onErrorContainer) }
		}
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
					StatusPill(item.kind, item.title, labelVisible = false)
					Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
					Icon(AppIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EngineCard(data: HomeData, actions: HomeActions) {
	SectionCard(
		"Root",
		trailing = {
			when {
				!data.rootGranted -> StatusPill(StatusKind.Bad, "No access")
				data.engine.installed -> StatusPill(StatusKind.Ok, "Active")
				else -> StatusPill(StatusKind.Off, "Not installed")
			}
		}
	) {
		if (!data.rootGranted) {
			Text("Allow this app in your root manager.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
			FilledTonalButton(onClick = actions.onOpenSetup, Modifier.heightIn(min = 52.dp)) {
				Icon(AppIcons.Check, null, Modifier.size(20.dp))
				Text("Check setup", Modifier.padding(start = Space.S2))
			}
			return@SectionCard
		}
		if (!data.engine.installed) {
			Button(onClick = actions.onOpenEngines, Modifier.heightIn(min = 52.dp)) {
				Icon(AppIcons.Download, null, Modifier.size(20.dp))
				Text("Install ${data.engineName}", Modifier.padding(start = Space.S2))
			}
			return@SectionCard
		}
		LinkRow("${data.engineName} ${data.engine.version}", actions.onOpenEngines)
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			if (Capability.ZYGISK in data.capabilities) FeatureChip("Zygisk", data.engine.zygisk)
			FeatureChip("Ramdisk", data.engine.ramdisk)
			if (Capability.DENYLIST in data.capabilities) FeatureChip("DenyList", data.engine.denylistEnforced)
		}
		data.engineUpdate?.let { u ->
			FilledTonalButton(onClick = actions.onOpenEngines, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
				Icon(AppIcons.Download, null, Modifier.size(20.dp))
				Text("Update to ${u.latest}", Modifier.padding(start = Space.S2), maxLines = 1)
			}
		}
	}
}

/** A feature that is on (check) or off (dash). The state glyph and the spoken words carry it, not colour alone. */
@Composable
private fun FeatureChip(name: String, on: Boolean) {
	StatusPill(if (on) StatusKind.Ok else StatusKind.Off, name, description = if (on) "$name on" else "$name off")
}

@Composable
private fun FrameworkCard(data: HomeData, actions: HomeActions) {
	SectionCard(
		"Xposed",
		trailing = {
			if (data.framework != null) StatusPill(StatusKind.Ok, "Active", labelVisible = false) else StatusPill(StatusKind.Off, "Not installed", labelVisible = false)
		}
	) {
		val f = data.framework
		if (f == null) {
			LinkRow("No framework running", actions.onOpenEngines)
		} else {
			LinkRow("${data.frameworkName} ${f.version}", actions.onOpenEngines) {
				CountChip(AppIcons.Modules, f.enabledModules, "${f.enabledModules} modules on")
			}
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
				StatusPill(StatusKind.Warn, "${data.moduleUpdateCount}", glyph = AppIcons.Download, description = "${data.moduleUpdateCount} updates")
			}
		}
	) {
		if (data.modules.isEmpty()) {
			Text("None installed", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
		} else {
			LinkRow("${data.modules.size} installed", actions.onOpenModules) {
				if (off > 0) CountChip(AppIcons.Dash, off, "$off off")
			}
		}
	}
}

@Composable
private fun RootAccessCard(data: HomeData, actions: HomeActions) {
	val allowed = data.grants.count { it.isAllowed && !it.isRestricted }
	val restricted = data.grants.count { it.isRestricted }
	val denied = data.grants.count { !it.isAllowed }
	SectionCard("Root access") {
		if (data.grants.isEmpty()) {
			Text("No app has asked yet", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
		} else {
			LinkRow("${data.grants.size} apps", actions.onOpenRoot) {
				CountChip(AppIcons.Check, allowed, "$allowed allowed", StatusKind.Ok)
				if (restricted > 0) CountChip(AppIcons.Info, restricted, "$restricted restricted", StatusKind.Info)
				CountChip(AppIcons.Close, denied, "$denied denied", StatusKind.Bad)
			}
		}
	}
}

/** A number with its glyph. The spoken [description] says what it counts. */
@Composable
private fun CountChip(glyph: ImageVector, count: Int, description: String, kind: StatusKind = StatusKind.Off) {
	StatusPill(kind, "$count", glyph = glyph, description = description)
}

/** A whole row that opens a screen: one title line, optional glyph chips, a chevron. Never shorter than 56dp. */
@Composable
private fun LinkRow(title: String, onClick: () -> Unit, chips: @Composable RowScope.() -> Unit = {}) {
	Row(
		Modifier
			.fillMaxWidth()
			.heightIn(min = 56.dp)
			.clickable(role = Role.Button, onClick = onClick),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S2)
	) {
		Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
		chips()
		Icon(AppIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}
