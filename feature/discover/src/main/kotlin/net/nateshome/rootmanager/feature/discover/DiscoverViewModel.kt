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
	val changelog: DocState
)

/** A module the user lined up to install by hand ("Install all"). */
data class QueuedAdd(val id: String, val name: String, val version: VersionItem)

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
		combine(base, readme, changelog, install, queued) { b, doc, log, inst, q ->
			b?.let { (entry, report, muted) ->
				ModulePageUi(entry, report, doc, muted, q.any { it.id == entry.id }, log, inst, env.clockMillis(), env.engine.id)
			}
		}
	}.stateIn(scope, SharingStarted.Eagerly, null)

	val queue: StateFlow<QueueUi> = combine(
		env.feed.available, queued, progress, running,
		combine(env.feed.status, env.store.blacklistAlerts, env.feed.installedModules, blocking, combine(selectedUpdate, updateDoc) { a, b -> a to b }) { s, alerts, installed, black, sel ->
			QueueAux(s, alerts, installed, black, sel.first, sel.second)
		}
	) { available, adds, prog, busy, aux ->
		val (status, alerts, installed, black, selId, doc) = aux
		fun row(u: AvailableUpdate) = QueueRow(
			u.module.id, u.module.name.ifBlank { u.module.id }, u.module.version, u.version, QueueKind.UPDATE,
			u.sourceName, blacklisted = u.module.id in black, progress = prog[u.module.id]
		)
		QueueUi(
			flagged = if (alerts) installed.mapNotNull { m -> black[m.id]?.let { Flagged(m.id, m.name.ifBlank { m.id }, it.notes.orEmpty()) } } else emptyList(),
			updates = available.filter { !it.ignored }.map(::row),
			muted = available.filter { it.ignored }.map(::row),
			added = adds.map { QueueRow(it.id, it.name, "", it.version, QueueKind.ADDED, blacklisted = it.id in black, progress = prog[it.id]) },
			running = busy,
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
		val url = (q.updates + q.added + q.muted).firstOrNull { it.id == id }?.version?.changelog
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

	/** After the user confirmed: download, then show the fingerprint. */
	fun confirmInstall() {
		val p = page.value ?: return
		val state = install.value as? InstallUi.Confirm ?: return
		val v = state.version
		install.value = InstallUi.Downloading(v, 0, v.size ?: -1)
		downloadJob = scope.launch {
			val file = File(env.downloadDir, ZipDownloader.safeFileName(p.entry.id, v.version, v.versionCode))
			val r = env.downloader.download(v.zipUrl, file) { done, total ->
				install.value = InstallUi.Downloading(v, done, total)
			}
			install.value = when (r) {
				is Outcome.Ok -> InstallUi.Ready(v, r.value.bytes, r.value.sha256)
				is Outcome.Err -> InstallUi.Failed(r.error.message)
			}
		}
	}

	/** Hands the downloaded file to the Modules console. */
	fun handOff() {
		val p = page.value ?: return
		val state = install.value as? InstallUi.Ready ?: return
		val v = state.version
		val file = File(env.downloadDir, ZipDownloader.safeFileName(p.entry.id, v.version, v.versionCode))
		install.value = InstallUi.Started(v)
		say("Installing ${p.entry.module.name}", "View", env.onOpenConsole)
		scope.launch { handOffFile(p.entry.id, file, "${p.entry.module.name} ${shortVersion(v.version)}", state.sha256) }
	}

	private suspend fun handOffFile(id: String, file: File, label: String, sha256: String) {
		env.audit.append(AuditEntry(env.clockMillis(), SOURCE, "install module", id, "sha256 $sha256"))
		env.onInstallZip(file, label)
	}

	// Queue

	fun queueAdd(entry: CatalogEntry, version: VersionItem) {
		if (entry.blacklisted != null) return
		queued.update { list -> if (list.any { it.id == entry.id }) list else list + QueuedAdd(entry.id, entry.module.name, version) }
	}

	fun queueRemove(id: String) {
		queued.update { list -> list.filter { it.id != id } }
		progress.update { it - id }
	}

	/** Downloads every shown newer version, then installs them one after another. Modules only. */
	fun updateAll() = runBatch(queue.value.updates)

	fun updateOne(id: String) = runBatch(queue.value.updates.filter { it.id == id })

	fun installAdded() = runBatch(queue.value.added)

	private fun runBatch(rows: List<QueueRow>) {
		val todo = rows.filter { !it.blacklisted }
		if (todo.isEmpty() || !running.compareAndSet(false, true)) return
		progress.value = todo.associate { it.id to ItemProgress.Waiting }
		scope.launch {
			val ready = ArrayList<Pair<QueueRow, Pair<File, String>>>()
			var failed = 0
			for (row in todo) {
				val v = row.version
				val file = File(env.downloadDir, ZipDownloader.safeFileName(row.id, v.version, v.versionCode))
				// A file already here with the declared size is kept; only its fingerprint is read again.
				val reuse = withContext(Dispatchers.IO) {
					if (file.isFile && (v.size ?: -1) > 0 && file.length() == v.size) ZipDownloader.sha256Hex(file) else null
				}
				if (reuse != null) {
					progress.update { it + (row.id to ItemProgress.Done(reuse, reused = true)) }
					ready += row to (file to reuse)
					continue
				}
				progress.update { it + (row.id to ItemProgress.Downloading(0, v.size ?: -1)) }
				when (val r = env.downloader.download(v.zipUrl, file) { done, total -> progress.update { it + (row.id to ItemProgress.Downloading(done, total)) } }) {
					is Outcome.Ok -> {
						progress.update { it + (row.id to ItemProgress.Done(r.value.sha256)) }
						ready += row to (file to r.value.sha256)
					}
					is Outcome.Err -> {
						failed++
						progress.update { it + (row.id to ItemProgress.Failed(r.error.message)) }
					}
				}
			}
			for ((row, fs) in ready) {
				handOffFile(row.id, fs.first, "${row.name} ${shortVersion(row.version.version)}", fs.second)
				if (row.kind == QueueKind.ADDED) queued.update { list -> list.filter { it.id != row.id } }
			}
			if (failed > 0) say("$failed of ${todo.size} downloads failed")
			else if (ready.isNotEmpty()) say(if (ready.size == 1) "Installing ${ready[0].first.name}" else "Installing ${ready.size} modules", "View", env.onOpenConsole)
			running.value = false
		}
	}

	fun dismissMessage() {
		_message.value = null
	}

	private fun say(text: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
		_message.value = Notice(text, actionLabel, onAction)
	}

	private fun cleanDownloads() {
		val dir = env.downloadDir
		val cutoff = env.clockMillis() - 24L * 3600 * 1000
		dir.listFiles()?.forEach { if (it.isFile && it.lastModified() < cutoff) it.delete() }
	}

	override fun onCleared() {
		scope.coroutineContext[Job]?.cancel()
	}

	companion object {
		const val SOURCE = "discover"

		fun factory(env: DiscoverEnvironment): ViewModelProvider.Factory = viewModelFactory {
			initializer { DiscoverViewModel(env, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
		}
	}
}
