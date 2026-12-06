package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.Update
import okhttp3.CacheControl
import okhttp3.OkHttpClient

/** A module's own `updateJson` (Magisk and MMRL share this shape). */
@Serializable
data class UpdateJson(
	val version: String = "",
	val versionCode: Long = 0,
	val zipUrl: String = "",
	val size: Long? = null,
	val changelog: String = ""
) {
	/** As a version item, or null when the zip address is not https. A changelog that is not an https link is dropped. */
	fun toVersionItem(policy: UrlPolicy = UrlPolicy.HTTPS_ONLY): VersionItem? {
		if (Urls.parse(zipUrl, policy) == null) return null
		val log = changelog.takeIf { Urls.parse(it, policy) != null && "/blob/" !in it }.orEmpty()
		return VersionItem(0.0, version, versionCode, zipUrl, size, log)
	}

	companion object {
		fun parse(text: String, policy: UrlPolicy = UrlPolicy.HTTPS_ONLY): VersionItem? = try {
			RepoJson.json.decodeFromString(serializer(), text).toVersionItem(policy)
		} catch (e: Exception) {
			null
		}
	}
}

enum class UpdateSource { REPOSITORY, MODULE }

/**
 * A newer version than the installed one. [ignored] updates are listed apart and not counted.
 * [needsApproval]: a repository offers it that the user has not yet trusted for this module (an
 * installed module's repository is pinned the first time it is installed from there). It is
 * shown for approval and never installable until [repoUrl] is approved. [blocked]: the module is
 * on the blacklist, so the update is never offered to the Modules feature.
 */
data class AvailableUpdate(
	val module: Module,
	val version: VersionItem,
	val source: UpdateSource,
	/** Repository name, or empty when it came from the module's own `updateJson`. */
	val sourceName: String = "",
	val ignored: Boolean = false,
	val repoUrl: String = "",
	val needsApproval: Boolean = false,
	val blocked: Boolean = false
) {
	/** True when the update may be installed without a further decision. */
	val installable: Boolean get() = !ignored && !needsApproval && !blocked

	/** The shape the Modules feature shows: installed and newer version, and the zip to fetch. */
	val update: Update get() = Update(current = module.version, latest = version.version, url = version.zipUrl)
}

/** The version a repository offers for a module. */
data class RepoOffer(val version: VersionItem, val repoName: String, val repoUrl: String = "")

object UpdateMerge {
	/**
	 * Newest https zip per module id and repository, from [states] (enabled repositories only), in
	 * repository order. A repository can only claim a module id; whether an installed module
	 * trusts it is decided by [merge].
	 */
	fun repoOffers(states: List<RepoState>, policy: UrlPolicy = UrlPolicy.HTTPS_ONLY): Map<String, List<RepoOffer>> {
		val all = LinkedHashMap<String, MutableList<RepoOffer>>()
		for (s in states) {
			if (!s.repo.enabled) continue
			for (m in s.index?.modules.orEmpty()) {
				val v = m.versions.filter { Urls.parse(it.zipUrl, policy) != null }.maxByOrNull { it.versionCode } ?: continue
				val list = all.getOrPut(m.id) { ArrayList() }
				if (list.none { it.repoUrl == s.repo.url }) list += RepoOffer(v, s.repo.title, s.repo.url)
			}
		}
		return all
	}

	/**
	 * Which installed modules have a newer version. A repository's version counts only when it is
	 * the repository the module is pinned to in [origins] (module id to repository address).
	 * Against the module's own `updateJson` version the higher version code wins, and on a tie the
	 * module's own wins (the author's word). Any other repository's newer version is returned
	 * with [AvailableUpdate.needsApproval] and only when nothing trusted is newer. Nothing counts
	 * unless its code is higher than the installed one. Modules marked for removal and modules with
	 * no known version code are skipped. Modules in [blocked] are flagged, never dropped.
	 */
	fun merge(
		installed: List<Module>,
		repo: Map<String, List<RepoOffer>>,
		own: Map<String, VersionItem>,
		ignored: Set<String>,
		origins: Map<String, String> = emptyMap(),
		blocked: Set<String> = emptySet()
	): List<AvailableUpdate> = installed.mapNotNull { m ->
		if (m.pendingRemove || m.versionCode < 0) return@mapNotNull null
		val pin = origins[m.id]
		val newer = repo[m.id].orEmpty().filter { it.version.versionCode > m.versionCode }
		val fromRepo = newer.filter { pin != null && it.repoUrl == pin }.maxByOrNull { it.version.versionCode }
		val foreign = newer.filter { pin == null || it.repoUrl != pin }.maxByOrNull { it.version.versionCode }
		val fromOwn = own[m.id]?.takeIf { it.versionCode > m.versionCode }
		val pick = when {
			fromRepo == null && fromOwn == null ->
				foreign?.let { AvailableUpdate(m, it.version, UpdateSource.REPOSITORY, it.repoName, repoUrl = it.repoUrl, needsApproval = true) }
					?: return@mapNotNull null
			fromRepo == null -> AvailableUpdate(m, fromOwn!!, UpdateSource.MODULE)
			fromOwn == null -> AvailableUpdate(m, fromRepo.version, UpdateSource.REPOSITORY, fromRepo.repoName, repoUrl = fromRepo.repoUrl)
			fromOwn.versionCode >= fromRepo.version.versionCode -> AvailableUpdate(m, fromOwn, UpdateSource.MODULE)
			else -> AvailableUpdate(m, fromRepo.version, UpdateSource.REPOSITORY, fromRepo.repoName, repoUrl = fromRepo.repoUrl)
		}
		pick.copy(ignored = m.id in ignored, blocked = m.id in blocked)
	}
}

