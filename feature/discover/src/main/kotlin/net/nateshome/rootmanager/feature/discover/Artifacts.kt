package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Update
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Downloaded module archives on disk. A file is named after the exact release it was fetched
 * for (module, version and zip address), and is reused only when a record written at download
 * time names the same address and the SHA-256 of the bytes now on disk is the one recorded then.
 * A name and a byte count prove nothing: two releases can share both.
 */
internal object ArtifactCache {
	/** File for one release. Different zip addresses never share a name. */
	fun file(dir: File, id: String, version: String, zipUrl: String, extension: String = "zip"): File {
		val key = MessageDigest.getInstance("SHA-256")
			.digest("$zipUrl\u0000$id\u0000$version".toByteArray())
			.joinToString("") { "%02x".format(it) }.take(24)
		val base = ZipDownloader.safeFileName(id, version, 0).removeSuffix(".zip").removeSuffix("(0)").take(64)
		return File(dir, "$base-$key.$extension")
	}

	private fun record(file: File) = File(file.path + ".id")

	/** Removes [file] and its record. */
	fun discard(file: File) {
		file.delete()
		record(file).delete()
	}

	/** Remembers what was downloaded to [file]: its address and the SHA-256 and length of the bytes. */
	fun record(file: File, zipUrl: String, sha256: String, bytes: Long) {
		val tmp = File(file.path + ".id.tmp")
		tmp.writeText("$sha256\n$bytes\n$zipUrl\n")
		if (!tmp.renameTo(record(file))) {
			tmp.delete()
			record(file).delete()
		}
	}

	/** SHA-256 of [file] when it is the verified download of [zipUrl]; null when it must be fetched again. */
	fun verified(file: File, zipUrl: String): String? {
		if (!file.isFile) return null
		val lines = try {
			record(file).readLines()
		} catch (e: java.io.IOException) {
			return null
		}
		if (lines.size < 3) return null
		val (sha, size, url) = lines
		if (url != zipUrl || size.toLongOrNull() != file.length()) return null
		return sha.takeIf { ZipDownloader.sha256Hex(file) == it }
	}
}

/** A module zip on disk whose SHA-256 was taken when it arrived; [reused] means no download happened. */
data class Artifact(val file: File, val sha256: String, val bytes: Long, val reused: Boolean)

/**
 * [file] holding the download of [url]: the one already there when its record and hash still match, else a fresh
 * download that is recorded. Two callers asking for the same file take turns, so the second finds it ready.
 */
internal suspend fun fetchVerified(
	downloader: ZipDownloader,
	file: File,
	url: String,
	locks: ConcurrentHashMap<String, Mutex>,
	onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
): Outcome<Artifact> = locks.getOrPut(file.path) { Mutex() }.withLock {
	val reuse = withContext(Dispatchers.IO) { ArtifactCache.verified(file, url) }
	if (reuse != null) return@withLock Outcome.Ok(Artifact(file, reuse, file.length(), reused = true))
	when (val r = downloader.download(url, file, onProgress)) {
		is Outcome.Ok -> {
			withContext(Dispatchers.IO) { ArtifactCache.record(file, url, r.value.sha256, r.value.bytes) }
			Outcome.Ok(Artifact(file, r.value.sha256, r.value.bytes, reused = false))
		}
		is Outcome.Err -> r
	}
}

/**
 * What the source behind a zip published about its SHA-256, asked at the one place every download passes
 * ([ArtifactStore.obtain]).
 */
sealed interface Digest {
	/** The zip is not from a source that publishes digests (a repository, the module's own feed). */
	data object Unchecked : Digest

	/** The source published this digest; the bytes must hash to it. */
	data class Published(val sha256: String) : Digest

	/** The source publishes digests but listed none for this release: the user must confirm the fingerprint. */
	data object Missing : Digest
}

/**
 * The one way module zips are fetched, for Discover's "Update all", its module page and the Modules
 * "Update" button: a release that was downloaded and recorded before, and still hashes the same, is
 * handed back without touching the network. Anything else is downloaded and recorded. The file stays
 * after a failed install, so "Try again" starts at the install, not at the download; Discover removes
 * files a day after they were fetched.
 *
 * [digests] says what the zip's source published about its SHA-256, and it is enforced here for every
 * caller, fresh download or reused file: a mismatch is refused and the file deleted; a missing digest
 * is refused until the user confirms the fingerprint ([confirm]), unless the caller is itself the step
 * that shows the fingerprint ([obtain]'s `confirmHere`).
 */
