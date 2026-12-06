package net.nateshome.rootmanager.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.xposed.FrameworkStatus
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StaleBanner
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

/** Everything Home shows, as core models. [framework] is null when no Xposed framework is installed. */
data class HomeData(
	val engineName: String,
	val engine: EngineStatus,
	val engineUpdate: Update?,
	val capabilities: Set<Capability>,
	val frameworkName: String,
	val framework: FrameworkStatus?,
	val modules: List<Module>,
	val moduleUpdateCount: Int,
	val grants: List<Grant>,
	val appVersion: String,
	val showSourceNotice: Boolean = true
)

data class HomeActions(
	val onInstallEngine: () -> Unit = {},
	val onUpdateEngine: () -> Unit = {},
	val onReboot: (RebootTarget) -> Unit = {},
	val onOpenModules: () -> Unit = {},
	val onOpenRoot: () -> Unit = {},
	val onOpenFramework: () -> Unit = {},
	val onDismissNotice: () -> Unit = {},
	val onRefresh: () -> Unit = {}
)

/** Home: root tool, Xposed framework, modules and root access at a glance. Two columns when wide. */
@Composable
fun HomeScreen(
	state: Loadable<HomeData>,
	modifier: Modifier = Modifier,
	actions: HomeActions = HomeActions()
) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { data, staleAge ->
		BoxWithConstraints(modifier) {
			val wide = maxWidth >= 720.dp
			Column(
				Modifier
					.verticalScroll(rememberScrollState())
					.padding(horizontal = if (wide) Space.S6 else Space.S4, vertical = Space.S4),
				verticalArrangement = Arrangement.spacedBy(Space.S5)
			) {
				ScreenTitle("Home", summary = data.attentionLine(), trailing = { RebootMenu(data.capabilities, actions.onReboot) })
				if (staleAge != null) StaleBanner(staleAge, onRefresh = actions.onRefresh)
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
				if (data.showSourceNotice) SourceNotice(actions.onDismissNotice)
				Text(
					"Version ${data.appVersion}",
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		}
	}
}

/** Said only when something needs doing; a healthy Home stays quiet. */
private fun HomeData.attentionLine(): String? = when {
	!engine.installed -> "No root tool installed"
	needsReboot() -> "Reboot to apply changes"
	else -> null
}

private fun HomeData.needsReboot(): Boolean = modules.any { it.pendingRemove || it.pendingUpdate }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EngineCard(data: HomeData, actions: HomeActions) {
	SectionCard(
		"Root",
		trailing = {
			if (data.engine.installed) StatusPill(StatusKind.Ok, "Active") else StatusPill(StatusKind.Off, "Not installed")
		}
	) {
		if (!data.engine.installed) {
			Button(onClick = actions.onInstallEngine, Modifier.heightIn(min = 52.dp)) { Text("Install ${data.engineName}") }
			return@SectionCard
		}
		Text(
			"${data.engineName} ${data.engine.version}",
			style = MaterialTheme.typography.headlineSmall,
			color = MaterialTheme.colorScheme.onSurface
		)
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			if (Capability.ZYGISK in data.capabilities) FeatureChip("Zygisk", data.engine.zygisk)
			FeatureChip("Ramdisk", data.engine.ramdisk)
			if (Capability.DENYLIST in data.capabilities) FeatureChip("DenyList", data.engine.denylistEnforced)
		}
		data.engineUpdate?.let { u ->
			Button(
				onClick = actions.onUpdateEngine,
				modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
				colors = ButtonDefaults.filledTonalButtonColors()
			) {
				Icon(AppIcons.Download, null, Modifier.size(20.dp))
				Text("Update to ${u.latest}", Modifier.padding(start = Space.S2), maxLines = 1)
			}
		}
	}
}

/** A feature that is on (check) or off (dash). The state glyph and the spoken words carry it, not colour alone. */
@Composable
private fun FeatureChip(name: String, on: Boolean) {
	StatusPill(
		if (on) StatusKind.Ok else StatusKind.Off, name,
		description = if (on) "$name on" else "$name off"
	)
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
			Text("No framework running", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
		} else {
			LinkRow("${data.frameworkName} ${f.version}", actions.onOpenFramework) {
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
			when {
				data.moduleUpdateCount > 0 -> StatusPill(
					StatusKind.Warn, "${data.moduleUpdateCount}",
					glyph = AppIcons.Download, description = "${data.moduleUpdateCount} updates"
				)
				data.needsReboot() -> StatusPill(StatusKind.Warn, "Reboot to apply", labelVisible = false)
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
private fun CountChip(glyph: androidx.compose.ui.graphics.vector.ImageVector, count: Int, description: String, kind: StatusKind = StatusKind.Off) {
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

@Composable
private fun SourceNotice(onDismiss: () -> Unit) {
	Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
		Row(
			Modifier.padding(start = Space.Inset, top = Space.S1, bottom = Space.S1, end = Space.S1),
			verticalAlignment = Alignment.CenterVertically
		) {
			Icon(AppIcons.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
			Text(
				"Use official releases only.",
				Modifier.weight(1f).padding(horizontal = Space.S3),
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurface
			)
			IconButton(onClick = onDismiss) { Icon(AppIcons.Close, "Dismiss") }
		}
	}
}

/** Reboot targets the engine offers. Soft reboot and safe mode only when the capability is there. */
@Composable
private fun RebootMenu(capabilities: Set<Capability>, onReboot: (RebootTarget) -> Unit) {
	var open by remember { mutableStateOf(false) }
	Column {
		FilledTonalIconButton(onClick = { open = true }, Modifier.size(52.dp)) {
			Icon(AppIcons.Power, "Reboot", Modifier.size(24.dp))
		}
		DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
			val items = buildList {
				add(RebootTarget.SYSTEM to "Reboot")
				if (Capability.REBOOT_SOFT in capabilities) add(RebootTarget.SOFT to "Soft reboot")
				add(RebootTarget.RECOVERY to "Recovery")
				add(RebootTarget.BOOTLOADER to "Bootloader")
				add(RebootTarget.DOWNLOAD to "Download mode")
				if (Capability.REBOOT_SAFE_MODE in capabilities) add(RebootTarget.SAFE_MODE to "Safe mode")
			}
			items.forEach { (target, label) ->
				DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onReboot(target) })
			}
		}
	}
}
