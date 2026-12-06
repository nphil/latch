package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Which addresses the app may talk to. Production is https only; tests open plain http to a local server. */
data class UrlPolicy(val allowHttp: Boolean = false) {
	companion object {
		val HTTPS_ONLY = UrlPolicy()
	}
}

/** Address checks shared by repositories, update feeds and downloads. */
object Urls {
	/** [raw] as an address the policy allows, or null. Never accepts credentials in the address. */
	fun parse(raw: String, policy: UrlPolicy = UrlPolicy.HTTPS_ONLY): HttpUrl? {
		val url = raw.trim().toHttpUrlOrNull() ?: return null
		if (url.scheme != "https" && !(policy.allowHttp && url.scheme == "http")) return null
		if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
		return url
	}

	fun isHttps(raw: String): Boolean = parse(raw) != null
}

/**
 * Repository address as typed by a person. Accepts `example.org/repo`, adds `https://`, drops a
 * trailing `json/modules.json`, query and fragment, and ends the path with `/`.
 */
object RepoUrl {
	fun normalize(input: String, policy: UrlPolicy = UrlPolicy.HTTPS_ONLY): Outcome<String> {
		val text = input.trim()
		if (text.isEmpty()) return invalid("Enter an address")
		if (text.any { it.isWhitespace() || it.isISOControl() }) return invalid("Address has spaces")
		val withScheme = if ("://" in text) text else "https://$text"
		val parsed = withScheme.toHttpUrlOrNull() ?: return invalid("Not a valid address")
		if (parsed.scheme == "http" && !policy.allowHttp) return invalid("Use https")
		if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return invalid("Remove the login from the address")
		if (parsed.host.isEmpty()) return invalid("Not a valid address")
		var path = parsed.encodedPath
		for (suffix in listOf(RepoJson.INDEX_PATH, "modules.json")) {
			if (path.endsWith("/$suffix")) {
				path = path.removeSuffix(suffix)
				break
			}
		}
		if (!path.endsWith("/")) path += "/"
		val clean = parsed.newBuilder().encodedPath(path).query(null).fragment(null).build()
		return Outcome.Ok(clean.toString())
	}

	/** The index file of a normalised repository address. */
	fun indexUrl(base: String): String = base + RepoJson.INDEX_PATH

	private fun invalid(message: String): Outcome.Err = Outcome.Err(OpError.InvalidInput(message))
}

/** The one place the HTTP client is built, so every feature shares the cache and the https rule. */
object DiscoverHttp {
	const val CACHE_BYTES = 32L * 1024 * 1024

	/**
	 * A client with a disk cache in [cacheDir] (repository files revalidate with their own ETag).
	 * Without [UrlPolicy.allowHttp] every non-https request, redirects included, fails.
	 */
	fun newClient(cacheDir: File, policy: UrlPolicy = UrlPolicy.HTTPS_ONLY, base: OkHttpClient = OkHttpClient()): OkHttpClient =
		base.newBuilder()
			.cache(Cache(cacheDir, CACHE_BYTES))
			.connectTimeout(15, TimeUnit.SECONDS)
			.readTimeout(30, TimeUnit.SECONDS)
			.followSslRedirects(policy.allowHttp)
			.addInterceptor { chain ->
				val request = chain.request()
				if (request.url.scheme != "https" && !policy.allowHttp) throw IOException("Only https addresses are allowed")
				chain.proceed(request)
			}
			.addNetworkInterceptor { chain ->
				val request = chain.request()
				if (request.url.scheme != "https" && !policy.allowHttp) throw IOException("Only https addresses are allowed")
				chain.proceed(request)
			}
			.build()
}

/** A text file fetched with the client, and where it came from. */
internal data class Fetched(val text: String, val fromNetwork: Boolean)

internal object Http {
	const val MAX_INDEX_BYTES = 48L * 1024 * 1024
	const val MAX_SMALL_BYTES = 2L * 1024 * 1024

	/**
	 * GETs [url] as text, never more than [maxBytes]. With [cacheOnly] only the disk cache answers
	 * (a miss is an error). Network failure falls back to the cache when [staleOk].
	 */
	suspend fun text(
		client: OkHttpClient,
		url: String,
		maxBytes: Long,
		cacheControl: CacheControl? = null,
		staleOk: Boolean = true,
		cacheOnly: Boolean = false
	): Outcome<Fetched> = withContext(Dispatchers.IO) {
		if (cacheOnly) return@withContext one(client, url, maxBytes, CacheControl.FORCE_CACHE)
		val first = one(client, url, maxBytes, cacheControl)
		if (first is Outcome.Ok || !staleOk) return@withContext first
		// Offline, slow or a server error: the last good copy is better than nothing.
		val cached = one(client, url, maxBytes, CacheControl.FORCE_CACHE)
		if (cached is Outcome.Ok) Outcome.Ok(cached.value.copy(fromNetwork = false)) else first
	}

	private suspend fun one(client: OkHttpClient, url: String, maxBytes: Long, cacheControl: CacheControl?): Outcome<Fetched> {
		val request = try {
			Request.Builder().url(url).apply { if (cacheControl != null) cacheControl(cacheControl) }.build()
		} catch (e: IllegalArgumentException) {
			return Outcome.Err(OpError.InvalidInput("Not a valid address"))
		}
		return try {
			client.newCall(request).await().use { response ->
				if (!response.isSuccessful) {
					return@use Outcome.Err(OpError.Failed("Server answered ${response.code}"))
				}
				val body = response.body ?: return@use Outcome.Err(OpError.Failed("Empty answer"))
				val declared = body.contentLength()
				if (declared > maxBytes) return@use Outcome.Err(OpError.Failed("File is too large"))
				val buffer = Buffer()
				val source = body.source()
				while (true) {
					currentCoroutineContext().ensureActive()
					if (source.read(buffer, 16 * 1024) == -1L) break
					if (buffer.size > maxBytes) return@use Outcome.Err(OpError.Failed("File is too large"))
				}
				Outcome.Ok(Fetched(buffer.readUtf8(), fromNetwork = response.networkResponse != null))
			}
		} catch (e: IOException) {
			Outcome.Err(OpError.Failed(e.message?.takeIf { it.isNotBlank() } ?: "Network error"))
		}
	}
}

/** Runs the call without blocking a thread until the answer starts; cancelling the coroutine cancels the call. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
	cont.invokeOnCancellation { cancel() }
	enqueue(object : Callback {
		override fun onFailure(call: Call, e: IOException) {
			if (!cont.isCancelled) cont.resumeWithException(e)
		}

		override fun onResponse(call: Call, response: Response) {
			cont.resume(response) { _, value, _ -> value.close() }
		}
	})
}
