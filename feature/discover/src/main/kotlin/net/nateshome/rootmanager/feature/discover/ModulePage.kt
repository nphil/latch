@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.shortVersion
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.status

/** MM-12..MM-21, MM-38: the page of one module. */
@Composable
internal fun ModulePage(ui: ModulePageUi, actions: DiscoverActions, onBack: (() -> Unit)?, modifier: Modifier = Modifier) {
	val entry = ui.entry
	val m = entry.module
	val latest = m.latestVersion
	val blocked = entry.blacklisted != null
	var shot by rememberSaveable { mutableStateOf<Int?>(null) }
	val link: (String) -> Unit = actions.onOpenUrl

	Column(
		modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
			if (onBack != null) GlyphButton(AppIcons.Back, "Back", onBack)
			Picture(m.icon, AppIcons.Modules, size = 56.dp)
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(m.name, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
				Text(
					listOf(shortVersion(latest?.version ?: m.version), m.author).filter { it.isNotBlank() }.joinToString(" · "),
					style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
				)
			}
		}
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			if (blocked) StatusPill(StatusKind.Bad, "Blacklisted", glyph = AppIcons.Close)
			if (entry.hasUpdate) StatusPill(StatusKind.Info, "Update from ${shortVersion(entry.installed?.version.orEmpty())}", glyph = AppIcons.Download)
			else if (entry.isInstalled) StatusPill(StatusKind.Ok, "Installed", glyph = AppIcons.Check)
			if (m.isVerified) StatusPill(StatusKind.Ok, "Verified", glyph = Glyphs.Verified)
			StatusPill(StatusKind.Off, entry.repoName, glyph = Glyphs.Repo)
		}

		if (blocked) {
			val why = entry.blacklisted?.notes?.takeIf { it.isNotBlank() }
			Banner("On the blacklist: install is off." + (why?.let { " $it" } ?: ""), StatusKind.Bad)
		}
		ui.report.issues.forEach { Banner(it.text, StatusKind.Warn) }
		m.note?.takeIf { !it.isEmpty && !it.isDeprecated }?.let { n ->
			Banner(listOfNotNull(n.title, n.message).filter { it.isNotBlank() }.joinToString(": "), StatusKind.Info)
		}

		FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			if (latest != null) {
				ActionButton(
					(if (entry.hasUpdate) "Update to " else "Install ") + shortVersion(latest.version),
					AppIcons.Download, { actions.onRequestInstall(latest) }, enabled = !blocked, filled = true
				)
				if (ui.queued) ActionButton("Queued", AppIcons.Check, { actions.onQueueRemove(entry.id) })
				else ActionButton("Queue", Glyphs.Queue, { actions.onQueueAdd(entry, latest) }, enabled = !blocked)
			}
		}

		if (entry.isInstalled) {
			SectionCard {
				Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
					Column(Modifier.weight(1f)) {
						Text("Update alerts", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
						if (ui.ignored) Text("Muted", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
					}
					Switch(!ui.ignored, { actions.onIgnore(entry.id, !it) })
				}
			}
		}

		About(ui, link)
		Screenshots(m, onOpen = { shot = it })
		Versions(ui, actions)
		AntiFeatures(m)
		Requirements(ui)
		Tags(m)
		Info(ui, link)
	}

	ui.changelog?.let { ChangelogSheet(it, actions) }
	InstallDialogs(ui, actions)
	shot?.let { start -> ScreenshotViewer(m.screenshots.safeUrls(), start, onClose = { shot = null }) }
}

private fun List<String>?.safeUrls(): List<String> = orEmpty().filter { Urls.parse(it, UrlPolicy.HTTPS_ONLY) != null }

@Composable
private fun About(ui: ModulePageUi, onLink: (String) -> Unit) {
	val m = ui.entry.module
	val doc = ui.readme
	if (m.description.isNullOrBlank() && doc is DocState.None) return
	SectionCard("About") {
		Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			if (!m.description.isNullOrBlank()) {
				Text(m.description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
			}
			when (doc) {
				DocState.None -> {}
				DocState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
				is DocState.Ready -> MarkdownView(doc.blocks, onLink)
				is DocState.Failed -> {
					Text(doc.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
					m.readme?.let { LinkRow(AppIcons.OpenOut, "Open readme in browser", { onLink(it) }) }
				}
			}
		}
	}
}

@Composable
private fun Screenshots(m: OnlineModule, onOpen: (Int) -> Unit) {
	val shots = m.screenshots.safeUrls()
	if (shots.isEmpty()) return
	SectionCard("Screenshots") {
		LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.S3), contentPadding = PaddingValues(0.dp)) {
			itemsIndexed(shots) { i, url ->
				AsyncImage(
					url, "Screenshot ${i + 1}",
					Modifier.heightIn(min = 160.dp, max = 220.dp).width(124.dp).clip(RoundedCornerShape(12.dp))
						.background(MaterialTheme.colorScheme.surfaceContainerHighest)
						.clickable { onOpen(i) },
					contentScale = ContentScale.Crop
				)
			}
		}
	}
}

