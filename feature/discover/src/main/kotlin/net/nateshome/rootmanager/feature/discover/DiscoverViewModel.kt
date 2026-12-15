package net.nateshome.rootmanager.feature.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.ui.components.shortVersion
import java.io.File

private data class QueueAux(
	val status: FeedStatus,
	val alerts: Boolean,
	val installed: List<Module>,
	val black: Map<String, BlacklistEntry>,
	val selectedId: String?,
	val changelog: DocState,
	val ledger: Map<String, InstallStep>
)

/** A module the user lined up to install by hand ("Install all"). */
data class QueuedAdd(val id: String, val name: String, val version: VersionItem, val repoUrl: String = "")

/**
 * State and actions of Discover: repositories, browse and search, the module page, installs and the update queue.
 * [scope] is cancelled when the ViewModel is cleared.
 */
class DiscoverViewModel(
	private val env: DiscoverEnvironment,
	private val scope: CoroutineScope
) : ViewModel() {
	private val query = MutableStateFlow("")
	private val repoFilter = MutableStateFlow<String?>(null)
	private val selectedId = MutableStateFlow<String?>(null)
	private val selectedRepo = MutableStateFlow<String?>(null)
	private val selectedUpdate = MutableStateFlow<String?>(null)
	private val updateDoc = MutableStateFlow<DocState>(DocState.None)
	private var updateJob: Job? = null
	private val root = MutableStateFlow(RootInfo(platform = env.engine.id))
	private val refreshing = MutableStateFlow(false)
	private val adding = MutableStateFlow(false)
	private val catalogue = MutableStateFlow<CatalogueUi>(CatalogueUi.Closed)
	private val readme = MutableStateFlow<DocState>(DocState.None)
	private val changelog = MutableStateFlow<ChangelogUi?>(null)
	private val install = MutableStateFlow<InstallUi>(InstallUi.Idle)
	private val queued = MutableStateFlow<List<QueuedAdd>>(emptyList())
	private val progress = MutableStateFlow<Map<String, ItemProgress>>(emptyMap())
	private val running = MutableStateFlow(false)
	private val _message = MutableStateFlow<Notice?>(null)
	private var docJob: Job? = null
	private var changelogJob: Job? = null
	private var downloadJob: Job? = null

	/** A short note for the user ("Added", an error); null when there is none. */
	val message: StateFlow<Notice?> = _message

	private val blocking: StateFlow<Map<String, BlacklistEntry>> =
		env.repos.blacklist.map { it.filterValues { e -> e.isWorthWarning } }
			.stateIn(scope, SharingStarted.Eagerly, emptyMap())

	private val allEntries: StateFlow<List<CatalogEntry>> =
		combine(env.repos.states, env.feed.installedModules, blocking) { states, installed, black ->
			Catalog.entries(states, installed, black)
		}.stateIn(scope, SharingStarted.Eagerly, emptyList())

	private val scopedEntries: StateFlow<List<CatalogEntry>> =
		combine(env.repos.states, env.feed.installedModules, blocking, repoFilter) { states, installed, black, filter ->
			Catalog.entries(states, installed, black, filter)
		}.stateIn(scope, SharingStarted.Eagerly, emptyList())

	val repos: StateFlow<ReposUi> =
		combine(env.repos.states, catalogue, adding, env.store.blacklistAlerts, combine(refreshing, selectedRepo) { a, b -> a to b }) { states, cat, add, alerts, rb ->
			val (busy, selRepo) = rb
			val have = states.map { it.repo.url }.toSet()
			ReposUi(
				repos = states,
				suggestions = SuggestedRepos.list.filter { it.url !in have },
				catalogue = if (cat is CatalogueUi.Ready) cat.copy(repos = cat.repos.filter { it.url !in have }) else cat,
				adding = add,
				refreshing = busy || states.any { it.loading },
				blacklistAlerts = alerts,
				nowMillis = env.clockMillis(),
				selectedUrl = selRepo
			)
		}.stateIn(scope, SharingStarted.Eagerly, ReposUi())

	val browse: StateFlow<BrowseUi> =
		combine(scopedEntries, query, repoFilter, env.store.view, combine(env.repos.states, refreshing, selectedId) { a, b, c -> Triple(a, b, c) }) { entries, q, filter, prefs, aux ->
			val (states, busy, selected) = aux
			val stale = states.filter { it.repo.enabled && it.stale }
			BrowseUi(
				entries = Catalog.view(entries, q, prefs),
				total = entries.size,
				query = q,
				repoFilter = filter,
				repoChoices = states.map { it.repo },
				prefs = prefs,
				refreshing = busy || states.any { it.loading },
				staleAge = stale.minOfOrNull { it.repo.fetchedAtMillis }?.let { Format.ago(env.clockMillis(), it) },
				failedRepos = states.count { it.repo.enabled && it.error != null && it.index == null },
				selectedId = selected
			)
		}.stateIn(scope, SharingStarted.Eagerly, BrowseUi())

	val page: StateFlow<ModulePageUi?> = combine(
		selectedId, allEntries, root, env.feed.installedModules, env.store.ignored
	) { id, entries, rootInfo, installed, ignored ->
		val entry = entries.firstOrNull { it.id == id } ?: return@combine null
		Triple(entry, Compat.check(entry.module, env.device, rootInfo, installed.map { it.id }.toSet()), id in ignored)
	}.let { base ->
		combine(base, readme, changelog, combine(install, queued, env.feed.installs) { i, q, l -> Triple(i, q, l) }) { b, doc, log, iql ->
			val (inst, q, ledger) = iql
			b?.let { (entry, report, muted) ->
				// "Installing…" lasts until the Modules console is done with the module, not until the page is left.
				val shown = if (inst is InstallUi.Started && ledger[entry.id] != InstallStep.Installing) InstallUi.Idle else inst
				ModulePageUi(entry, report, doc, muted, q.any { it.id == entry.id }, log, shown, env.clockMillis(), env.engine.id)
			}
		}
	}.stateIn(scope, SharingStarted.Eagerly, null)

	val queue: StateFlow<QueueUi> = combine(
		env.feed.available, queued, progress, running,
		combine(env.feed.status, env.store.blacklistAlerts, env.feed.installedModules, blocking, combine(selectedUpdate, updateDoc, env.feed.installs) { a, b, c -> Triple(a, b, c) }) { s, alerts, installed, black, sel ->
			QueueAux(s, alerts, installed, black, sel.first, sel.second, sel.third)
		}
	) { available, adds, prog, busy, aux ->
		val (status, alerts, installed, black, selId, doc, ledger) = aux
		// The install ledger (what the Modules console is doing) outranks the download progress of the same row.
		fun progressOf(id: String): ItemProgress? = when (val s = ledger[id]) {
			InstallStep.Installing -> ItemProgress.Installing
			is InstallStep.Failed -> ItemProgress.Failed(s.reason)
			null -> prog[id]
		}
		fun row(u: AvailableUpdate) = QueueRow(
			u.module.id, u.module.name.ifBlank { u.module.id }, u.module.version, u.version, QueueKind.UPDATE,
			u.sourceName, blacklisted = u.blocked || u.module.id in black, progress = progressOf(u.module.id),
			needsApproval = u.needsApproval
		)
		QueueUi(
			flagged = if (alerts) installed.mapNotNull { m -> black[m.id]?.let { Flagged(m.id, m.name.ifBlank { m.id }, it.notes.orEmpty()) } } else emptyList(),
			updates = available.filter { !it.ignored && !it.needsApproval }.map(::row),
			approvals = available.filter { !it.ignored && it.needsApproval }.map(::row),
			muted = available.filter { it.ignored }.map(::row),
			added = adds.map { QueueRow(it.id, it.name, "", it.version, QueueKind.ADDED, blacklisted = it.id in black, progress = progressOf(it.id)) },
			rebootPending = installed.filter { it.pendingUpdate && !it.pendingRemove }.map { it.name.ifBlank { it.id } },
			running = busy || ledger.values.any { it == InstallStep.Installing },
			checking = status.checking,
			lastCheckedMillis = status.lastCheckedMillis,
			failures = status.failures,
			nowMillis = env.clockMillis(),
			selectedId = selId,
			changelog = doc
		)
	}.stateIn(scope, SharingStarted.Eagerly, QueueUi())

	init {
		scope.launch {
			(env.engine.status() as? Outcome.Ok)?.value?.let {
				root.value = RootInfo(env.engine.id, it.version, it.versionCode, it.installed)
			}
		}
		scope.launch(Dispatchers.IO) { cleanDownloads() }
		// A hand-made queue row leaves the queue once its install finished well; a failed one stays, with its reason.
		scope.launch {
			var installing = emptySet<String>()
			env.feed.installs.collect { steps ->
				val finished = installing.filter { it !in steps }.toSet()
				if (finished.isNotEmpty()) queued.update { list -> list.filter { it.id !in finished } }
				installing = steps.filterValues { it == InstallStep.Installing }.keys
			}
		}
		scope.launch {
			env.feed.loadSaved()
			refresh()
		}
	}

	// Browse

	fun setQuery(text: String) {
		query.value = text
	}

	fun setRepoFilter(url: String?) {
		repoFilter.value = url
	}

	fun updateView(change: (ViewPrefs) -> ViewPrefs) {
		scope.launch { env.store.updateView(change) }
	}

	fun refresh(force: Boolean = false) {
		if (refreshing.value) return
		refreshing.value = true
		scope.launch {
			try {
				env.feed.refresh(force)
			} finally {
				refreshing.value = false
			}
		}
	}

	// Repositories

	fun addRepo(input: String) {
		if (adding.value) return
		adding.value = true
		scope.launch {
			try {
				when (val r = env.repos.add(input)) {
					is Outcome.Ok -> {
						say("Added ${r.value.title}")
						env.feed.refresh()
					}
					is Outcome.Err -> say(r.error.message)
				}
			} finally {
				adding.value = false
			}
		}
	}

	fun removeRepo(url: String) {
		scope.launch {
			env.repos.remove(url)
			if (repoFilter.value == url) repoFilter.value = null
		}
	}

	fun setRepoEnabled(url: String, enabled: Boolean) {
		scope.launch { env.repos.setEnabled(url, enabled) }
	}

	fun refreshRepo(url: String) {
		scope.launch { env.repos.refresh(url, force = true) }
	}

	fun openCatalogue() {
		if (catalogue.value is CatalogueUi.Loading) return
		catalogue.value = CatalogueUi.Loading
		scope.launch {
			catalogue.value = when (val r = env.repos.catalogue()) {
				is Outcome.Ok -> CatalogueUi.Ready(r.value)
				is Outcome.Err -> CatalogueUi.Failed(r.error.message)
			}
		}
	}

	fun closeCatalogue() {
		catalogue.value = CatalogueUi.Closed
	}

	fun setBlacklistAlerts(on: Boolean) {
		scope.launch { env.store.setBlacklistAlerts(on) }
	}

	fun openUrl(url: String) {
		if (Urls.parse(url, env.policy) != null) env.openUrl(url)
	}

	// Detail panes of Repos and Updates

	fun selectRepo(url: String?) {
		selectedRepo.value = url
	}

	/** Picks a row of the update queue and reads that version's changelog. */
	fun selectUpdate(id: String?) {
		selectedUpdate.value = id
		updateJob?.cancel()
		updateDoc.value = DocState.None
		val q = queue.value
		val url = (q.updates + q.approvals + q.added + q.muted).firstOrNull { it.id == id }?.version?.changelog
		if (!url.isNullOrBlank()) {
			updateDoc.value = DocState.Loading
			updateJob = scope.launch { updateDoc.value = loadDoc(url) }
		}
	}

	// Module page

	fun open(id: String?) {
		selectedId.value = id
		install.value = InstallUi.Idle
		changelog.value = null
		docJob?.cancel()
		changelogJob?.cancel()
		readme.value = DocState.None
		val url = allEntries.value.firstOrNull { it.id == id }?.module?.readme
		if (id != null && !url.isNullOrBlank()) {
			readme.value = DocState.Loading
			docJob = scope.launch { readme.value = loadDoc(url) }
		}
	}

	fun showChangelog(version: VersionItem) {
		changelogJob?.cancel()
		if (version.changelog.isBlank()) {
			changelog.value = ChangelogUi(version, DocState.Failed("This version has no changelog"))
			return
		}
		changelog.value = ChangelogUi(version, DocState.Loading)
		changelogJob = scope.launch { changelog.value = ChangelogUi(version, loadDoc(version.changelog)) }
	}

	fun hideChangelog() {
		changelogJob?.cancel()
		changelog.value = null
	}

	fun setIgnored(id: String, ignored: Boolean) {
		scope.launch { env.store.setIgnored(id, ignored) }
	}

	private suspend fun loadDoc(url: String): DocState {
		val raw = ReadmeUrl.toRaw(url)
		return when (val r = Http.text(env.client, raw, Http.MAX_SMALL_BYTES)) {
			is Outcome.Ok -> {
				val text = if (ReadmeUrl.looksLikeHtml(r.value.text)) Html.toText(r.value.text) else r.value.text
				DocState.Ready(Markdown.parse(text))
			}
			is Outcome.Err -> DocState.Failed(r.error.message)
		}
	}

	// Single install

	/** Starts an install: asks first. Blacklisted modules cannot be installed. */
	fun requestInstall(version: VersionItem) {
		val p = page.value ?: return
		if (p.entry.blacklisted != null) return
		install.value = InstallUi.Confirm(version, p.report)
	}

	fun cancelInstall() {
		downloadJob?.cancel()
		install.value = InstallUi.Idle
	}

	/** After the user confirmed: download (or reuse an earlier download), then show the fingerprint. */
	fun confirmInstall() {
		val state = install.value as? InstallUi.Confirm ?: return
		startDownload(state.version)
	}

	/** After a failed download: the same step again. A file that arrived intact earlier is not fetched twice. */
	fun retryInstall() {
		val v = (install.value as? InstallUi.Failed)?.retry ?: return
		startDownload(v)
	}

	private fun startDownload(v: VersionItem) {
		val p = page.value ?: return
		install.value = InstallUi.Downloading(v, 0, v.size ?: -1)
		downloadJob?.cancel()
		downloadJob = scope.launch {
			install.value = when (val r = env.artifacts.obtain(p.entry.id, v.version, v.zipUrl, confirmHere = true) { done, total -> install.value = InstallUi.Downloading(v, done, total) }) {
				is Outcome.Ok -> InstallUi.Ready(v, r.value.bytes, r.value.sha256)
				is Outcome.Err -> InstallUi.Failed(r.error.message, retry = v)
			}
		}
	}

	/** Hands the downloaded file to the Modules console. */
	fun handOff() {
		val p = page.value ?: return
		val state = install.value as? InstallUi.Ready ?: return
		val v = state.version
		val file = ArtifactCache.file(env.downloadDir, p.entry.id, v.version, v.zipUrl)
		install.value = InstallUi.Started(v)
		env.feed.installStarted(p.entry.id)
		say("Installing ${p.entry.module.name}", "View", env.onOpenConsole)
		// The repository this page came from is trusted for the module when nothing is trusted for it yet.
		val installedCode = if (p.entry.hasUpdate) p.entry.installed?.versionCode else null
		scope.launch {
			val reason = handOffFile(p.entry.id, file, "${p.entry.module.name} ${shortVersion(v.version)}", state.sha256, v.zipUrl, p.entry.repoUrl, installedCode, v.versionCode)
			if (reason != null) install.value = InstallUi.Failed(reason, retry = v.takeIf { reason.startsWith(CHANGED) })
		}
	}

	/**
	 * Hands [file] on only while its bytes are still the ones that were fingerprinted, and only when the zip's own
	 * `module.prop` is for module [id] (and, for an update given with [installedCode], is newer than what is
	 * installed: an offer whose zip is not newer is recorded as overstated and leaves the list). Null when the
	 * file went to the Modules console; otherwise the reason it did not. [origin] becomes a trusted source of
	 * [id] when none is trusted yet.
	 */
	private suspend fun handOffFile(
		id: String, file: File, label: String, sha256: String, zipUrl: String, origin: String?,
		installedCode: Int? = null, offeredCode: Long = -1
	): String? {
		val intact = withContext(Dispatchers.IO) { file.isFile && ZipDownloader.sha256Hex(file) == sha256 }
		if (!intact) {
			env.feed.clearInstall(id)
			return "$CHANGED; download it again"
		}
		val refusal = withContext(Dispatchers.IO) { ZipInspect.refusal(ZipInspect.identity(file), id, installedCode) }
		if (refusal != null) {
			if (installedCode != null && offeredCode >= 0) env.store.markOverstated(id, zipUrl, offeredCode)
			env.feed.clearInstall(id)
			return refusal
		}
		env.audit.append(AuditEntry(env.clockMillis(), SOURCE, "install module", id, "sha256 $sha256 from $zipUrl"))
		if (origin != null && env.store.origins.first()[id].isNullOrEmpty()) env.store.trustOrigin(id, origin)
		env.feed.installStarted(id)
		env.onInstallZip(file, label, id)
		return null
	}

	// Queue

	fun queueAdd(entry: CatalogEntry, version: VersionItem) {
		if (entry.blacklisted != null) return
		queued.update { list -> if (list.any { it.id == entry.id }) list else list + QueuedAdd(entry.id, entry.module.name, version, entry.repoUrl.takeIf { entry.installed == null }.orEmpty()) }
	}

	fun queueRemove(id: String) {
		queued.update { list -> list.filter { it.id != id } }
		progress.update { it - id }
	}

	/** Downloads every shown newer version, then installs them one after another. Modules only. */
	fun updateAll() = runBatch(queue.value.updates)

	fun updateOne(id: String) = runBatch(queue.value.updates.filter { it.id == id })

	/**
	 * The user compared the fingerprint of an update whose source published no checksum and accepts it.
	 * Every path may now use that exact file, so the update goes ahead from the cached download.
	 */
	fun confirmDigest(id: String) {
		val row = queue.value.updates.firstOrNull { it.id == id } ?: return
		val waiting = row.progress as? ItemProgress.NeedsConfirm ?: return
		env.artifacts.confirm(row.version.zipUrl, waiting.sha256)
		updateOne(id)
	}

	fun installAdded() = runBatch(queue.value.added)

	/** The user trusts the repository behind an unapproved update for that module from now on. */
	fun approveSource(id: String) {
		val u = env.feed.available.value.firstOrNull { it.module.id == id && it.needsApproval } ?: return
		scope.launch { env.store.trustOrigin(id, u.repoUrl) }
	}

	/**
	 * Downloads (or reuses) each row's zip, then hands them to the Modules console one after another.
	 * A module whose zip is already with the console is skipped, so a second tap cannot queue it twice.
	 * Each row ends as "Installing" (the console reports back through [UpdateFeed.installFinished]) or as a
	 * failure with its reason; a failed row keeps its downloaded file, so the next try starts at the failed step.
	 */
	private fun runBatch(rows: List<QueueRow>) {
		val inConsole = env.feed.installs.value.filterValues { it == InstallStep.Installing }.keys
		val todo = rows.filter { !it.blacklisted && it.id !in inConsole }
		if (todo.isEmpty() || !running.compareAndSet(false, true)) return
		progress.value = todo.associate { it.id to ItemProgress.Waiting }
		todo.forEach { env.feed.clearInstall(it.id) }
		scope.launch {
			try {
				val ready = ArrayList<Pair<QueueRow, Artifact>>()
				var failed = 0
				val reasons = ArrayList<String>()
				for (row in todo) {
					val v = row.version
					progress.update { it + (row.id to ItemProgress.Downloading(0, v.size ?: -1)) }
					when (val r = env.artifacts.obtain(row.id, v.version, v.zipUrl) { done, total -> progress.update { it + (row.id to ItemProgress.Downloading(done, total)) } }) {
						is Outcome.Ok -> {
							progress.update { it + (row.id to ItemProgress.Done(r.value.sha256, r.value.reused)) }
							ready += row to r.value
						}
						is Outcome.Err -> {
							failed++
							reasons += r.error.message
							val unconfirmed = env.artifacts.awaitingConfirmation(v.zipUrl)
							progress.update { it + (row.id to if (unconfirmed != null) ItemProgress.NeedsConfirm(unconfirmed) else ItemProgress.Failed(r.error.message)) }
						}
					}
				}
				val handed = ArrayList<String>()
				for ((row, artifact) in ready) {
					val origin = if (row.kind == QueueKind.ADDED) queued.value.firstOrNull { it.id == row.id }?.repoUrl?.takeIf { it.isNotBlank() } else null
					val installedCode = if (row.kind == QueueKind.UPDATE) env.feed.installedModules.value.firstOrNull { it.id == row.id }?.versionCode else null
					val reason = handOffFile(row.id, artifact.file, "${row.name} ${shortVersion(row.version.version)}", artifact.sha256, row.version.zipUrl, origin, installedCode, row.version.versionCode)
					if (reason != null) {
						failed++
						reasons += reason
						progress.update { it + (row.id to ItemProgress.Failed(reason)) }
						continue
					}
					handed += row.name
					// From here the install ledger (Installing, then done or Failed) speaks for this row.
					progress.update { it - row.id }
				}
				when {
					failed == 0 && handed.isEmpty() -> {}
					failed == 0 -> say(if (handed.size == 1) "Installing ${handed[0]}" else "Installing ${handed.size} modules", "View", env.onOpenConsole)
					handed.isEmpty() -> say(if (failed == 1) "Nothing was installed: ${reasons.single()}" else "Nothing was installed: $failed failed. The list shows why")
					else -> say("$failed of ${todo.size} failed. The rest is installing", "View", env.onOpenConsole)
				}
			} finally {
				running.value = false
			}
		}
	}

	fun dismissMessage() {
		_message.value = null
	}

	private fun say(text: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
		_message.value = Notice(text, actionLabel, onAction)
	}

	/** Downloads are kept a day so a retry can reuse them; the Xposed APK folder is swept with the rest. */
	private fun cleanDownloads() {
		val cutoff = env.clockMillis() - 24L * 3600 * 1000
		env.downloadDir.walkTopDown().forEach { if (it.isFile && it.lastModified() < cutoff) it.delete() }
	}

	override fun onCleared() {
		scope.coroutineContext[Job]?.cancel()
	}

	companion object {
		const val SOURCE = "discover"
		private const val CHANGED = "The downloaded file changed"

		fun factory(env: DiscoverEnvironment): ViewModelProvider.Factory = viewModelFactory {
			initializer { DiscoverViewModel(env, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
		}
	}
}
