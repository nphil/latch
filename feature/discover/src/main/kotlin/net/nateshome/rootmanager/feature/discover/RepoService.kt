package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonArray
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import okhttp3.CacheControl
import okhttp3.OkHttpClient

/**
 * One repository as the screens see it. [index] is the last good copy (from the network or the
 * disk cache). [stale] means the newest try failed and [index] is older; [error] says why.
 */
data class RepoState(
	val repo: Repo,
	val index: RepoIndex? = null,
	val loading: Boolean = false,
	val stale: Boolean = false,
	val error: String? = null
)

/** A repository MMRL lists in its catalogue (MM-05). */
@Serializable
data class CatalogueRepo(
	val name: String,
	val url: String,
	val cover: String? = null,
	val description: String? = null,
	@SerialName("modules_count") val modulesCount: Int? = null,
	val timestamp: Double? = null
)

/**
 * Loads repositories: the saved copy first, then the network with the HTTP cache validating
 * against the server (ETag), falling back to the saved copy when the network fails.
 * The last successful fetch time is saved per repository.
 */
class RepoService(
	private val client: OkHttpClient,
	private val store: DiscoverStore,
	scope: CoroutineScope,
	private val clockMillis: () -> Long = System::currentTimeMillis,
	private val policy: UrlPolicy = UrlPolicy.HTTPS_ONLY,
	/** Where MMRL's blacklist is fetched from; null never fetches it. */
	private val blacklistUrl: String? = SuggestedRepos.BLACKLIST_URL
) {
	private val loaded = MutableStateFlow<Map<String, RepoState>>(emptyMap())
	private val globalBlacklist = MutableStateFlow<List<BlacklistEntry>>(emptyList())
	private val limit = Semaphore(4)

	/** Every added repository in order, with its last good index. */
	val states: StateFlow<List<RepoState>> = combine(store.repos, loaded) { repos, map ->
		repos.map { r ->
			val s = map[r.url]
			if (s == null) RepoState(r) else s.copy(repo = r)
		}
	}.stateIn(scope, SharingStarted.Eagerly, emptyList())

	/** Module id to the blacklist entry that warns about it; empty while alerts are off. */
	val blacklist: StateFlow<Map<String, BlacklistEntry>> =
		combine(states, globalBlacklist, store.blacklistAlerts) { states, global, alerts ->
			if (!alerts) emptyMap() else blacklistMap(global + states.flatMap { it.index?.blacklist.orEmpty() })
		}.stateIn(scope, SharingStarted.Eagerly, emptyMap())

	/** Reads every repository from the disk cache only, so lists show at once and offline. */
	suspend fun loadSaved() {
		val repos = store.repos.first()
		coroutineScope { repos.map { r -> async { fetch(r, force = false, cacheOnly = true) } }.awaitAll() }
	}

	/** Refreshes [url], or every enabled repository when null. [force] skips the HTTP cache. */
	suspend fun refresh(url: String? = null, force: Boolean = false) {
		val targets = store.repos.first().filter { (url == null && it.enabled) || it.url == url }
		coroutineScope {
			targets.map { r -> async { limit.withPermit { fetch(r, force, cacheOnly = false) } } }.awaitAll()
		}
		refreshBlacklist(force)
	}

	/** Adds a repository by address and fetches it. A bad address or an unreadable index removes it again. */
	suspend fun add(input: String): Outcome<Repo> {
		val added = store.addRepo(input)
		val repo = (added as? Outcome.Ok)?.value ?: return added
		fetch(repo, force = true, cacheOnly = false)
		val state = loaded.value[repo.url]
		if (state?.index == null) {
			val why = state?.error ?: "Could not read the repository"
			remove(repo.url)
			return Outcome.Err(OpError.Failed(why))
		}
		refreshBlacklist(force = false)
		return Outcome.Ok(store.repos.first().firstOrNull { it.url == repo.url } ?: repo)
	}

	suspend fun remove(url: String) {
		store.removeRepo(url)
		loaded.update { it - url }
		evictIndex(url)
	}

	/** Drops the saved copy of a repository's index from the HTTP cache. */
	private fun evictIndex(url: String) {
		client.cache?.let { cache ->
			val index = RepoUrl.indexUrl(url)
			val it = cache.urls()
			while (it.hasNext()) if (it.next() == index) it.remove()
		}
	}

	suspend fun setEnabled(url: String, enabled: Boolean) {
		store.updateRepo(url) { it.copy(enabled = enabled) }
	}

	/** MMRL's curated list of repositories. Network only; not cached. */
	suspend fun catalogue(): Outcome<List<CatalogueRepo>> {
		val text = when (val r = Http.text(client, SuggestedRepos.CATALOGUE_URL, Http.MAX_SMALL_BYTES, staleOk = true)) {
			is Outcome.Ok -> r.value.text
			is Outcome.Err -> return r
		}
		return try {
			val list = RepoJson.json.parseToJsonElement(text).jsonArray.mapNotNull {
				try {
					RepoJson.json.decodeFromJsonElement(CatalogueRepo.serializer(), it).takeIf { c -> Urls.parse(c.url, policy) != null }
				} catch (e: Exception) {
					null
				}
			}
			Outcome.Ok(list)
		} catch (e: Exception) {
			Outcome.Err(OpError.BadOutput("Not a repository list"))
		}
	}

	private suspend fun fetch(repo: Repo, force: Boolean, cacheOnly: Boolean) {
		if (!cacheOnly) put(repo) { copy(loading = true) }
		val result = Http.text(
			client, RepoUrl.indexUrl(repo.url), Http.MAX_INDEX_BYTES,
			cacheControl = if (force) CacheControl.FORCE_NETWORK else null,
			cacheOnly = cacheOnly
		)
		var index: RepoIndex? = null
		var synced = false
		var reason: String? = null
		when (result) {
			is Outcome.Ok -> when (val parsed = RepoJson.parse(result.value.text)) {
				is Outcome.Ok -> {
					index = parsed.value
					synced = result.value.fromNetwork
				}
				is Outcome.Err -> {
					reason = parsed.error.message
					// An index that cannot be read must not stay in the disk cache to fail again on every start.
					evictIndex(repo.url)
				}
			}
			is Outcome.Err -> reason = result.error.message
		}
		val found = index
		when {
			found != null -> {
				val now = clockMillis()
				put(repo) { copy(index = found, loading = false, stale = !synced && !cacheOnly, error = null) }
				if (synced) {
					store.updateRepo(repo.url) {
						it.copy(
							name = found.name.ifBlank { it.name }, website = found.website, donate = found.donate,
							support = found.support, moduleCount = found.modules.size, fetchedAtMillis = now
						)
					}
				} else if (cacheOnly || repo.name.isBlank()) {
					store.updateRepo(repo.url) { it.copy(name = found.name.ifBlank { it.name }, moduleCount = found.modules.size) }
				}
			}
			cacheOnly -> put(repo) { copy(loading = false) }
			// Keep the old copy on screen; say why the newest try failed.
			else -> put(repo) { copy(loading = false, stale = this.index != null, error = reason ?: "Could not load") }
		}
	}

	private fun put(repo: Repo, change: RepoState.() -> RepoState) {
		loaded.update { map -> map + (repo.url to (map[repo.url] ?: RepoState(repo)).change()) }
	}

	private suspend fun refreshBlacklist(force: Boolean) {
		val url = blacklistUrl ?: return
		if (!store.blacklistAlerts.first() || store.repos.first().isEmpty()) return
		val fetched = Http.text(client, url, Http.MAX_SMALL_BYTES, cacheControl = if (force) CacheControl.FORCE_NETWORK else null)
		val list = (fetched as? Outcome.Ok)?.let { RepoJson.parseBlacklist(it.value.text).getOrNull() } ?: return
		globalBlacklist.value = list
	}

	companion object {
		/** Entries that deserve a warning, by module id. */
		fun blacklistMap(entries: List<BlacklistEntry>): Map<String, BlacklistEntry> =
			entries.filter { it.isWorthWarning }.associateBy { it.id }
	}
}
