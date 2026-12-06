package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.map
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A finished download. [sha256] is lower-case hex of the bytes written to [file]. */
data class Downloaded(val file: File, val bytes: Long, val sha256: String)

/**
 * Downloads a module zip (or an Xposed APK) over https, with a size limit and a SHA-256 of what
 * arrived. The app adapts [fetch] to the Modules feature's zip fetcher (same shape).
 *
 * The file is written next to [dest] as `<name>.part` and moved into place only when complete,
 * so a broken download never leaves a half file under the real name.
 */
class ZipDownloader(
	client: OkHttpClient,
	private val maxBytes: Long = DEFAULT_MAX_BYTES,
	private val policy: UrlPolicy = UrlPolicy.HTTPS_ONLY
) {
	// Zips must not evict repository files from the shared disk cache.
	private val client: OkHttpClient = client.newBuilder().cache(null).build()

	/** Zip fetcher shape the Modules feature expects: [url] to [dest]. */
	suspend fun fetch(url: String, dest: File): Outcome<Unit> = download(url, dest).map { }

	/**
	 * Downloads [url] to [dest]. [onProgress] gets bytes so far and the declared total (-1 unknown),
	 * at most every 64 KiB. Fails when the file is bigger than the limit, is not a zip, or the
	 * server answers with an error.
	 */
	suspend fun download(
		url: String,
		dest: File,
		onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
	): Outcome<Downloaded> = withContext(Dispatchers.IO) {
		if (Urls.parse(url, policy) == null) return@withContext fail("Only https addresses can be downloaded")
		val part = File(dest.path + ".part")
		try {
			dest.parentFile?.mkdirs()
			client.newCall(Request.Builder().url(url).build()).await().use { response ->
				if (!response.isSuccessful) return@use fail("Server answered ${response.code}")
				val body = response.body ?: return@use fail("Empty answer")
				val total = body.contentLength()
				if (total > maxBytes) return@use fail("File is too large (limit ${maxBytes / (1024 * 1024)} MB)")
				val digest = MessageDigest.getInstance("SHA-256")
				var done = 0L
				var reported = 0L
				var head = ByteArray(0)
				var failure: String? = null
				val buffer = ByteArray(32 * 1024)
				body.byteStream().use { input ->
					part.outputStream().use { out ->
						while (true) {
							currentCoroutineContext().ensureActive()
							val n = input.read(buffer)
							if (n < 0) break
							if (done == 0L) head = buffer.copyOf(minOf(n, 4))
							done += n
							if (done > maxBytes) {
								failure = "File is too large (limit ${maxBytes / (1024 * 1024)} MB)"
								break
							}
							digest.update(buffer, 0, n)
							out.write(buffer, 0, n)
							if (done - reported >= PROGRESS_STEP) {
								reported = done
								onProgress(done, total)
							}
						}
					}
				}
				if (failure != null) return@use fail(failure!!)
				onProgress(done, total)
				if (!isZipHeader(head)) return@use fail("Not a zip file")
				dest.delete()
				if (!part.renameTo(dest)) return@use fail("Could not save the file")
				Outcome.Ok(Downloaded(dest, done, digest.digest().toHex()))
			}
		} catch (e: IOException) {
			currentCoroutineContext().ensureActive()
			fail(e.message?.takeIf { it.isNotBlank() } ?: "Network error")
		} finally {
			part.delete()
		}
	}

	private fun fail(message: String): Outcome.Err = Outcome.Err(OpError.Failed(message))

	companion object {
		const val DEFAULT_MAX_BYTES = 512L * 1024 * 1024
		private const val PROGRESS_STEP = 64L * 1024

		/** A zip, and so an APK, starts with `PK\u0003\u0004` (or `PK\u0005\u0006` when empty). */
		fun isZipHeader(head: ByteArray): Boolean =
			head.size >= 4 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte() &&
				((head[2] == 3.toByte() && head[3] == 4.toByte()) || (head[2] == 5.toByte() && head[3] == 6.toByte()))

		/** Hex of [bytes], lower case. */
		fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

		fun sha256Hex(file: File): String {
			val digest = MessageDigest.getInstance("SHA-256")
			file.inputStream().use { input ->
				val buffer = ByteArray(32 * 1024)
				while (true) {
					val n = input.read(buffer)
					if (n < 0) break
					digest.update(buffer, 0, n)
				}
			}
			return digest.digest().toHex()
		}

		/** File name safe for a path: no separators, quotes or shell characters. */
		fun safeFileName(name: String, version: String, versionCode: Long): String {
			val base = "$name-$version($versionCode)".replace(Regex("[^A-Za-z0-9._()+-]+"), "_").replace(Regex("\\.{2,}"), ".").trim('_', '.').ifEmpty { "module" }
			return base.take(120) + ".zip"
		}

		private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
	}
}