@Composable
private fun Versions(ui: ModulePageUi, actions: DiscoverActions) {
	val m = ui.entry.module
	val versions = m.versions.sortedByDescending { it.versionCode }
	if (versions.isEmpty()) return
	var all by rememberSaveable { mutableStateOf(false) }
	val shown = if (all) versions else versions.take(5)
	SectionCard("Versions") {
		Column(verticalArrangement = Arrangement.spacedBy(Space.S1)) {
			shown.forEach { v ->
				Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
					Column(Modifier.weight(1f)) {
						Text(shortVersion(v.version).ifBlank { "#${v.versionCode}" }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
						Text(
							listOf("code ${v.versionCode}", Format.date(v.timestamp), v.size?.takeIf { it > 0 }?.let { Format.bytes(it) }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
							style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
						)
					}
					if (v.changelog.isNotBlank()) GlyphButton(AppIcons.Info, "Changelog", { actions.onShowChangelog(v) })
					GlyphButton(AppIcons.Download, "Install ${shortVersion(v.version)}", { actions.onRequestInstall(v) }, enabled = ui.entry.blacklisted == null && v.zipUrl.isNotBlank())
				}
			}
			if (versions.size > 5) {
				TextButton(onClick = { all = !all }, Modifier.heightIn(min = Space.Target)) { Text(if (all) "Show fewer" else "Show all ${versions.size}") }
			}
		}
	}
}

@Composable
private fun AntiFeatures(m: OnlineModule) {
	val list = m.antifeatures
	if (list.isEmpty()) return
	SectionCard("Anti-features") {
		Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			list.forEach { id ->
				Row(horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
					Icon(AppIcons.Warning, null, Modifier.size(20.dp), tint = MaterialTheme.status.warn)
					Column {
						Text(AntiFeatures.label(id), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
						Text(AntiFeatures.help(id), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
					}
				}
			}
		}
	}
}

private class Need(val ok: Boolean?, val text: String)

@Composable
private fun Requirements(ui: ModulePageUi) {
	val m = ui.entry.module
	val issues = ui.report.issues
	val needs = buildList {
		val minRoot = m.requirements(ui.root).min
		if (minRoot != null) add(Need(issues.none { it is CompatIssue.RootTooOld || it is CompatIssue.NoRoot }, if (minRoot < 0) "Root tool not supported" else "Root version $minRoot or newer"))
		m.root?.get(ui.root)?.takeIf { it.isNotBlank() && minRoot == null }?.let { c -> add(Need(issues.none { it is CompatIssue.RootConstraint }, "Root $c")) }
		m.minApi?.let { add(Need(issues.none { it is CompatIssue.AndroidTooOld }, "Android ${androidName(it)} or newer")) }
		m.maxApi?.let { add(Need(issues.none { it is CompatIssue.AndroidTooNew }, "Android ${androidName(it)} or older")) }
		m.requirements(ui.root).devices?.takeIf { it.isNotEmpty() }?.let { d -> add(Need(issues.none { it is CompatIssue.DeviceNotListed }, d.joinToString(", "))) }
		m.requirements(ui.root).arch?.takeIf { it.isNotEmpty() }?.let { a -> add(Need(issues.none { it is CompatIssue.ArchNotListed }, a.joinToString(", "))) }
		ui.report.requirements.forEach { add(Need(it.installed, it.id)) }
	}
	if (needs.isEmpty()) return
	SectionCard("Requirements") {
		Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
			needs.forEach { n ->
				Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
					val kind = when (n.ok) {
						true -> StatusKind.Ok
						false -> StatusKind.Bad
						null -> StatusKind.Off
					}
					StatusPill(kind, if (n.ok == false) "Not met" else "Met", labelVisible = false)
					Text(n.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
				}
			}
		}
	}
}

@Composable
private fun Tags(m: OnlineModule) {
	val tags = m.features?.tags.orEmpty()
	if (tags.isEmpty()) return
	var open by rememberSaveable { mutableStateOf<String?>(null) }
	SectionCard("Features") {
		Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				tags.forEach { t -> AssistChip(onClick = { open = if (open == t.name) null else t.name }, label = { Text(t.label, maxLines = 1) }) }
			}
			tags.firstOrNull { it.name == open }?.let {
				Text(it.help, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
			}
		}
	}
}

