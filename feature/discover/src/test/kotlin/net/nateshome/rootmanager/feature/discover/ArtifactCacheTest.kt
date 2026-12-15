package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Update
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArtifactCacheTest {
	@get:Rule val tmp = TemporaryFolder()
	private val server = MockWebServer()

	@After fun stop() {
		runCatching { server.shutdown() }
	}

	private fun store(dir: File = tmp.newFolder()) =
		ArtifactStore(ZipDownloader(OkHttpClient(), policy = UrlPolicy(allowHttp = true)), dir)

	@Test fun differentZipAddressesNeverShareAFile() {
		val dir = tmp.root
		val a = ArtifactCache.file(dir, "mod", "v1", "https://a.example/x.zip")
		val b = ArtifactCache.file(dir, "mod", "v1", "https://b.example/x.zip")
		assertNotEquals(a, b)
		assertEquals(a, ArtifactCache.file(dir, "mod", "v1", "https://a.example/x.zip"))
	}

	@Test fun aFileIsReusedOnlyWhenItIsTheRecordedDownloadOfThatAddress() {
		val url = "https://a.example/x.zip"
		val f = ArtifactCache.file(tmp.root, "mod", "v1", url)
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

	@Test fun theSameReleaseIsDownloadedOnceNoMatterWhoAsksOrHowOften() = runBlocking {
		server.enqueue(MockResponse().setBody(Buffer().write(moduleZip("id=a\nversionCode=2"))))
		server.start()
		val url = server.url("/a.zip").toString()
		val store = store()
		val first = (store.obtain("a", "v2", url) as Outcome.Ok).value
		assertFalse(first.reused)
		// "Update all", the module page and the Modules "Update" button all come through here.
		val again = (store.obtain("a", "v2", url) as Outcome.Ok).value
		assertTrue(again.reused)
		assertEquals(first.sha256, again.sha256)
		assertEquals(1, server.requestCount)
	}

	@Test fun aFileThatChangedOnDiskIsFetchedAgainNotTrusted() = runBlocking {
		val body = moduleZip("id=a\nversionCode=2")
		server.enqueue(MockResponse().setBody(Buffer().write(body)))
		server.enqueue(MockResponse().setBody(Buffer().write(body)))
		server.start()
		val url = server.url("/a.zip").toString()
		val store = store()
		val first = (store.obtain("a", "v2", url) as Outcome.Ok).value
		// Same length, other bytes: something rewrote the cached file.
		val damaged = body.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
		first.file.writeBytes(damaged)
		val second = (store.obtain("a", "v2", url) as Outcome.Ok).value
		assertFalse(second.reused)
		assertEquals(2, server.requestCount)
		assertEquals(first.sha256, ZipDownloader.sha256Hex(second.file))
	}

	@Test fun theModulesUpdateButtonGetsTheVerifiedBytesAndSharesTheDownload() = runBlocking {
		server.enqueue(MockResponse().setBody(Buffer().write(moduleZip("id=a\nversionCode=2"))))
		server.start()
		val url = server.url("/a.zip").toString()
		val store = store()
		val dest = File(tmp.newFolder(), "stage/a.zip")
		assertTrue(store.fetch("a", Update("v1", "v2", url), dest) is Outcome.Ok)
		// The Discover page asking for the same release afterwards finds it ready.
		val artifact = (store.obtain("a", "v2", url) as Outcome.Ok).value
		assertTrue(artifact.reused)
		assertEquals(artifact.sha256, ZipDownloader.sha256Hex(dest))
		assertEquals(1, server.requestCount)
	}

	@Test fun aZipReadsItsOwnIdentityWithoutExtractingAnything() {
		val f = tmp.newFile("m.zip").also { it.writeBytes(moduleZip("id=nano-ndk\nversion=8.5\nversionCode=8500")) }
		assertEquals(ZipIdentity("nano-ndk", "8.5", 8500), ZipInspect.identity(f))
		assertNull(ZipInspect.identity(tmp.newFile("none.zip").also { it.writeBytes(moduleZip(null)) }))
		assertNull(ZipInspect.identity(tmp.newFile("junk.zip").also { it.writeBytes(byteArrayOf(1, 2, 3)) }))
		assertNull(ZipInspect.identity(tmp.newFile("huge.zip").also { it.writeBytes(moduleZip("id=a\n#" + "x".repeat(70_000))) }))
	}

	@Test fun aZipForAnotherModuleOrNothingNewerIsRefusedWithAReason() {
		val zip = ZipIdentity("nano-ndk", "8.5", 8500)
		// The catalogue said this was the 60507 release of nano-ndk: its own file says 8.5, which is what is installed.
		assertNotNull(ZipInspect.refusal(zip, "nano-ndk", installedCode = 8500))
		assertNotNull(ZipInspect.refusal(zip, "nano-ndk", installedCode = 9300))
		assertNull(ZipInspect.refusal(zip, "nano-ndk", installedCode = 8000))
		// A manual install of the same or an older zip is the user's choice: no update check without an installed code.
		assertNull(ZipInspect.refusal(zip, "nano-ndk"))
		assertTrue(ZipInspect.refusal(zip, "other", installedCode = 1)!!.contains("nano-ndk"))
		// Nothing to compare: not refused.
		assertNull(ZipInspect.refusal(null, "a", installedCode = 5))
		assertNull(ZipInspect.refusal(ZipIdentity("a", "", null), "a", installedCode = 5))
	}

	private fun sha(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

	private fun store(dir: File, digest: Digest) =
		ArtifactStore(ZipDownloader(OkHttpClient(), policy = UrlPolicy(allowHttp = true)), dir, digests = { digest })

	@Test fun aDownloadThatIsNotThePublishedChecksumIsRefusedOnEveryPathAndDeleted() = runBlocking {
		val body = moduleZip("id=a\nversionCode=2")
		server.enqueue(MockResponse().setBody(Buffer().write(body)))
		server.enqueue(MockResponse().setBody(Buffer().write(body)))
		server.start()
		val url = server.url("/a.zip").toString()
		val dir = tmp.newFolder()
		val store = store(dir, Digest.Published("0".repeat(64)))
		assertEquals(DIGEST_MISMATCH, (store.obtain("a", "v2", url) as Outcome.Err).error.message)
		assertFalse(ArtifactCache.file(dir, "a", "v2", url).exists())
		// The Modules "Update" button gets the same refusal, and nothing is left to install.
		val dest = File(tmp.newFolder(), "a.zip")
		assertEquals(DIGEST_MISMATCH, (store.fetch("a", Update("v1", "v2", url), dest) as Outcome.Err).error.message)
		assertFalse(dest.exists())
		assertEquals(2, server.requestCount)
	}

	@Test fun aMatchingChecksumPassesAndAFileKeptFromEarlierIsCheckedAgain() = runBlocking {
		val body = moduleZip("id=a\nversionCode=2")
		server.enqueue(MockResponse().setBody(Buffer().write(body)))
		server.start()
		val url = server.url("/a.zip").toString()
		val dir = tmp.newFolder()
		val first = (store(dir, Digest.Published(sha(body).uppercase())).obtain("a", "v2", url) as Outcome.Ok).value
		assertFalse(first.reused)
		// The source now names another checksum for that address: the cached file is refused too.
		val later = store(dir, Digest.Published("0".repeat(64)))
		assertEquals(DIGEST_MISMATCH, (later.obtain("a", "v2", url) as Outcome.Err).error.message)
		assertEquals(1, server.requestCount)
	}

	@Test fun aReleaseWithNoPublishedChecksumWaitsForTheUsersOkOnEveryPathButTheStepThatShowsTheFingerprint() = runBlocking {
		val body = moduleZip("id=a\nversionCode=2")
		server.enqueue(MockResponse().setBody(Buffer().write(body)))
		server.start()
		val url = server.url("/a.zip").toString()
		val store = store(tmp.newFolder(), Digest.Missing)
		assertEquals(NO_DIGEST, (store.obtain("a", "v2", url) as Outcome.Err).error.message)
		assertEquals(sha(body), store.awaitingConfirmation(url))
		val dest = File(tmp.newFolder(), "a.zip")
		assertTrue((store.fetch("a", Update("v1", "v2", url), dest) as Outcome.Err).error.message.contains("Discover"))
		assertFalse(dest.exists())
		// Confirming some other fingerprint unlocks nothing.
		store.confirm(url, "0".repeat(64))
		assertTrue(store.obtain("a", "v2", url) is Outcome.Err)
		// The module page shows the fingerprint and asks, so it may carry on.
		assertTrue(store.obtain("a", "v2", url, confirmHere = true) is Outcome.Ok)
		// Once this exact file is confirmed, every path uses the cached download.
		store.confirm(url, sha(body))
		assertNull(store.awaitingConfirmation(url))
		assertTrue(store.fetch("a", Update("v1", "v2", url), dest) is Outcome.Ok)
		assertEquals(1, server.requestCount)
	}
}
