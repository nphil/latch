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
)

sealed interface DownloadResult {
	data class Ok(val file: File, val release: Release, val verification: Verification) : DownloadResult
	data class Failed(val reason: String) : DownloadResult
}

/**
 * Downloads a release asset into [dir] and checks it before anything may use it: https from the
 * plugin's own repository, a plain file name, the size GitHub lists, then the signer pin
 * (`engines.json` `signerSha256`, read from the APK's signing certificates through [signers]) or,
 * when there is no pin, GitHub's published SHA-256. A file that fails any check is deleted.
 */
class ReleaseDownloader(
	private val client: OkHttpClient,
	private val dir: File,
	private val signers: ApkSigners,
	private val io: CoroutineDispatcher = Dispatchers.IO
) {
	suspend fun download(
		entry: PluginEntry,
		release: Release,
		onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
	): DownloadResult = withContext(io) {
		val asset = release.asset
		val folder = File(dir, entry.id.filter { it.isLetterOrDigit() || it == '-' || it == '_' })
		if (!asset.url.startsWith("https://github.com/${entry.repo}/releases/download/")) {
			return@withContext DownloadResult.Failed("The download address is not this project's release")
		}
		if (!FILE_NAME.matches(asset.name)) return@withContext DownloadResult.Failed("Unexpected file name")
		folder.deleteRecursively()
		if (!folder.mkdirs()) return@withContext DownloadResult.Failed("Could not create the download folder")
		val part = File(folder, asset.name + ".part")
		val target = File(folder, asset.name)
		try {
			val sha = fetch(asset, part, onProgress)
			if (!part.renameTo(target)) throw IOException("Could not save the file")
			val verification = verify(entry, release, target, sha)
			if (verification is Checked.Bad) {
				target.delete()
				return@withContext DownloadResult.Failed(verification.reason)
			}
			DownloadResult.Ok(target, release, (verification as Checked.Good).value)
		} catch (e: IOException) {
			part.delete()
			target.delete()
			DownloadResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: "Download failed")
		} catch (e: Exception) {
			part.delete()
			target.delete()
			throw e
		}
	}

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
