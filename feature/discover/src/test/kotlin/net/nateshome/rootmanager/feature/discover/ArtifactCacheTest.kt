package net.nateshome.rootmanager.feature.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArtifactCacheTest {
	@get:Rule val tmp = TemporaryFolder()

	@Test fun differentZipAddressesNeverShareAFile() {
		val dir = tmp.root
		val a = ArtifactCache.file(dir, "mod", "v1", 1, "https://a.example/x.zip")
		val b = ArtifactCache.file(dir, "mod", "v1", 1, "https://b.example/x.zip")
		assertNotEquals(a, b)
		assertEquals(a, ArtifactCache.file(dir, "mod", "v1", 1, "https://a.example/x.zip"))
	}

	@Test fun aFileIsReusedOnlyWhenItIsTheRecordedDownloadOfThatAddress() {
		val url = "https://a.example/x.zip"
		val f = ArtifactCache.file(tmp.root, "mod", "v1", 1, url)
		f.writeBytes(byteArrayOf(1, 2, 3, 4))
		// right size, but nothing was ever recorded for it
		assertNull(ArtifactCache.verified(f, url))
		val sha = ZipDownloader.sha256Hex(f)
		ArtifactCache.record(f, url, sha, 4)
		assertEquals(sha, ArtifactCache.verified(f, url))
		// another release address does not match the record
		assertNull(ArtifactCache.verified(f, "https://b.example/x.zip"))
		// same length, different bytes: the hash no longer matches
		f.writeBytes(byteArrayOf(9, 9, 9, 9))
		assertNull(ArtifactCache.verified(f, url))
	}
}
