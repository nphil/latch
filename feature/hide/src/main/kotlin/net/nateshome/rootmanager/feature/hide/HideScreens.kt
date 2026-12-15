package net.nateshome.rootmanager.feature.hide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.ConsoleView
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.IconTile
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.NavRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.SelectableCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.TileTone
import net.nateshome.rootmanager.ui.components.ToggleRow
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.tones

data class HideActions(
	val onRefresh: () -> Unit = {},
	val onInstall: (key: String) -> Unit = {},
	val onCancelInstall: () -> Unit = {},
	val onConfirmInstall: (withoutChecksum: Boolean) -> Unit = {},
	val onEnforce: (Boolean) -> Unit = {},
	val onZygisk: () -> Unit = {},
	val onOpenDenyList: () -> Unit = {},
	val onOpenApps: () -> Unit = {},
	val onOpenCheck: () -> Unit = {},
	val onRefreshFingerprint: () -> Unit = {},
	val onOpenHma: () -> Unit = {},
	val onHidden: (AppInfo, Boolean) -> Unit = { _, _ -> },
	val onCheck: (AppInfo) -> Unit = {},
	val onUrl: (String) -> Unit = {},
	val onDismissMessage: () -> Unit = {},
	val onBack: () -> Unit = {}
)

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) =
	Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A tinted glyph tile and the card's one-line purpose. */
@Composable
private fun Intro(glyph: ImageVector, tone: TileTone, text: String) {
	Row(horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically) {
		IconTile(glyph, tone = tone)
		Hint(text, Modifier.weight(1f))
	}
}

private fun ModuleStatus.pill(): Pair<StatusKind, String> = when (this) {
	ModuleStatus.NOT_INSTALLED -> StatusKind.Off to "Not installed"
	ModuleStatus.INSTALLED -> StatusKind.Info to "Installed"
	ModuleStatus.NEEDS_REBOOT -> StatusKind.Warn to "Needs reboot"
	ModuleStatus.ACTIVE -> StatusKind.Ok to "Active"
	ModuleStatus.PROBLEM -> StatusKind.Bad to "Problem"
}

@Composable
private fun Pill(status: ModuleStatus) = status.pill().let { StatusPill(it.first, it.second) }

/** A module's version line: what is installed, and what the release list says. */
private fun versionLine(c: ModuleCard): String? = when {
	!c.state.installed -> c.latest?.let { "Latest ${it.version}" } ?: c.feed?.error
	c.update != null -> "Installed ${c.state.version}, latest ${c.update.latest}"
	else -> "Installed ${c.state.version}"
}