@Composable
private fun Info(ui: ModulePageUi, onLink: (String) -> Unit) {
	val e = ui.entry
	val m = e.module
	SectionCard("Info") {
		Column {
			InfoRow("Id", m.id)
			if (m.author.isNotBlank()) InfoRow("Author", m.author)
			InfoRow("Version", shortVersion(m.latestVersion?.version ?: m.version) + " (" + e.latestCode + ")")
			if (m.hasLicense) InfoRow("License", m.license.orEmpty())
			m.sizeBytes?.takeIf { it > 0 }?.let { InfoRow("Size", Format.bytes(it)) }
			Format.date(m.updatedSeconds).takeIf { it.isNotBlank() }?.let { InfoRow("Updated", it) }
			Format.date(m.track.added ?: 0.0).takeIf { it.isNotBlank() }?.let { InfoRow("Added", it) }
			InfoRow("Repository", e.repoName)
			m.categories?.takeIf { it.isNotEmpty() }?.let { InfoRow("Categories", it.joinToString(", ")) }
			m.homepage?.takeIf { it.isNotBlank() }?.let { LinkRow(Glyphs.Link, "Homepage", { onLink(it) }) }
			m.support?.takeIf { it.isNotBlank() }?.let { LinkRow(AppIcons.Info, "Support", { onLink(it) }) }
			m.donate?.takeIf { it.isNotBlank() }?.let { LinkRow(Glyphs.Star, "Donate", { onLink(it) }) }
		}
	}
}

@Composable
private fun ChangelogSheet(log: ChangelogUi, actions: DiscoverActions) {
	ModalBottomSheet(onDismissRequest = actions.onHideChangelog, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
		Column(
			Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.S5).navigationBarsPadding(),
			verticalArrangement = Arrangement.spacedBy(Space.S4)
		) {
			ScreenTitle("Changelog", summary = shortVersion(log.version.version))
			when (val d = log.doc) {
				DocState.None, DocState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
				is DocState.Ready -> MarkdownView(d.blocks, actions.onOpenUrl)
				is DocState.Failed -> Text(d.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
			}
			Box(Modifier.size(Space.S4))
		}
	}
}