/** What the feed is doing and when it last finished a check. */
data class FeedStatus(val checking: Boolean = false, val lastCheckedMillis: Long = 0, val failures: Int = 0)

/**
 * Updates for installed modules, from the repositories and each module's own `updateJson`.
 * The app passes [updates] to the Modules feature and calls [refresh] on start and on its timer.
 * Muted modules (MM-22), blacklisted modules and updates from an unapproved repository never appear
 * in [updates]; they stay in [available] flagged.
 */
class UpdateFeed(
	private val engine: RootEngine,
	private val repos: RepoService,
	private val store: DiscoverStore,
	private val client: OkHttpClient,
	scope: CoroutineScope,
	private val clockMillis: () -> Long = System::currentTimeMillis,
	private val policy: UrlPolicy = UrlPolicy.HTTPS_ONLY
) {
	private val installed = MutableStateFlow<List<Module>>(emptyList())
	private val own = MutableStateFlow<Map<String, VersionItem>>(emptyMap())
	private val _status = MutableStateFlow(FeedStatus())
	private val limit = Semaphore(6)

	val status: StateFlow<FeedStatus> = _status

	/** Installed modules as of the last read. */
	val installedModules: StateFlow<List<Module>> = installed

	/** Every newer version found, muted ones included. */
	val available: StateFlow<List<AvailableUpdate>> =
		combine(
			installed, repos.states, own,
			combine(store.ignored, store.origins, repos.blacklist) { muted, origins, black -> Triple(muted, origins, black.keys) }
		) { modules, states, ownVersions, (muted, origins, black) ->
			UpdateMerge.merge(modules, UpdateMerge.repoOffers(states, policy), ownVersions, muted, origins, black)
		}.stateIn(scope, SharingStarted.Eagerly, emptyList())

	/**
	 * Module id to its update. The only list the Modules feature installs from: no muted modules,
	 * no blacklisted modules and no update from a repository the user has not approved.
	 */
	val updates: StateFlow<Map<String, Update>> =
		available.map { list -> list.filter { it.installable }.associate { it.module.id to it.update } }
			.stateIn(scope, SharingStarted.Eagerly, emptyMap())

	/** Reads the installed modules and the saved repository copies; no network. */
	suspend fun loadSaved() {
		reloadInstalled()
		repos.loadSaved()
	}

	/** Checks everything again. [force] skips the HTTP cache. */
	suspend fun refresh(force: Boolean = false) {
		_status.update { it.copy(checking = true) }
		reloadInstalled()
		coroutineScope {
			val repoJob = async { repos.refresh(force = force) }
			val ownJob = async { fetchOwn(force) }
			repoJob.await()
			ownJob.await()
		}
	}

	private suspend fun reloadInstalled() {
		(engine.modules() as? Outcome.Ok)?.let { installed.value = it.value }
	}

	private suspend fun fetchOwn(force: Boolean) {
		val wanted = installed.value.filter { !it.updateJson.isNullOrBlank() && Urls.parse(it.updateJson!!, policy) != null }
		var failures = 0
		val results = coroutineScope {
			wanted.map { m ->
				async {
					limit.withPermit {
						val r = Http.text(client, m.updateJson!!, Http.MAX_SMALL_BYTES, if (force) CacheControl.FORCE_NETWORK else null)
						val item = (r as? Outcome.Ok)?.let { UpdateJson.parse(it.value.text, policy) }
						m.id to item
					}
				}
			}.awaitAll()
		}
		val found = HashMap<String, VersionItem>()
		for ((id, item) in results) if (item != null) found[id] = item else failures++
		own.value = found
		_status.value = FeedStatus(checking = false, lastCheckedMillis = clockMillis(), failures = failures)
	}
}