@Composable
private fun InstallConfirm(p: PendingInstall, actions: HideActions) {
	val sha = p.release.sha256
	Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
		val what = "Download ${p.release.assetName}" + (if (p.release.size > 0) " (${p.release.size / 1024} KB)" else "")
		if (sha != null) {
			// The checksum sits in a recess so it reads as something to compare, not as copy.
			Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.tones.well) {
				Column(Modifier.padding(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
					Text(what, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
					Text("sha256 $sha", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}
		} else {
			Banner("$what\nNo checksum is published for this file, so it cannot be verified.", kind = BannerKind.Caution)
		}
		EqualButtonRow(
			{ m -> ActionButton("Cancel", actions.onCancelInstall, m, glyph = AppIcons.Close) },
			{ m ->
				if (sha != null) ActionButton("Install", { actions.onConfirmInstall(false) }, m, ActionStyle.Primary, AppIcons.Download)
				else ActionButton("Install anyway", { actions.onConfirmInstall(true) }, m, ActionStyle.DangerTonal, AppIcons.Warning)
			}
		)
	}
}

/** Install or update, whichever fits; the confirm replaces the buttons while a download waits for a yes. */
@Composable
private fun InstallActions(c: ModuleCard, key: String, ov: HideOverview, pending: PendingInstall?, actions: HideActions, extra: @Composable (Modifier) -> Unit = {}) {
	val offered = c.latest != null && ov.canInstall
	if (pending != null && pending.key == key) {
		InstallConfirm(pending, actions)
		return
	}
	val label = when {
		!c.state.installed -> "Install"
		c.update != null -> "Update to ${c.update.latest}"
		else -> null
	}
	if (label != null) ActionButton(label, { actions.onInstall(key) }, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Download, enabled = offered)
	if (label != null && !offered && c.latest == null) Hint(c.feed?.error ?: "Looking for the latest release")
	if (label != null && !ov.canInstall) Hint("This engine cannot install modules")
}

@Composable
private fun HmaCard(ov: HideOverview, pending: PendingInstall?, actions: HideActions) {
	val c = ov.hma
	SectionCard("Hide from app lists", trailing = { Pill(c.state.status) }) {
		Intro(AppIcons.Hooks, TileTone.Primary, "Stops apps from seeing which other apps are installed.")
		versionLine(c)?.let { Hint(it) }
		c.state.note?.let { Hint(it) }
		if (c.state.status == ModuleStatus.NEEDS_REBOOT) Banner("Reboot to apply", kind = BannerKind.Caution)
		if (c.state.disabled) Hint("Turned off in Modules")
		InstallActions(c, HideCatalog.HMA, ov, pending, actions)
		if (c.state.status == ModuleStatus.ACTIVE && ov.hmaSetup) {
			Hint("Open HMA-OSS once to finish setup. Change any one setting there: it saves its settings file then. Until then only the DenyList is changed.")
			ActionButton("Open HMA-OSS", actions.onOpenHma, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.OpenOut)
		} else if (c.state.status == ModuleStatus.ACTIVE) {
			ov.hmaNote?.let { Hint(it) }
			EqualButtonRow(
				{ m -> ActionButton("Choose apps", actions.onOpenApps, m, ActionStyle.Tonal, AppIcons.Hooks) },
				{ m -> ActionButton("Open HMA-OSS", actions.onOpenHma, m, glyph = AppIcons.OpenOut) }
			)
		}
	}
}

@Composable
private fun DenyListCard(ov: HideOverview, actions: HideActions) {
	val supported = ov.denyCount != null
	val (kind, label) = when {
		!supported -> StatusKind.Off to "Not supported"
		ov.denyEnforced -> StatusKind.Ok to "Enforced"
		else -> StatusKind.Warn to "Not enforced"
	}
	SectionCard("Hide Magisk traces", trailing = { StatusPill(kind, label) }) {
		Intro(AppIcons.Root, TileTone.Secondary, "Hide root from these apps")
		NavRow("DenyList", actions.onOpenDenyList, glyph = AppIcons.Root, value = ov.denyCount?.let { if (it == 1) "1 app" else "$it apps" }, enabled = supported)
		if (supported) {
			Hint(
				if (ov.denyEnforced) "Enforce is on. Keep Google Play services off the list: Play Integrity needs them."
				else "Turn Enforce on: without it the DenyList hides nothing. Keep Google Play services off the list."
			)
			if (!ov.denyEnforced) ActionButton("Turn on Enforce", { actions.onEnforce(true) }, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Check)
		}
	}
}

@Composable
private fun IntegrityCard(ov: HideOverview, pending: PendingInstall?, actions: HideActions) {
	val c = ov.pif
	SectionCard("Play Integrity", trailing = { Pill(c.state.status) }) {
		Intro(AppIcons.Check, TileTone.Tertiary, "Unlocked bootloader: basic verdict at best.")
		versionLine(c)?.let { Hint(it) }
		if (c.state.status == ModuleStatus.NEEDS_REBOOT) Banner("Reboot to apply", kind = BannerKind.Caution)
		if (c.state.disabled) Hint("Turned off in Modules")
		InstallActions(c, HideCatalog.PIF, ov, pending, actions)
		if (c.state.status == ModuleStatus.ACTIVE && c.state.entry.updater != null) {
			Hint("A fingerprint tells Play Services which device you have. Make a fresh one now and then.")
			ActionButton("Refresh fingerprint", actions.onRefreshFingerprint, Modifier.fillMaxWidth(), ActionStyle.Tonal, AppIcons.Refresh, enabled = ov.canRefreshFingerprint)
		}
	}
}

/** The Hide root overview: three cards (each one status, one action), then the two lists. */
@Composable
fun HideOverviewScreen(state: HideState, actions: HideActions, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
	Column(modifier.fillMaxSize().contentWidth()) {
		Column(Modifier.padding(horizontal = Space.S4).padding(top = Space.S4)) {
			ScreenHeader(
				"Hide root", onBack = onBack, subtitle = "Keep apps that dislike root from seeing it",
				actions = { HeaderAction(AppIcons.Refresh, "Check for updates", actions.onRefresh) }
			)
		}
		LoadableContent(state.overview, Modifier.weight(1f), loadingLabel = "Reading the device", onRetry = actions.onRefresh) { ov, _ ->
			Column(
				Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.S4),
				verticalArrangement = Arrangement.spacedBy(Space.S4)
			) {
				state.message?.let { Banner(it, kind = BannerKind.Caution, actionLabel = "Dismiss", onAction = actions.onDismissMessage) }
				if (!ov.zygisk && ov.canSetZygisk) {
					Banner(
						"Zygisk is off. Both modules need it. Zygisk lets modules run inside apps. Reboot to apply.",
						kind = BannerKind.Caution, actionLabel = "Turn on", onAction = actions.onZygisk
					)
				}
				HmaCard(ov, state.pending, actions)
				DenyListCard(ov, actions)
				IntegrityCard(ov, state.pending, actions)
				SectionCard {
					NavRow("Hidden apps", actions.onOpenApps, glyph = AppIcons.Hooks, caption = "Hide root from this app: one switch per app")
					NavRow("Check an app", actions.onOpenCheck, glyph = AppIcons.Check, caption = "What an app could still see")
				}
			}
		}
	}
}

/** One switch per user app: hide root from it in the DenyList and in HMA-OSS together. */
@Composable
fun HiddenAppsScreen(state: Loadable<HideApps>, actions: HideActions, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
	Column(modifier.fillMaxSize().contentWidth()) {
		Column(Modifier.padding(horizontal = Space.S4).padding(top = Space.S4)) {
			ScreenHeader("Hidden apps", onBack = onBack, subtitle = "Hide root from this app")
		}
		LoadableContent(state, Modifier.weight(1f), onRetry = actions.onRefresh) { s, _ ->
			LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
				if (!s.layers.any) item { Banner("Neither the DenyList nor HMA-OSS can be changed right now.", kind = BannerKind.Blocked) }
				if (s.layers.denyList && !s.denyEnforced) {
					item { Banner("Enforce is off, so the DenyList hides nothing yet. Turn it on in Hide root.", kind = BannerKind.Caution) }
				}
				s.layers.appListNote?.let { item { Banner("$it. Only the DenyList is changed.", kind = BannerKind.Info) } }
				if (s.layers.appList) {
					item { Hint("HMA-OSS picks up changes by itself. If a change does not show, long-press its status card in HMA-OSS, or reboot.") }
				}
				if (s.rows.isEmpty()) item { EmptyState("No apps found", icon = AppIcons.Discover) }
				items(s.rows, key = { it.app.packageName }) { row ->
					val note = when {
						row.holdsRoot && !row.hidden -> "Has root access"
						row.partial && !row.denyListed && !row.denyPartial -> "Only in HMA-OSS"
						row.partial -> "Only in the DenyList"
						else -> null
					}
					SelectableCard(Modifier.fillMaxWidth()) {
						ToggleRow(
							row.app.label, row.hidden, { actions.onHidden(row.app, it) },
							glyph = AppIcons.Hooks,
							caption = listOfNotNull(row.app.packageName, note).joinToString(" · "),
							enabled = row.layers.any && (row.hidden || !row.holdsRoot),
							modifier = Modifier.padding(horizontal = Space.S4)
						)
					}
				}
			}
		}
	}
}

