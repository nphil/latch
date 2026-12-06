package net.nateshome.rootmanager.feature.engines

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import net.nateshome.rootmanager.core.registry.PluginEntry
import net.nateshome.rootmanager.core.registry.Versions
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Release lists from the GitHub releases API, one per plugin of `engines.json`. A request is
 * conditional (`If-None-Match`): when the saved answer is still current the server sends no body.
 * The last good answer is kept in [cacheDir] so an offline start shows [Feed.Stale] instead of nothing.
 */
class ReleaseFeed(
	private val client: OkHttpClient,
	private val cacheDir: File,
	private val clockMillis: () -> Long = System::currentTimeMillis,
	private val io: CoroutineDispatcher = Dispatchers.IO
) {
	suspend fun load(entry: PluginEntry, channel: UpdateChannel = UpdateChannel.STABLE): Feed =
		withContext(io) { loadBlocking(entry, channel) }

	private fun loadBlocking(entry: PluginEntry, channel: UpdateChannel): Feed {
		if (!entry.releasesUrl.startsWith(API_PREFIX)) return Feed.Offline("Unexpected release address")
		val cached = readCache(entry)
		val request = Request.Builder()
			.url(entry.releasesUrl.withPageSize())
			.header("Accept", "application/vnd.github+json")
			.header("X-GitHub-Api-Version", "2022-11-28")
			.apply { cached?.etag?.let { header("If-None-Match", it) } }
			.build()
		val now = clockMillis()
		return try {
			client.newCall(request).execute().use { response ->
				when {
					response.code == 304 && cached != null -> {
						val releases = parse(cached.body, entry, channel)
						if (releases == null) {
							failure(cached, entry, channel, "Saved release list is unreadable")
						} else {
							writeCache(entry, Cached(cached.etag, now, cached.body))
							Feed.Fresh(releases, now)
						}
					}
					response.isSuccessful -> {
						val body = response.body?.string().orEmpty()
						val releases = parse(body, entry, channel)
						if (releases == null) {
							failure(cached, entry, channel, "Release list could not be read")
						} else {
							writeCache(entry, Cached(response.header("ETag"), now, body))
							Feed.Fresh(releases, now)
						}
					}
					response.code == 403 || response.code == 429 -> failure(cached, entry, channel, "GitHub is limiting requests right now")
					else -> failure(cached, entry, channel, "GitHub answered ${response.code}")
				}
			}
		} catch (e: IOException) {
			failure(cached, entry, channel, "No connection")
		}
	}

	private fun failure(cached: Cached?, entry: PluginEntry, channel: UpdateChannel, reason: String): Feed {
		val releases = cached?.let { parse(it.body, entry, channel) }
		return if (cached != null && releases != null) Feed.Stale(releases, cached.fetchedAtMillis, reason) else Feed.Offline(reason)
	}

	private class Cached(val etag: String?, val fetchedAtMillis: Long, val body: String)

	private fun cacheFile(entry: PluginEntry) =
		File(cacheDir, "release-feed-" + entry.id.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + ".json")

	private fun readCache(entry: PluginEntry): Cached? = try {
		val file = cacheFile(entry)
		if (!file.isFile) null else {
			val o = json.parseToJsonElement(file.readText()).jsonObject
			Cached(o["etag"]?.jsonPrimitive?.contentOrNull, o["fetchedAt"]?.jsonPrimitive?.longOrNull ?: 0L, o["body"]!!.jsonPrimitive.content)
		}
	} catch (e: Exception) {
		null
	}

	private fun writeCache(entry: PluginEntry, c: Cached) {
		try {
			cacheDir.mkdirs()
			val text = JsonObject(
				buildMap {
					c.etag?.let { put("etag", JsonPrimitive(it)) }
					put("fetchedAt", JsonPrimitive(c.fetchedAtMillis))
					put("body", JsonPrimitive(c.body))
				}
			).toString()
			val file = cacheFile(entry)
			val tmp = File(cacheDir, file.name + ".tmp")
			tmp.writeText(text)
			if (!tmp.renameTo(file)) {
				file.delete()
				tmp.renameTo(file)
			}
		} catch (e: IOException) {
			// The cache only speeds up the next start; a failed write loses nothing.
		}
	}

	private fun String.withPageSize() = if ('?' in this) this else "$this?per_page=30"

	companion object {
		private const val API_PREFIX = "https://api.github.com/"
		private val json = Json { ignoreUnknownKeys = true }

		/**
		 * Releases of [entry], newest version first, or null when [body] is not a release list. Drafts
		 * are skipped, and so are pre-releases unless [channel] is [UpdateChannel.BETA] (a pre-release
		 * and its final release of the same number list the final one first); a release counts only with an asset matching the entry's pattern
		 * that is served from the entry's own repository. Debug builds are passed over when a normal one exists.
		 */
		fun parse(body: String, entry: PluginEntry, channel: UpdateChannel = UpdateChannel.STABLE): List<Release>? {
			val array: JsonArray = try {
				json.parseToJsonElement(body) as? JsonArray
			} catch (e: Exception) {
				null
			} ?: return null
			val downloadPrefix = "https://github.com/${entry.repo}/releases/download/"
			val releases = array.mapNotNull { element ->
				val o = element as? JsonObject ?: return@mapNotNull null
				val pre = o.bool("prerelease")
				if (o.bool("draft") || (pre && channel == UpdateChannel.STABLE)) return@mapNotNull null
				val tag = o.str("tag_name") ?: return@mapNotNull null
				val assets = (o["assets"] as? JsonArray).orEmpty().mapNotNull { a ->
					val ao = a as? JsonObject ?: return@mapNotNull null
					val name = ao.str("name") ?: return@mapNotNull null
					val url = ao.str("browser_download_url") ?: return@mapNotNull null
					if (!entry.matchesAsset(name) || !url.startsWith(downloadPrefix)) return@mapNotNull null
					ReleaseAsset(name, url, ao["size"]?.jsonPrimitive?.longOrNull ?: -1L, ao.str("digest"))
				}
				val asset = assets.firstOrNull { !it.name.contains("debug", ignoreCase = true) } ?: assets.firstOrNull()
					?: return@mapNotNull null
				Release(
					tag = tag,
					version = tag.removePrefix("v"),
					title = o.str("name").orEmpty().ifBlank { tag },
					publishedAt = o.str("published_at").orEmpty(),
					notes = o.str("body").orEmpty(),
					asset = asset,
					prerelease = pre
				)
			}
			return releases.sortedWith { a, b ->
				Versions.compare(b.version, a.version).takeIf { it != 0 } ?: a.prerelease.compareTo(b.prerelease)
			}
		}

		private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
		private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
	}
}