class ArtifactStore(
	private val downloader: ZipDownloader,
	private val dir: File,
	private val audit: AuditLog? = null,
	private val clockMillis: () -> Long = System::currentTimeMillis,
	private val digests: suspend (zipUrl: String) -> Digest = { Digest.Unchecked }
) {
	private val locks = ConcurrentHashMap<String, Mutex>()
	private val confirmed = ConcurrentHashMap.newKeySet<String>()
	private val awaiting = ConcurrentHashMap<String, String>()

	suspend fun obtain(
		id: String,
		version: String,
		zipUrl: String,
		confirmHere: Boolean = false,
		onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
	): Outcome<Artifact> {
		awaiting.remove(zipUrl)
		val got = fetchVerified(downloader, ArtifactCache.file(dir, id, version, zipUrl), zipUrl, locks, onProgress)
		val artifact = (got as? Outcome.Ok)?.value ?: return got
		return when (val rule = digests(zipUrl)) {
			Digest.Unchecked -> got
			is Digest.Published ->
				if (artifact.sha256.equals(rule.sha256, ignoreCase = true)) got
				else {
					withContext(Dispatchers.IO) { ArtifactCache.discard(artifact.file) }
					audit?.append(AuditEntry(clockMillis(), DiscoverViewModel.SOURCE, "refuse module download", id, "sha256 ${artifact.sha256} is not the published ${rule.sha256} for $zipUrl", ok = false))
					Outcome.Err(OpError.Failed(DIGEST_MISMATCH))
				}
			Digest.Missing ->
				if (confirmHere || confirmationKey(zipUrl, artifact.sha256) in confirmed) got
				else {
					awaiting[zipUrl] = artifact.sha256
					Outcome.Err(OpError.Failed(NO_DIGEST))
				}
		}
	}

	/** The SHA-256 of [zipUrl]'s file while it waits for the user's confirmation, else null. */
	fun awaitingConfirmation(zipUrl: String): String? = awaiting[zipUrl]

	/** The user saw [sha256] of [zipUrl] and accepts it: every path may now use that exact file. */
	fun confirm(zipUrl: String, sha256: String) {
		confirmed += confirmationKey(zipUrl, sha256)
		awaiting.remove(zipUrl)
	}

	private fun confirmationKey(zipUrl: String, sha256: String) = "$zipUrl\u0000$sha256"

	/**
	 * The Modules feature's fetch shape: the zip of [update] for module [id], copied to [dest]. [confirmHere] is for
	 * a caller whose own step already showed the user the fingerprint (see [obtain]).
	 */
	suspend fun fetch(id: String, update: Update, dest: File, confirmHere: Boolean = false): Outcome<Unit> {
		val artifact = when (val r = obtain(id, update.latest, update.url, confirmHere)) {
			is Outcome.Ok -> r.value
			is Outcome.Err -> return if (awaitingConfirmation(update.url) != null) Outcome.Err(OpError.Failed("$NO_DIGEST. Check it in Discover > Updates, then try again")) else r
		}
		return withContext(Dispatchers.IO) {
			try {
				dest.parentFile?.mkdirs()
				artifact.file.copyTo(dest, overwrite = true)
				// The copy is what gets installed: it must be the bytes that were fingerprinted.
				if (ZipDownloader.sha256Hex(dest) == artifact.sha256) {
					audit?.append(AuditEntry(clockMillis(), DiscoverViewModel.SOURCE, "install module", id, "sha256 ${artifact.sha256} from ${update.url}"))
					Outcome.unit
				} else {
					Outcome.Err(OpError.Failed("The downloaded file changed; try again"))
				}
			} catch (e: java.io.IOException) {
				Outcome.Err(OpError.Failed(e.message ?: "Could not copy the zip"))
			}
		}
	}
}

internal const val DIGEST_MISMATCH = "The download does not match the checksum published with the release"
internal const val NO_DIGEST = "No checksum is published for this release"
