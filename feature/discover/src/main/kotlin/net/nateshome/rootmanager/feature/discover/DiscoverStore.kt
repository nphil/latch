package net.nateshome.rootmanager.feature.discover

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import java.io.File

/** A repository the user added. [name] and the links come from its index once fetched. */
@Serializable
data class Repo(
	val url: String,
	val name: String = "",
	val enabled: Boolean = true,
	val website: String? = null,
	val donate: String? = null,
	val support: String? = null,
	val moduleCount: Int = 0,
	/** When the index was last fetched successfully, epoch millis; 0 = never. */
	val fetchedAtMillis: Long = 0
) {
	/** Name for lists: the repository's own, else its host. */
	val title: String
		get() = name.ifBlank { url.substringAfter("://").substringBefore('/') }
}

enum class SortBy { NAME, UPDATED, SIZE }

/** Modules of these kinds are listed first (MMRL's pin menu). */
enum class Pin { INSTALLED, UPDATABLE, HAS_ROOT }

/** How the module lists look and order (MM-07, MM-09 to MM-11). */
data class ViewPrefs(
	val sort: SortBy = SortBy.UPDATED,
	/** Flips the natural order: A to Z, newest first, largest first. */
	val reverse: Boolean = false,
	val pins: Set<Pin> = setOf(Pin.UPDATABLE),
	/** Detailed rows (cover, long description) instead of compact ones. */
	val detailed: Boolean = false,
	val showIcons: Boolean = true,
	val showCover: Boolean = true,
	val showLicense: Boolean = true,
	val showVerified: Boolean = true
)

/**
 * What this feature remembers: the repositories, the per-module "ignore updates" list, the
 * blacklist-alert switch and the list look. One small DataStore file owned by this module.
 */
class DiscoverStore(private val store: DataStore<Preferences>, private val policy: UrlPolicy = UrlPolicy.HTTPS_ONLY) {
	val repos: Flow<List<Repo>> = store.data.map { readRepos(it) }

	/** Module ids whose updates the user muted. */
	val ignored: Flow<Set<String>> = store.data.map { it[IGNORED].orEmpty() }

	/** Module id to the addresses of the repositories the user trusts for its updates. */
	val origins: Flow<Map<String, Set<String>>> = store.data.map { readOrigins(it) }

	/** Releases that proved to hold an older version than their catalogue entry says; see [UpdateMerge.overstatedKey]. */
	val overstated: Flow<Set<String>> = store.data.map { it[OVERSTATED].orEmpty() }

	/** Warn about modules on the blacklist (MM-39). On by default, as in MMRL. */
	val blacklistAlerts: Flow<Boolean> = store.data.map { it[BLACKLIST_ALERTS] ?: true }

	val view: Flow<ViewPrefs> = store.data.map { readView(it) }

	/** Validates [input] and appends the repository; an address already there is an error, not a copy. */
	suspend fun addRepo(input: String): Outcome<Repo> {
		val url = when (val r = RepoUrl.normalize(input, policy)) {
			is Outcome.Ok -> r.value
			is Outcome.Err -> return r
		}
		var result: Outcome<Repo> = Outcome.Err(OpError.Failed("Not added"))
		store.edit { p ->
			val current = readRepos(p)
			result = if (current.any { it.url == url }) {
				Outcome.Err(OpError.InvalidInput("Already added"))
			} else {
				val repo = Repo(url)
				p[REPOS] = encodeRepos(current + repo)
				Outcome.Ok(repo)
			}
		}
		return result
	}

	suspend fun removeRepo(url: String) {
		store.edit { p -> p[REPOS] = encodeRepos(readRepos(p).filterNot { it.url == url }) }
	}

	/** Changes one repository in place; nothing happens when it was removed meanwhile. */
	suspend fun updateRepo(url: String, change: (Repo) -> Repo) {
		store.edit { p -> p[REPOS] = encodeRepos(readRepos(p).map { if (it.url == url) change(it) else it }) }
	}

	suspend fun setIgnored(moduleId: String, ignored: Boolean) {
		store.edit { p ->
			val now = p[IGNORED].orEmpty()
			p[IGNORED] = if (ignored) now + moduleId else now - moduleId
		}
	}

	/**
	 * Trusts [repoUrl] for updates of [moduleId] from now on. Earlier choices stay: trusting a second
	 * repository does not make the first one ask again.
	 */
	suspend fun trustOrigin(moduleId: String, repoUrl: String) {
		store.edit { p ->
			val all = readOrigins(p)
			p[ORIGINS_V2] = encodeOrigins(all + (moduleId to all[moduleId].orEmpty() + repoUrl))
		}
	}

	/** Remembers that a catalogue entry promised more than its zip holds, so the same entry is not offered again. */
	suspend fun markOverstated(moduleId: String, zipUrl: String, versionCode: Long) {
		store.edit { p -> p[OVERSTATED] = p[OVERSTATED].orEmpty() + UpdateMerge.overstatedKey(moduleId, zipUrl, versionCode) }
	}

	suspend fun setBlacklistAlerts(on: Boolean) {
		store.edit { it[BLACKLIST_ALERTS] = on }
	}

