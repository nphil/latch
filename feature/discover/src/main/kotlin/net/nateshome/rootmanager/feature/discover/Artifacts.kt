package net.nateshome.rootmanager.feature.discover

import java.io.File
import java.security.MessageDigest

/**
 * Downloaded module archives on disk. A file is named after the exact release it was fetched
 * for (module, version, version code and zip address), and is reused only when a record written
 * at download time names the same address and the SHA-256 of the bytes now on disk is the one
 * recorded then. A name and a byte count prove nothing: two releases can share both.
 */
internal object ArtifactCache {
	/** File for one release. Different zip addresses never share a name. */
	fun file(dir: File, id: String, version: String, versionCode: Long, zipUrl: String): File {
		val key = MessageDigest.getInstance("SHA-256")
			.digest("$zipUrl\u0000$id\u0000$version\u0000$versionCode".toByteArray())
			.joinToString("") { "%02x".format(it) }.take(24)
		val base = ZipDownloader.safeFileName(id, version, versionCode).removeSuffix(".zip").take(64)
		return File(dir, "$base-$key.zip")
	}

	private fun record(file: File) = File(file.path + ".id")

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