/** Pick an app, then see what it could still see; detectors to run for real are linked below. */
@Composable
fun CheckAppScreen(state: CheckState, actions: HideActions, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
	Column(modifier.fillMaxSize().contentWidth()) {
		Column(Modifier.padding(horizontal = Space.S4).padding(top = Space.S4)) {
			ScreenHeader("Check an app", onBack = onBack, subtitle = state.selected?.label ?: "What could it still see?")
		}
		val app = state.selected
		if (app == null) {
			LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
				if (state.apps.isEmpty()) item { EmptyState("No apps found", icon = AppIcons.Discover) }
				items(state.apps, key = { it.packageName }) { app ->
					SelectableCard(Modifier.fillMaxWidth(), onClick = { actions.onCheck(app) }) {
						Row(
							Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = Space.S4, vertical = Space.S3),
							horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically
						) {
							IconTile(AppIcons.Hooks, tone = TileTone.Secondary)
							Column(Modifier.weight(1f)) {
								Text(app.label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
								Hint(app.packageName)
							}
						}
					}
				}
			}
		} else {
			Column(
				Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.S4),
				verticalArrangement = Arrangement.spacedBy(Space.S4)
			) {
				val findings = state.findings
				if (findings == null) {
					Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalAlignment = Alignment.CenterVertically) {
						CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
						Hint("Reading this device")
					}
				} else {
					val n = SelfTest.problems(findings)
					Banner(
						if (n == 0) "Nothing found that it could still see." else if (n == 1) "1 thing it could still see." else "$n things it could still see.",
						kind = if (n == 0) BannerKind.Info else BannerKind.Caution
					)
					SectionCard {
						findings.forEach { f ->
							Column(verticalArrangement = Arrangement.spacedBy(Space.S1)) {
								StatusPill(f.kind, f.title, compact = true)
								Hint(f.detail)
							}
						}
					}
					Hint("This reads the settings of this device. It does not run a detector. For a real test, use one of these:")
					SectionCard {
						Detectors.forEach { NavRow(it.name, { actions.onUrl(it.url) }, glyph = AppIcons.OpenOut, caption = it.about) }
					}
				}
			}
		}
	}
}

/** The module updater's output, live. */
@Composable
fun FingerprintConsole(console: ConsoleState?, actions: HideActions, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
	Column(modifier.fillMaxSize().contentWidth().padding(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
		ScreenHeader(console?.title ?: "Refresh fingerprint", onBack = onBack.takeIf { console?.running != true })
		if (console != null) {
			Row(horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalAlignment = Alignment.CenterVertically) {
				when {
					console.running -> {
						CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
						Hint("Running. Keep this screen open.")
					}
					console.exitCode == 0 -> StatusPill(StatusKind.Ok, "Finished")
					else -> StatusPill(StatusKind.Bad, "Failed (exit ${console.exitCode ?: 1})")
				}
			}
			ConsoleView(console.lines, Modifier.weight(1f).fillMaxWidth())
			if (!console.running) ActionButton("Done", actions.onBack, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Check)
		}
	}
}
