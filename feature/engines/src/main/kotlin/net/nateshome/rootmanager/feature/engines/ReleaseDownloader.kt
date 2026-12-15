package net.nateshome.rootmanager.feature.engines

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.registry.PluginEntry
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Who an APK says it is and who signed it. [signerSha256] holds lowercase hex SHA-256 of each signing certificate. */
data class ApkIdentity(val packageName: String, val versionName: String, val signerSha256: Set<String>)

/** Reads an APK's package name, version and signing certificates without installing it. */
fun interface ApkSigners {
	/** Null when the file is not a readable, signed APK. */
	fun inspect(file: File): ApkIdentity?
}

/** What a finished download proves. */
data class Verification(
	/** SHA-256 of the file, lowercase hex. Shown to the user. */
	val sha256: String,
	/** The signer certificate matched the pin in `engines.json`. False when this plugin has no pin. */
	val signerPinned: Boolean,
	/** The file matched the SHA-256 GitHub published for the asset. False when GitHub published none. */
	val digestChecked: Boolean
) {
	/** An expected identity (the pinned signer or GitHub's published digest) vouched for the file. Anything else needs the user's explicit OK before install. */
	val trusted: Boolean get() = signerPinned || digestChecked
}

sealed interface DownloadResult {
	data class Ok(val file: File, val release: Release, val verification: Verification) : DownloadResult
	data class Failed(val reason: String) : DownloadResult
}

/**
 * Downloads a release asset into [dir] and checks it before anything may use it: https from the
 * plugin's own repository, a plain file name, the size GitHub lists, then the signer pin
 * (`engines.json` `signerSha256`, read from the APK's signing certificates through [signers]) or,
 * when there is no pin, GitHub's published SHA-256. A file that fails any check is deleted.
 *
 * Every download is first written to a staging file of its own, so two downloads never share a name.
 * A file that passes is published as `<plugin>/<sha256>/<asset name>` and stays there until its
 * consumer calls [discard]; nothing else deletes it, and a new download never removes another's file.
 * A verified file is reused, checked again from scratch, when the same asset is asked for again (a retry,
 * or the page opened a second time), so nothing is downloaded twice.
 * Leftovers older than a day (a crashed run) are swept at the start of each download.
 */