	suspend fun updateView(change: (ViewPrefs) -> ViewPrefs) {
		store.edit { p ->
			val next = change(readView(p))
			p[SORT] = next.sort.name
			p[REVERSE] = next.reverse
			p[PINS] = next.pins.map { it.name }.toSet()
			p[DETAILED] = next.detailed
			p[SHOW_ICONS] = next.showIcons
			p[SHOW_COVER] = next.showCover
			p[SHOW_LICENSE] = next.showLicense
			p[SHOW_VERIFIED] = next.showVerified
		}
	}

	private fun readRepos(p: Preferences): List<Repo> {
		val raw = p[REPOS] ?: return emptyList()
		return try {
			RepoJson.json.decodeFromString(ListSerializer(Repo.serializer()), raw)
		} catch (e: Exception) {
			emptyList()
		}
	}

	/** The older single-repository choices and the newer lists, merged; a module can trust several repositories. */
	private fun readOrigins(p: Preferences): Map<String, Set<String>> {
		val out = LinkedHashMap<String, Set<String>>()
		try {
			p[ORIGINS]?.let { raw ->
				RepoJson.json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), raw).forEach { (id, url) -> out[id] = setOf(url) }
			}
		} catch (e: Exception) {
			// an unreadable old record means no old choices
		}
		try {
			p[ORIGINS_V2]?.let { raw ->
				RepoJson.json.decodeFromString(MapSerializer(String.serializer(), ListSerializer(String.serializer())), raw)
					.forEach { (id, urls) -> out[id] = out[id].orEmpty() + urls }
			}
		} catch (e: Exception) {
			// an unreadable record means no choices; the user is asked again rather than trusted blindly
		}
		return out
	}

	private fun encodeOrigins(map: Map<String, Set<String>>): String =
		RepoJson.json.encodeToString(MapSerializer(String.serializer(), ListSerializer(String.serializer())), map.mapValues { it.value.toList() })

	private fun encodeRepos(list: List<Repo>): String = RepoJson.json.encodeToString(ListSerializer(Repo.serializer()), list)

	private fun readView(p: Preferences): ViewPrefs {
		val d = ViewPrefs()
		return ViewPrefs(
			sort = SortBy.entries.firstOrNull { it.name == p[SORT] } ?: d.sort,
			reverse = p[REVERSE] ?: d.reverse,
			pins = p[PINS]?.mapNotNull { n -> Pin.entries.firstOrNull { it.name == n } }?.toSet() ?: d.pins,
			detailed = p[DETAILED] ?: d.detailed,
			showIcons = p[SHOW_ICONS] ?: d.showIcons,
			showCover = p[SHOW_COVER] ?: d.showCover,
			showLicense = p[SHOW_LICENSE] ?: d.showLicense,
			showVerified = p[SHOW_VERIFIED] ?: d.showVerified
		)
	}

	companion object {
		/** DataStore in [file] (under the app's files dir). Keep one instance per file. */
		fun create(file: File, scope: CoroutineScope, policy: UrlPolicy = UrlPolicy.HTTPS_ONLY): DiscoverStore =
			DiscoverStore(PreferenceDataStoreFactory.create(scope = scope) { file }, policy)

		private val REPOS = stringPreferencesKey("repos")
		private val ORIGINS = stringPreferencesKey("update_origins")
		private val ORIGINS_V2 = stringPreferencesKey("update_origins_v2")
		private val OVERSTATED = stringSetPreferencesKey("overstated_releases")
		private val IGNORED = stringSetPreferencesKey("ignored_updates")
		private val BLACKLIST_ALERTS = booleanPreferencesKey("blacklist_alerts")
		private val SORT = stringPreferencesKey("sort")
		private val REVERSE = booleanPreferencesKey("reverse")
		private val PINS = stringSetPreferencesKey("pins")
		private val DETAILED = booleanPreferencesKey("detailed")
		private val SHOW_ICONS = booleanPreferencesKey("show_icons")
		private val SHOW_COVER = booleanPreferencesKey("show_cover")
		private val SHOW_LICENSE = booleanPreferencesKey("show_license")
		private val SHOW_VERIFIED = booleanPreferencesKey("show_verified")
	}
}

/** A repository the app suggests; adding it is the user's tap. */
data class SuggestedRepo(val name: String, val url: String)

object SuggestedRepos {
	/** MMRL's own demo repository and the community alternative repository. Nothing is added unless the user taps. */
	val list = listOf(
		SuggestedRepo("Googlers Magisk Repo", "https://gr.dergoogler.com/gmr/"),
		SuggestedRepo("Magisk Modules Alt Repo", "https://magisk-modules-alt-repo.github.io/json-v2/")
	)

	/** MMRL's curated catalogue of repositories (MM-05). Fetched only when the user opens it. */
	const val CATALOGUE_URL = "https://mmrl.dev/api/repositories.json"

	/** MMRL's blacklist. Fetched only when blacklist alerts are on and a repository is added. */
	const val BLACKLIST_URL = "https://mmrl.dev/api/blacklist.json"
}
