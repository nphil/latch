package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.Update
import okhttp3.CacheControl
import okhttp3.OkHttpClient

/** How long a finished install waits for the lists to catch up with the fresh module read before the row is released. */
private const val CATCH_UP_MILLIS = 2_000L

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
	 * one of the repositories the module trusts in [origins] (module id to repository addresses).
	 * Against the module's own `updateJson` version the higher version code wins, and on a tie the
	 * module's own wins (the author's word). Any other repository's newer version is returned
	 * with [AvailableUpdate.needsApproval] and only when nothing trusted is newer. Nothing counts
	 * unless its code is higher than the installed one, and a release in [overstated] (see
	 * [overstatedKey]) never counts. Modules marked for removal and modules with no known version
	 * code are skipped. Modules in [blocked] are flagged, never dropped.
	 */
	fun merge(
		installed: List<Module>,
		repo: Map<String, List<RepoOffer>>,
		own: Map<String, VersionItem>,
		ignored: Set<String>,
		origins: Map<String, Set<String>> = emptyMap(),
		blocked: Set<String> = emptySet(),
		overstated: Set<String> = emptySet()
	): List<AvailableUpdate> = installed.mapNotNull { m ->
		if (m.pendingRemove || m.versionCode < 0) return@mapNotNull null
		val trusted = origins[m.id].orEmpty()
		fun counts(v: VersionItem) = v.versionCode > m.versionCode && overstatedKey(m.id, v.zipUrl, v.versionCode) !in overstated
		val newer = repo[m.id].orEmpty().filter { counts(it.version) }
		val fromRepo = newer.filter { it.repoUrl in trusted }.maxByOrNull { it.version.versionCode }
		val foreign = newer.filter { it.repoUrl !in trusted }.maxByOrNull { it.version.versionCode }
		val fromOwn = own[m.id]?.takeIf { counts(it) }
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

	/**
	 * The updates the extra sources (see [UpdateFeed.addSource]) offer for installed modules that [taken] does
	 * not already cover. A source knows the version it found, not a version code, so an offer counts while the
	 * module's own `module.prop` version differs from it ([sameVersion]): a pending-reboot install already
	 * reports the new version and so counts as installed. The offer carries version code 0 (unknown). Its origin
	 * is the project's GitHub page when the zip lives on GitHub, else the zip's host. An untrusted source's offer
	 * waits for approval of that origin, as a repository's does. A release in [overstated] (key with code 0) is skipped.
	 */
	fun extraUpdates(
		installed: List<Module>,
		sources: List<SourceOffers>,
		taken: Set<String>,
		ignored: Set<String>,
		origins: Map<String, Set<String>> = emptyMap(),
		blocked: Set<String> = emptySet(),
		overstated: Set<String> = emptySet(),
		policy: UrlPolicy = UrlPolicy.HTTPS_ONLY
	): List<AvailableUpdate> {
		val out = ArrayList<AvailableUpdate>()
		val seen = HashSet(taken)
		for (s in sources) for ((id, u) in s.offers) {
			if (id in seen) continue
			val m = installed.firstOrNull { it.id == id } ?: continue
			if (m.pendingRemove || sameVersion(m.version, u.latest) || Urls.parse(u.url, policy) == null) continue
			if (overstatedKey(id, u.url, 0) in overstated) continue
			val (name, address) = project(u.url, s.name) ?: continue
			seen += id
			out += AvailableUpdate(
				m, VersionItem(version = u.latest, zipUrl = u.url), UpdateSource.REPOSITORY, name, repoUrl = address,
				needsApproval = !s.trusted && address !in origins[id].orEmpty(), ignored = id in ignored, blocked = id in blocked
			)
		}
		return out
	}

	/** True when two version names are the same release; a leading "v" and letter case do not matter. */
	fun sameVersion(a: String, b: String): Boolean = a.trim().removePrefix("v").removePrefix("V").equals(b.trim().removePrefix("v").removePrefix("V"), ignoreCase = true)

	private val GITHUB_PROJECT = Regex("^https://github\\.com/([^/]+)/([^/]+)/")

	/** Name and address of the project a zip comes from: `owner/repo` on GitHub, else [sourceName] at the zip's host. */
	private fun project(zipUrl: String, sourceName: String): Pair<String, String>? {
		GITHUB_PROJECT.find(zipUrl)?.let { return "${it.groupValues[1]}/${it.groupValues[2]}" to "https://github.com/${it.groupValues[1]}/${it.groupValues[2]}" }
		val host = runCatching { java.net.URI(zipUrl).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
		return sourceName to "https://$host"
	}

	/**
	 * Names one catalogue entry: module, zip address and the version code it claims. A release that was
	 * installed and left the module below that code is stored under this key (see [UpdateFeed.installFinished]).
	 */
	fun overstatedKey(id: String, zipUrl: String, versionCode: Long): String = "$id\u0000$zipUrl\u0000$versionCode"
}

/** What one extra update source (see [UpdateFeed.addSource]) offers now: installed module id to its update. */
class SourceOffers(val name: String, val trusted: Boolean, val offers: Map<String, Update>)

/** Where an update install stands between the hand-off to the console and its result. */
sealed interface InstallStep {
	data object Installing : InstallStep
	data class Failed(val reason: String) : InstallStep
}

private data class Judgement(val muted: Set<String>, val origins: Map<String, Set<String>>, val blocked: Set<String>, val overstated: Set<String>)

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
	private val scope: CoroutineScope,
	private val clockMillis: () -> Long = System::currentTimeMillis,
	private val policy: UrlPolicy = UrlPolicy.HTTPS_ONLY
) {
	private val installed = MutableStateFlow<List<Module>>(emptyList())
	private val own = MutableStateFlow<Map<String, VersionItem>>(emptyMap())
	private val _status = MutableStateFlow(FeedStatus())
	private val limit = Semaphore(6)
	private val steps = MutableStateFlow<Map<String, InstallStep>>(emptyMap())
	private val offered = java.util.concurrent.ConcurrentHashMap<String, VersionItem>()
	private val owners = java.util.concurrent.ConcurrentHashMap<String, String>()
	private class ExtraSource(val name: String, val trusted: Boolean, val offers: StateFlow<Map<String, Update>>, val expected: (suspend (url: String) -> String?)?)

	private val extraSources = MutableStateFlow<List<ExtraSource>>(emptyList())

	@OptIn(ExperimentalCoroutinesApi::class)
	private val extraOffers: Flow<List<SourceOffers>> = extraSources.flatMapLatest { list ->
		if (list.isEmpty()) flowOf(emptyList()) else combine(list.map { s -> s.offers.map { SourceOffers(s.name, s.trusted, it) } }) { it.toList() }
	}

	/** Updates being installed or whose last install failed, by module id. */
	val installs: StateFlow<Map<String, InstallStep>> = steps

	val status: StateFlow<FeedStatus> = _status

	/** Installed modules as of the last read. */
	val installedModules: StateFlow<List<Module>> = installed

	/** Every newer version found, muted ones included. */
	val available: StateFlow<List<AvailableUpdate>> =
		combine(
			installed, repos.states, own,
			combine(store.ignored, store.origins, repos.blacklist, store.overstated) { muted, origins, black, overstated ->
				Judgement(muted, origins, black.keys, overstated)
			},
			extraOffers
		) { modules, states, ownVersions, j, sources ->
			val merged = UpdateMerge.merge(modules, UpdateMerge.repoOffers(states, policy), ownVersions, j.muted, j.origins, j.blocked, j.overstated)
			if (sources.isEmpty()) merged
			else merged + UpdateMerge.extraUpdates(modules, sources, merged.map { it.module.id }.toSet(), j.muted, j.origins, j.blocked, j.overstated, policy)
		}.stateIn(scope, SharingStarted.Eagerly, emptyList())

	/**
	 * Module id to its update. The only list the Modules feature installs from: no muted modules,
	 * no blacklisted modules, no update from a repository the user has not approved, and none that
	 * is being installed right now.
	 */
	val updates: StateFlow<Map<String, Update>> =
		combine(available, steps) { list, st ->
			list.filter { it.installable && st[it.module.id] !is InstallStep.Installing }.associate { it.module.id to it.update }
		}.stateIn(scope, SharingStarted.Eagerly, emptyMap())

	/**
	 * Adds another place updates come from, such as a feature that checks its own modules against GitHub
	 * releases. [updates] maps an installed module id to the update it found (an entry means newer; the source
	 * decides). The offers go through the same pipeline as repository ones: they appear in [available], [updates]
	 * and the Updates list, download through the verified cache, are ledgered by [installStarted] and
	 * [installFinished], and stop being offered once the module reports the new version (a pending-reboot
	 * install counts as installed). [trusted] says the user need not approve the project the zip comes from;
	 * otherwise the update waits for [DiscoverViewModel.approveSource] like any unapproved repository.
	 *
	 * [expectedSha256] is the digest the source published for the zip at a given address, or null when it
	 * published none. Given, it is enforced for every download of that source's zips ([digestFor], used by
	 * [ArtifactStore]): a different hash is refused, and a missing digest waits for the user to confirm the
	 * fingerprint. Left out, the source's zips are not digest-checked here.
	 */
	fun addSource(name: String, updates: Flow<Map<String, Update>>, trusted: Boolean = true, expectedSha256: (suspend (url: String) -> String?)? = null) {
		val state = updates.onEach { offers -> offers.values.forEach { owners[it.url] = name } }.stateIn(scope, SharingStarted.Eagerly, emptyMap())
		extraSources.update { it + ExtraSource(name, trusted, state, expectedSha256) }
	}

	/**
	 * What the source that offered [zipUrl] published about its SHA-256. A zip that never came from a source
	 * with a digest rule is [Digest.Unchecked]. Remembered by address, so a retry after the offer is gone is
	 * still checked.
	 */
	suspend fun digestFor(zipUrl: String): Digest {
		val expected = owners[zipUrl]?.let { name -> extraSources.value.firstOrNull { it.name == name } }?.expected ?: return Digest.Unchecked
		val sha = expected(zipUrl)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return Digest.Missing
		return Digest.Published(sha)
	}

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

	/**
	 * Notes that the zip of [id]'s current update was handed to the console, so the update stops being
	 * offered (and cannot be started twice) until the console reports back through [installFinished].
	 */
	fun installStarted(id: String) {
		available.value.firstOrNull { it.module.id == id }?.let { offered[id] = it.version }
		steps.update { it + (id to InstallStep.Installing) }
	}

	/**
	 * The console finished installing [id]. A success re-reads the installed modules at once, so the
	 * update leaves the lists without a manual refresh. When the module still reports an older version
	 * code than the update promised (the zip holds something else than its catalogue entry says), that
	 * entry is remembered and never offered again: installing it again would change nothing. A failure
	 * keeps the update on the list with [reason], ready for another try.
	 */
	suspend fun installFinished(id: String, ok: Boolean, reason: String? = null) {
		val offer = offered.remove(id) ?: available.value.firstOrNull { it.module.id == id }?.version
		if (!ok) {
			steps.update { it + (id to InstallStep.Failed(reason?.takeIf { r -> r.isNotBlank() } ?: "The install failed")) }
			return
		}
		reloadInstalled()
		val now = installed.value.firstOrNull { it.id == id }
		// The lists follow the re-read a moment later; the row must not flash back as "Update" in between.
		if (now != null) withTimeoutOrNull(CATCH_UP_MILLIS) { available.first { l -> l.firstOrNull { it.module.id == id }?.module?.versionCode.let { c -> c == null || c == now.versionCode } } }
		// A repository entry is overstated when the module's version code stayed below it; an extra source's offer
		// (code 0, unknown) when the module still reports another version than the one offered.
		val stillBelow = offer != null && now != null && (now.versionCode < offer.versionCode || (offer.versionCode == 0L && !UpdateMerge.sameVersion(now.version, offer.version)))
		if (offer != null && stillBelow) {
			store.markOverstated(id, offer.zipUrl, offer.versionCode)
			withTimeoutOrNull(CATCH_UP_MILLIS) { available.first { l -> l.none { it.module.id == id && it.version.zipUrl == offer.zipUrl && it.version.versionCode == offer.versionCode } } }
		}
		steps.update { it - id }
	}

	/** Forgets a failed install's note, as a new attempt starts. */
	fun clearInstall(id: String) {
		steps.update { if (it[id] is InstallStep.Failed) it - id else it }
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