class ReleaseDownloader(
	private val client: OkHttpClient,
	private val dir: File,
	private val signers: ApkSigners,
	private val io: CoroutineDispatcher = Dispatchers.IO,
	private val clockMillis: () -> Long = System::currentTimeMillis
) {
	suspend fun download(
		entry: PluginEntry,
		release: Release,
		onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
	): DownloadResult = withContext(io) {
		val asset = release.asset
		if (!asset.url.startsWith("https://github.com/${entry.repo}/releases/download/")) {
			return@withContext DownloadResult.Failed("The download address is not this project's release")
		}
		if (!FILE_NAME.matches(asset.name)) return@withContext DownloadResult.Failed("Unexpected file name")
		val staging = File(dir, STAGING)
		if (!staging.isDirectory && !staging.mkdirs()) return@withContext DownloadResult.Failed("Could not create the download folder")
		sweep()
		reuse(entry, release)?.let { return@withContext it }
		val part = try {
			File.createTempFile("dl-", ".part", staging)
		} catch (e: IOException) {
			return@withContext DownloadResult.Failed("Could not create the download folder")
		}
		try {
			val sha = fetch(asset, part, onProgress)
			when (val verification = verify(entry, release, part, sha)) {
				is Checked.Bad -> DownloadResult.Failed(verification.reason)
				is Checked.Good -> {
					val folder = File(File(dir, safeId(entry)), sha)
					if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Could not create the download folder")
					val target = File(folder, asset.name)
					// The same bytes under the same digest: keep what is there (a consumer may be reading it).
					if (!target.exists() && !part.renameTo(target)) throw IOException("Could not save the file")
					DownloadResult.Ok(target, release, verification.value)
				}
			}
		} catch (e: IOException) {
			DownloadResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: "Download failed")
		} finally {
			part.delete()
		}
	}

	/** Deletes [file] when it is a published download of this downloader; the consumer is done with it. */
	suspend fun discard(file: File) = withContext(io) {
		val root = dir.canonicalFile
		val f = file.canonicalFile
		if (f.parentFile?.parentFile?.parentFile == root) {
			f.delete()
			f.parentFile?.delete()
		}
	}

	/**
	 * A file this downloader already published for [release]'s asset, hashed and checked again as if it
	 * had just arrived (the pin, the listed checksum and the size), so a retry or a second visit to the
	 * page costs no download. A file whose bytes no longer match its digest folder is deleted; one that
	 * fails the checks now is left alone (another page may be reading it) and downloaded anew.
	 */
	private fun reuse(entry: PluginEntry, release: Release): DownloadResult.Ok? {
		val asset = release.asset
		for (folder in File(dir, safeId(entry)).listFiles().orEmpty()) {
			val file = File(folder, asset.name)
			if (!folder.isDirectory || !file.isFile) continue
			if (asset.sizeBytes > 0 && file.length() != asset.sizeBytes) continue
			if (sha256(file) != folder.name) {
				folder.deleteRecursively()
				continue
			}
			val checked = verify(entry, release, file, folder.name)
			if (checked is Checked.Good) return DownloadResult.Ok(file, release, checked.value)
		}
		return null
	}

	private fun sweep() {
		val cutoff = clockMillis() - STALE_MILLIS
		dir.listFiles().orEmpty().forEach { entry ->
			if (!entry.isDirectory) return@forEach
			if (entry.name == STAGING) {
				entry.listFiles().orEmpty().filter { it.lastModified() < cutoff }.forEach { it.delete() }
			} else {
				entry.listFiles().orEmpty().forEach { digest ->
					if (digest.isDirectory && digest.lastModified() < cutoff) digest.deleteRecursively()
				}
				entry.delete()
			}
		}
	}

	private fun safeId(entry: PluginEntry) = entry.id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }

	private suspend fun fetch(asset: ReleaseAsset, part: File, onProgress: (Long, Long) -> Unit): String {
		val request = Request.Builder().url(asset.url).build()
		val digest = MessageDigest.getInstance("SHA-256")
		client.newCall(request).execute().use { response ->
			if (!response.isSuccessful) throw IOException("Download failed (${response.code})")
			if (!response.request.url.isHttps) throw IOException("Download was redirected away from https")
			val body = response.body ?: throw IOException("Empty download")
			val total = body.contentLength().takeIf { it > 0 } ?: asset.sizeBytes
			if (total > MAX_BYTES) throw IOException("File is too large")
			var done = 0L
			body.byteStream().use { input ->
				part.outputStream().use { out ->
					val buffer = ByteArray(64 * 1024)
					while (true) {
						coroutineContext.ensureActive()
						val n = input.read(buffer)
						if (n < 0) break
						done += n
						if (done > MAX_BYTES) throw IOException("File is too large")
						digest.update(buffer, 0, n)
						out.write(buffer, 0, n)
						onProgress(done, total)
					}
				}
			}
			if (asset.sizeBytes > 0 && done != asset.sizeBytes) throw IOException("Download is incomplete")
		}
		return hex(digest.digest())
	}

	private sealed interface Checked {
		data class Good(val value: Verification) : Checked
		data class Bad(val reason: String) : Checked
	}

	private fun verify(entry: PluginEntry, release: Release, file: File, sha256: String): Checked {
		val listed = release.asset.digest
		val published = if (listed != null && listed.startsWith("sha256:", ignoreCase = true)) listed.substring(7).lowercase() else null
		if (published != null && published != sha256) return Checked.Bad("The file does not match the checksum GitHub lists")
		val pin = entry.signerSha256?.lowercase()
		if (pin == null) return Checked.Good(Verification(sha256, signerPinned = false, digestChecked = published != null))
		val problem = pinProblem(pin, release.version, signers.inspect(file))
		return if (problem != null) Checked.Bad(problem) else Checked.Good(Verification(sha256, signerPinned = true, digestChecked = published != null))
	}

	companion object {
		private val FILE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,119}")
		private const val MAX_BYTES = 400L * 1024 * 1024
		private const val STAGING = ".staging"
		private const val STALE_MILLIS = 24L * 60 * 60 * 1000

		/**
		 * Why [identity] fails the pin, or null when it passes: the package must be readable, signed by
		 * exactly the pinned certificate and carry the release's version (so an old, validly signed
		 * build cannot stand in for a new one).
		 */
		fun pinProblem(pin: String, releaseVersion: String, identity: ApkIdentity?): String? {
			if (identity == null) return "The package could not be read, so its signature is not checked"
			if (identity.signerSha256.isEmpty()) return "The package is not signed"
			if (identity.signerSha256.any { it.lowercase() != pin.lowercase() } || identity.signerSha256.size != 1) {
				return "The package is signed by a different certificate than expected"
			}
			if (identity.versionName.removePrefix("v") != releaseVersion.removePrefix("v")) {
				return "The package version ${identity.versionName} is not the release $releaseVersion"
			}
			return null
		}

		fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

		fun sha256(file: File): String {
			val digest = MessageDigest.getInstance("SHA-256")
			file.inputStream().use { input ->
				val buffer = ByteArray(64 * 1024)
				while (true) {
					val n = input.read(buffer)
					if (n < 0) break
					digest.update(buffer, 0, n)
				}
			}
			return hex(digest.digest())
		}
	}
}