/** MM-19: confirm with what is missing and risky; then download; then the SHA-256 before anything is installed. */
@Composable
internal fun InstallDialogs(ui: ModulePageUi, actions: DiscoverActions) {
	val name = ui.entry.module.name
	when (val s = ui.install) {
		InstallUi.Idle -> {}
		is InstallUi.Confirm -> AlertDialog(
			onDismissRequest = actions.onCancelInstall,
			icon = { Icon(AppIcons.Download, null) },
			title = { Text("Install $name ${shortVersion(s.version.version)}?") },
			text = {
				Column(verticalArrangement = Arrangement.spacedBy(Space.S3), modifier = Modifier.verticalScroll(rememberScrollState())) {
					s.version.size?.takeIf { it > 0 }?.let { Text("Download size ${Format.bytes(it)}", style = MaterialTheme.typography.bodyMedium) }
					if (s.report.requirements.isNotEmpty()) {
						Text("Needs", style = MaterialTheme.typography.titleSmall)
						s.report.requirements.forEach { r ->
							Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
								Icon(if (r.installed) AppIcons.Check else AppIcons.Close, if (r.installed) "Installed" else "Missing", Modifier.size(18.dp), tint = if (r.installed) MaterialTheme.status.ok else MaterialTheme.status.bad)
								Text(r.id, style = MaterialTheme.typography.bodyMedium)
							}
						}
					}
					s.report.issues.forEach { i ->
						Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
							Icon(AppIcons.Warning, null, Modifier.size(18.dp), tint = MaterialTheme.status.warn)
							Text(i.text, style = MaterialTheme.typography.bodyMedium)
						}
					}
					Text("The file is downloaded first. You see its fingerprint before it is installed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			},
			confirmButton = { TextButton(onClick = actions.onConfirmInstall, Modifier.heightIn(min = Space.Target)) { Text("Download") } },
			dismissButton = { TextButton(onClick = actions.onCancelInstall, Modifier.heightIn(min = Space.Target)) { Text("Cancel") } }
		)
		is InstallUi.Downloading -> AlertDialog(
			onDismissRequest = {},
			title = { Text("Downloading") },
			text = {
				Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
					if (s.total > 0) LinearProgressIndicator(progress = { (s.done.toFloat() / s.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
					else LinearProgressIndicator(Modifier.fillMaxWidth())
					Text(Format.bytes(s.done) + if (s.total > 0) " of " + Format.bytes(s.total) else "", style = MaterialTheme.typography.bodyMedium)
				}
			},
			confirmButton = {},
			dismissButton = { TextButton(onClick = actions.onCancelInstall, Modifier.heightIn(min = Space.Target)) { Text("Cancel") } }
		)
		is InstallUi.Ready -> AlertDialog(
			onDismissRequest = actions.onCancelInstall,
			icon = { Icon(AppIcons.Check, null) },
			title = { Text("Downloaded " + Format.bytes(s.bytes)) },
			text = {
				Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
					Text("SHA-256", style = MaterialTheme.typography.titleSmall)
					Text(s.sha256.chunked(32).joinToString("\n"), style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
				}
			},
			confirmButton = { TextButton(onClick = actions.onHandOff, Modifier.heightIn(min = Space.Target)) { Text("Install") } },
			dismissButton = { TextButton(onClick = actions.onCancelInstall, Modifier.heightIn(min = Space.Target)) { Text("Discard") } }
		)
		is InstallUi.Failed -> AlertDialog(
			onDismissRequest = actions.onCancelInstall,
			icon = { Icon(AppIcons.Warning, null, tint = MaterialTheme.status.bad) },
			title = { Text("Download failed") },
			text = { Text(s.message) },
			confirmButton = { TextButton(onClick = actions.onCancelInstall, Modifier.heightIn(min = Space.Target)) { Text("Close") } }
		)
	}
}

/** MM-15: screenshots full screen, swipe between them. */
@Composable
private fun ScreenshotViewer(urls: List<String>, start: Int, onClose: () -> Unit) {
	if (urls.isEmpty()) return
	Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
		Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f))) {
			val pager = rememberPagerState(initialPage = start.coerceIn(0, urls.lastIndex)) { urls.size }
			HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
				AsyncImage(urls[page], "Screenshot ${page + 1}", Modifier.fillMaxSize().padding(Space.S4), contentScale = ContentScale.Fit)
			}
			GlyphButton(AppIcons.Close, "Close", onClose, Modifier.align(Alignment.TopEnd).padding(Space.S3))
			Text(
				"${pager.currentPage + 1} / ${urls.size}", Modifier.align(Alignment.BottomCenter).padding(Space.S5),
				style = MaterialTheme.typography.labelLarge, color = Color.White
			)
		}
	}
}

/** Short names and meanings for MMRL's anti-feature ids. */
internal object AntiFeatures {
	private val table: Map<String, Pair<String, String>> = mapOf(
		"Ads" to ("Ads" to "Shows advertising."),
		"Tracking" to ("Tracking" to "Tracks or reports your activity."),
		"NonFreeNet" to ("Non-free network" to "Depends on a non-free network service."),
		"NonFreeAdd" to ("Non-free add-ons" to "Promotes non-free add-ons."),
		"NonFreeDep" to ("Non-free dependency" to "Needs non-free software to work."),
		"NSFW" to ("Adult content" to "Contains content not suited to everyone."),
		"UpstreamNonFree" to ("Non-free upstream" to "The original source is not free software."),
		"NonFreeAssets" to ("Non-free assets" to "Contains non-free art, sound or data."),
		"KnownVuln" to ("Known vulnerability" to "Has a known security problem."),
		"NoSourceSince" to ("Source missing" to "Source code is no longer published."),
		"Obfuscation" to ("Obfuscated" to "Code is hidden on purpose, so it is hard to review."),
		"UnaskedRemoval" to ("Removes things" to "Removes or changes things you did not ask for."),
		"LLM" to ("AI generated" to "Made with a large language model.")
	)

	fun label(id: String): String = table[id]?.first ?: id
	fun help(id: String): String = table[id]?.second ?: "Flagged by the repository."
}
