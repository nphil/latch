package net.nateshome.rootmanager.feature.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.core.registry.PluginKind
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.ChipOption
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.FilterChipRow
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.NavRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.ToggleRow
import net.nateshome.rootmanager.ui.icons.AppIcons

data class PackageActions(
	val onBack: () -> Unit = {},
	val onRetry: () -> Unit = {},
	val onChoose: (Release) -> Unit = {},
	val onChoices: (InstallChoices) -> Unit = {},
	val onPatch: () -> Unit = {},
	val onWrite: (WriteOp) -> Unit = {},
	val onFixEnvironment: () -> Unit = {},
	val onInstallModule: () -> Unit = {},
	val onAcceptUnverified: () -> Unit = {}
)

/**
 * One release of one plugin: it is downloaded and checked here, then the engine's own flows are
 * offered. Entries that write a boot image only lead to the confirm screen. The installed facts,
 * tested range and warnings the overview leaves out are here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PackageScreen(page: Page.Package, modifier: Modifier = Modifier, actions: PackageActions = PackageActions()) {
	val card = page.card
	PageColumn(modifier) {
		ScreenHeader(if (page.release != null) "${card.name} ${page.release.version}" else card.name, onBack = actions.onBack)
		if (page.release == null) {
			EmptyState("No release to download", icon = AppIcons.Download)
			return@PageColumn
		}
		page.release.let { r -> TestedRange.warning("Release", r.version, card.tested)?.let { Banner(it, kind = BannerKind.Caution) } }

		if (page.candidates.size > 1) {
			SectionCard("Version") {
				FilterChipRow(
					page.candidates.map { r ->
						val tested = TestedRange.of(r.version, card.tested) == TestedState.WITHIN
						ChipOption(r.version, r.version, if (tested) AppIcons.Check else null)
					},
					setOf(page.release.version),
					onToggle = { v -> page.candidates.firstOrNull { it.version == v }?.let(actions.onChoose) }
				)
			}
		}

		InstalledSection(card)

		SectionCard("Package") { DownloadSection(page.release, page.download, actions.onRetry, actions.onAcceptUnverified) }

		val ready = page.download as? DownloadState.Ready
		if (card.kind == PluginKind.FRAMEWORK) {
			ActionButton(
				"Install ${card.name} ${page.release.version}", actions.onInstallModule,
				Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Download, enabled = ready?.mayInstall == true
			)
		} else if (card.isBootManaged) {
			EngineTools(page, ready?.mayInstall == true, actions)
		}
	}
}

/** What is installed now: facts, tested range and anything the overview only flags. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledSection(card: PluginCard) {
	if (!card.installed) return
	val issues = card.health?.issues().orEmpty()
	val warning = TestedRange.warning(card.name, card.version, card.tested)
	SectionCard("Installed ${card.version}") {
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			card.facts.forEach { StatusPill(it.kind, it.text) }
			StatusPill(StatusKind.Info, "Tested ${TestedRange.rangeText(card.tested)}", glyph = AppIcons.Check)
		}
		issues.forEach { Banner(it.text, kind = if (it.severe) BannerKind.Blocked else BannerKind.Caution) }
		warning?.let { Banner(it, kind = BannerKind.Caution) }
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadSection(release: Release, download: DownloadState, onRetry: () -> Unit, onAcceptUnverified: () -> Unit) {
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
			Banner(download.reason, kind = BannerKind.Blocked)
			ActionButton("Try again", onRetry, glyph = AppIcons.Refresh)
		}
		is DownloadState.Ready -> {
			val v = download.verification
			LabeledValue("SHA-256") { SelectionContainer { MonoText(v.sha256) } }
			when {
				v.signerPinned -> StatusPill(StatusKind.Ok, "Signer verified")
				v.digestChecked -> StatusPill(StatusKind.Ok, "Checksum verified")
				else -> {
					StatusPill(StatusKind.Warn, "Not signature-checked")
					if (download.unverifiedAccepted) {
						SubtleText("You accepted this SHA-256.")
					} else {
						Banner(
							"Nothing vouches for this file: no pinned signer and no checksum from GitHub. Compare the SHA-256 above with the release page before accepting it.",
							kind = BannerKind.Caution
						)
						ActionButton("SHA-256 matches, allow install", onAcceptUnverified, glyph = AppIcons.Check)
					}
				}
			}
		}
	}
}

@Composable
private fun EngineTools(page: Page.Package, ready: Boolean, actions: PackageActions) {
	val target = (page.target as? Loadable.Ready)?.value
	val c = page.choices
	SectionCard("Options") {
		ToggleRow("Keep dm-verity", c.keepVerity, { actions.onChoices(c.copy(keepVerity = it)) }, caption = "Lets the phone check its system on boot")
		ToggleRow("Keep forced encryption", c.keepForceEncrypt, { actions.onChoices(c.copy(keepForceEncrypt = it)) }, caption = "Keeps your data encrypted")
		ToggleRow("Recovery mode", c.recoveryMode, { actions.onChoices(c.copy(recoveryMode = it)) }, caption = "For phones that start the engine from recovery")
	}
	SectionCard("Install and repair") {
		when (val t = page.target) {
			null -> Unit
			Loadable.Loading -> SubtleText("Reading the boot partition")
			is Loadable.Error -> Banner("Could not read the boot partition: ${t.message}", kind = BannerKind.Blocked)
			is Loadable.Ready -> Unit
		}
		val go = ready && !page.planning
		NavRow("Patch an image file", actions.onPatch, glyph = AppIcons.Download, caption = "No partition is touched", enabled = ready)
		if (target != null) {
			NavRow("Install to ${target.active.partition}", { actions.onWrite(WriteOp.DIRECT) }, glyph = AppIcons.Warning, enabled = go)
			target.inactive?.let { other ->
				NavRow("Install to ${other.partition}", { actions.onWrite(WriteOp.INACTIVE_SLOT) }, glyph = AppIcons.Warning, enabled = go)
			}
			NavRow(
				"Restore stock image", { actions.onWrite(WriteOp.RESTORE) }, glyph = AppIcons.Refresh,
				caption = if (target.backup.present) null else "No stock backup found", enabled = go
			)
			NavRow("Uninstall", { actions.onWrite(WriteOp.UNINSTALL) }, glyph = AppIcons.Trash, enabled = go)
		}
		NavRow("Fix environment", actions.onFixEnvironment, glyph = AppIcons.Settings, caption = "No partition is touched", enabled = ready)
	}
}
