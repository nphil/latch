package net.nateshome.rootmanager.feature.hide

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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** One downloadable release of a hiding module. [sha256] is GitHub's published digest, null when there is none. */
data class HideRelease(
	val tag: String,
	val version: String,
	val assetName: String,
	val url: String,
	val size: Long,
	val sha256: String?
)

/** A release list and how fresh it is. */
data class HideFeed(val releases: List<HideRelease>, val stale: Boolean = false, val error: String? = null) {
	val latest: HideRelease? get() = releases.firstOrNull()
}

/**
 * Stable-channel release lists from the GitHub releases API for the modules of `hide.json`. The same
 * scheme as the engines feed: conditional requests (`If-None-Match`), the last good answer kept in
 * [cacheDir] so an offline start still knows the latest release.
 */
class HideReleaseFeed(
	private val client: OkHttpClient,
	private val cacheDir: File,
	private val clockMillis: () -> Long = System::currentTimeMillis,
	private val io: CoroutineDispatcher = Dispatchers.IO
) {
	suspend fun load(entry: HideModuleEntry): HideFeed = withContext(io) { loadBlocking(entry) }

	private fun loadBlocking(entry: HideModuleEntry): HideFeed {
		if (!entry.releasesUrl.startsWith(API_PREFIX)) return HideFeed(emptyList(), error = "Unexpected release address")
		val cached = readCache(entry)
		val request = Request.Builder()
			.url(if ('?' in entry.releasesUrl) entry.releasesUrl else "${entry.releasesUrl}?per_page=30")
			.header("Accept", "application/vnd.github+json")
			.header("X-GitHub-Api-Version", "2022-11-28")
			.apply { cached?.etag?.let { header("If-None-Match", it) } }
			.build()
		val now = clockMillis()
		return try {
			client.newCall(request).execute().use { response ->
				when {
					response.code == 304 && cached != null -> parse(cached.body, entry)
						?.also { writeCache(entry, Cached(cached.etag, now, cached.body)) }
						?.let { HideFeed(it) } ?: failure(cached, entry, "Saved release list is unreadable")
					response.isSuccessful -> {
						val body = response.body?.string().orEmpty()
						parse(body, entry)?.also { writeCache(entry, Cached(response.header("ETag"), now, body)) }
							?.let { HideFeed(it) } ?: failure(cached, entry, "Release list could not be read")
					}
					response.code == 403 || response.code == 429 -> failure(cached, entry, "GitHub is limiting requests right now")
					else -> failure(cached, entry, "GitHub answered ${response.code}")
				}
			}
		} catch (e: IOException) {
			failure(cached, entry, "No connection")
		}
	}

	private fun failure(cached: Cached?, entry: HideModuleEntry, reason: String): HideFeed {
		val releases = cached?.let { parse(it.body, entry) }
		return if (releases != null) HideFeed(releases, stale = true, error = reason) else HideFeed(emptyList(), error = reason)
	}

	private class Cached(val etag: String?, val fetchedAtMillis: Long, val body: String)

	private fun cacheFile(entry: HideModuleEntry) =
		File(cacheDir, "hide-feed-" + entry.key.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + ".json")

	private fun readCache(entry: HideModuleEntry): Cached? = try {
		val file = cacheFile(entry)
		if (!file.isFile) null else {
			val o = json.parseToJsonElement(file.readText()).jsonObject
			Cached(o["etag"]?.jsonPrimitive?.contentOrNull, o["fetchedAt"]?.jsonPrimitive?.longOrNull ?: 0L, o["body"]!!.jsonPrimitive.content)
		}
	} catch (e: Exception) {
		null
	}

	private fun writeCache(entry: HideModuleEntry, c: Cached) {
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

	companion object {
		private const val API_PREFIX = "https://api.github.com/"
		private val json = Json { ignoreUnknownKeys = true }

		/**
		 * Stable releases of [entry], newest first, or null when [body] is not a release list. Drafts and
		 * pre-releases are skipped; a release counts only with an asset matching the entry's pattern that
		 * is served from the entry's own repository. Debug builds are passed over when a normal one exists.
		 */
		fun parse(body: String, entry: HideModuleEntry): List<HideRelease>? {
			val array = try {
				json.parseToJsonElement(body) as? JsonArray
			} catch (e: Exception) {
				null
			} ?: return null
			val prefix = "https://github.com/${entry.repo}/releases/download/"
			return array.mapNotNull { element ->
				val o = element as? JsonObject ?: return@mapNotNull null
				if (o.bool("draft") || o.bool("prerelease")) return@mapNotNull null
				val tag = o.str("tag_name") ?: return@mapNotNull null
				val assets = (o["assets"] as? JsonArray).orEmpty().mapNotNull { a ->
					val ao = a as? JsonObject ?: return@mapNotNull null
					val name = ao.str("name") ?: return@mapNotNull null
					val url = ao.str("browser_download_url") ?: return@mapNotNull null
					if (!entry.matchesAsset(name) || !url.startsWith(prefix)) return@mapNotNull null
					HideRelease(tag, tag, name, url, ao["size"]?.jsonPrimitive?.longOrNull ?: -1L, sha256Of(ao.str("digest")))
				}
				assets.firstOrNull { !it.assetName.contains("debug", ignoreCase = true) } ?: assets.firstOrNull()
			}.sortedWith { a, b -> HideVersions.compare(b.version, a.version) ?: 0 }
		}

		private fun sha256Of(digest: String?): String? =
			digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()?.takeIf { d -> d.length == 64 && d.all { it in "0123456789abcdef" } }

		private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
		private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
	}
}
