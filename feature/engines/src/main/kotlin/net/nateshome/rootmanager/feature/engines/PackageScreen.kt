package net.nateshome.rootmanager.feature.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.registry.PluginKind
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

data class PackageActions(
	val onBack: () -> Unit = {},
	val onRetry: () -> Unit = {},
	val onChoose: (Release) -> Unit = {},
	val onChoices: (InstallChoices) -> Unit = {},
	val onPatch: () -> Unit = {},
	val onWrite: (WriteOp) -> Unit = {},
	val onFixEnvironment: () -> Unit = {},
	val onInstallModule: () -> Unit = {}
)

/**
 * One release of one plugin: it is downloaded and checked here, then the engine's own flows are
 * offered. Entries that write a boot image only lead to the confirm screen.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PackageScreen(page: Page.Package, modifier: Modifier = Modifier, actions: PackageActions = PackageActions()) {
	val card = page.card
	PageColumn(modifier) {
		BackHeader(
			if (page.release != null) "${card.name} ${page.release.version}" else card.name,
			actions.onBack
		)
		if (page.release == null) {
			NoteRow(StatusKind.Warn, "No release is available to download. Check the connection and refresh.")
			return@PageColumn
		}
		page.release.let { r -> TestedRange.warning("Release", r.version, card.tested)?.let { NoteRow(StatusKind.Warn, it) } }

		if (page.candidates.size > 1) {
			SectionCard("Version") {
				FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
					page.candidates.forEach { r ->
						val tested = TestedRange.of(r.version, card.tested) == TestedState.WITHIN
						FilterChip(
							selected = r == page.release,
							onClick = { actions.onChoose(r) },
							label = { Text(r.version + if (tested) " (tested)" else "") },
							modifier = Modifier.heightIn(min = Space.Target)
						)
					}
				}
			}
		}

		SectionCard("Package") { DownloadSection(page.release, page.download, actions.onRetry) }

		val ready = page.download as? DownloadState.Ready
		if (card.kind == PluginKind.FRAMEWORK) {
			SectionCard("Install") {
				SubtleText("Installs the release as a module with the engine. A reboot activates it.")
				FilledTonalButton(onClick = actions.onInstallModule, Modifier.heightIn(min = 52.dp), enabled = ready != null) {
					Icon(AppIcons.Download, null, Modifier.size(20.dp))
					Text("Install ${card.name} ${page.release.version}", Modifier.padding(start = Space.S2))
				}
			}
		} else if (card.canManage) {
			EngineTools(page, ready != null, actions)
		}
	}
}

@Composable
private fun DownloadSection(release: Release, download: DownloadState, onRetry: () -> Unit) {
	LabeledValue("File") {
		Text(
			release.asset.name + release.asset.sizeBytes.takeIf { it > 0 }?.let { " (${sizeText(it)})" }.orEmpty(),
			style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface
		)
	}
	when (download) {
		DownloadState.Idle -> SubtleText("Waiting to download")
		is DownloadState.Downloading -> {
			if (download.total > 0) {
				LinearProgressIndicator(progress = { (download.done.toFloat() / download.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
			} else {
				LinearProgressIndicator(Modifier.fillMaxWidth())
			}
			SubtleText("Downloading ${sizeText(download.done)}")
		}
		is DownloadState.Failed -> {
			NoteRow(StatusKind.Bad, download.reason)
			FilledTonalButton(onClick = onRetry, Modifier.heightIn(min = Space.Target)) {
				Icon(AppIcons.Refresh, null, Modifier.size(20.dp))
				Text("Try again", Modifier.padding(start = Space.S2))
			}
		}
		is DownloadState.Ready -> {
			val v = download.verification
			LabeledValue("SHA-256") { SelectionContainer { MonoText(v.sha256) } }
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				if (v.signerPinned) StatusPill(StatusKind.Ok, "Signer matches the pin")
				if (v.digestChecked) StatusPill(StatusKind.Ok, "Matches GitHub's checksum")
				if (!v.signerPinned && !v.digestChecked) StatusPill(StatusKind.Warn, "Not signature-checked")
			}
			if (!v.signerPinned && !v.digestChecked) {
				SubtleText("This project's package has no pinned signer. Compare the SHA-256 above with the release page if you want to be sure.")
			}
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EngineTools(page: Page.Package, ready: Boolean, actions: PackageActions) {
	val target = (page.target as? Loadable.Ready)?.value
	val c = page.choices
	SectionCard("Options") {
		SwitchRow("Keep dm-verity", c.keepVerity, { actions.onChoices(c.copy(keepVerity = it)) })
		SwitchRow("Keep forced encryption", c.keepForceEncrypt, { actions.onChoices(c.copy(keepForceEncrypt = it)) })
		SwitchRow("Recovery mode", c.recoveryMode, { actions.onChoices(c.copy(recoveryMode = it)) }, hint = "Only for devices that boot Magisk from recovery")
	}
	SectionCard("Install and repair") {
		when (val t = page.target) {
			null -> Unit
			Loadable.Loading -> SubtleText("Reading the boot partition")
			is Loadable.Error -> NoteRow(StatusKind.Bad, "Could not read the boot partition: ${t.message}")
			is Loadable.Ready -> Unit
		}
		ToolRow(
			AppIcons.Download, "Patch an image file", "Saves the patched image to your files. No partition is touched.",
			"Choose", enabled = ready, onClick = actions.onPatch
		)
		if (target != null) {
			val active = target.active
			ToolRow(
				AppIcons.Warning, "Install to ${active.partition}", "Writes the boot partition of the running slot.",
				"Review", enabled = ready && !page.planning, onClick = { actions.onWrite(WriteOp.DIRECT) }
			)
			target.inactive?.let { other ->
				ToolRow(
					AppIcons.Warning, "Install to ${other.partition}", "Writes the other slot, for use after an update.",
					"Review", enabled = ready && !page.planning, onClick = { actions.onWrite(WriteOp.INACTIVE_SLOT) }
				)
			}
			ToolRow(
				AppIcons.Warning, "Restore stock image",
				if (target.backup.present) "Puts the saved stock ${active.partition} back." else "No stock backup found.",
				"Review", enabled = ready && !page.planning, onClick = { actions.onWrite(WriteOp.RESTORE) }
			)
			ToolRow(
				AppIcons.Trash, "Uninstall", "Removes the engine and restores the stock image. The device restarts.",
				"Review", enabled = ready && !page.planning, onClick = { actions.onWrite(WriteOp.UNINSTALL) }
			)
		}
		ToolRow(
			AppIcons.Refresh, "Fix environment", "Reinstalls the engine's own files. No partition is touched.",
			"Run", enabled = ready, onClick = actions.onFixEnvironment
		)
	}
}

@Composable
private fun ToolRow(glyph: ImageVector, title: String, hint: String, button: String, enabled: Boolean, onClick: () -> Unit) {
	Row(
		Modifier.fillMaxWidth().heightIn(min = 56.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		Icon(glyph, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
			Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
			SubtleText(hint)
		}
		OutlinedButton(onClick = onClick, Modifier.heightIn(min = Space.Target), enabled = enabled) { Text(button) }
	}
}
