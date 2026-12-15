package net.nateshome.rootmanager.feature.engines

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory

class ReleaseDownloaderTest {
	@get:Rule val tmp = TemporaryFolder()

	private val pin = magiskEntry.signerSha256!!
	private val payload = "pretend this is an apk".toByteArray()
	private val payloadSha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }

	private var requests = 0
	private fun downloader(body: ByteArray = payload, code: Int = 200, signers: ApkSigners) =
		ReleaseDownloader(fakeClient { requests++; it.answer(code, body) }, File(tmp.root, "dl"), signers, Inline)

	private fun identity(version: String = "31.2", signers: Array<String> = arrayOf(pin)) = ApkIdentity("com.example", version, signers.toSet())
	private val release = releaseOf(magiskEntry, "31.2", size = 22)

	private fun filesLeft() = File(tmp.root, "dl").walkTopDown().filter { it.isFile }.toList()

	@Test fun `a package signed by the pinned certificate is accepted and its SHA-256 reported`() = runBlocking {
		val result = downloader { identity() }.download(magiskEntry, release)
		result as DownloadResult.Ok
		assertEquals(payloadSha, result.verification.sha256)
		assertTrue(result.verification.signerPinned)
		assertTrue(payload.contentEquals(result.file.readBytes()))
	}

	@Test fun `a different signer is rejected and the file is deleted`() = runBlocking {
		val result = downloader { identity(signers = arrayOf("00".repeat(32))) }.download(magiskEntry, release)
		assertTrue(result is DownloadResult.Failed)
		assertTrue((result as DownloadResult.Failed).reason.contains("different certificate"))
		assertTrue(filesLeft().isEmpty())
	}

	@Test fun `a package with the pinned signer plus another is rejected`() = runBlocking {
		val result = downloader { identity(signers = arrayOf(pin, "11".repeat(32))) }.download(magiskEntry, release)
		assertTrue(result is DownloadResult.Failed)
		assertTrue(filesLeft().isEmpty())
	}

	@Test fun `an unreadable or unsigned package is rejected`() = runBlocking {
		assertTrue(downloader { null }.download(magiskEntry, release) is DownloadResult.Failed)
		assertTrue(downloader { identity(signers = emptyArray()) }.download(magiskEntry, release) is DownloadResult.Failed)
		assertTrue(filesLeft().isEmpty())
	}

	@Test fun `an old build that is validly signed cannot stand in for the release`() = runBlocking {
		val result = downloader { identity(version = "30.7") }.download(magiskEntry, release)
		assertTrue(result is DownloadResult.Failed)
		assertTrue(filesLeft().isEmpty())
	}

	@Test fun `a verified file is published under its digest and nothing is left in staging`() = runBlocking {
		val ok = downloader { identity() }.download(magiskEntry, release) as DownloadResult.Ok
		assertEquals(File(File(File(tmp.root, "dl"), "magisk"), payloadSha).resolve(release.asset.name).canonicalPath, ok.file.canonicalPath)
		assertEquals(listOf(ok.file.canonicalPath), filesLeft().map { it.canonicalPath })
	}

	@Test fun `two downloads of different content do not replace each other`() = runBlocking {
		val a = ReleaseDownloader(fakeClient { it.answer(200, "first build".toByteArray()) }, File(tmp.root, "dl"), { null }, Inline)
			.download(vectorEntry, releaseOf(vectorEntry, "2.3", size = 11)) as DownloadResult.Ok
		val b = ReleaseDownloader(fakeClient { it.answer(200, "other build".toByteArray()) }, File(tmp.root, "dl"), { null }, Inline)
			.download(vectorEntry, releaseOf(vectorEntry, "2.4", size = 11)) as DownloadResult.Ok
		assertTrue(a.file.canonicalPath != b.file.canonicalPath)
		assertEquals("first build", a.file.readText())
		assertEquals("other build", b.file.readText())
	}

	@Test fun `the same package downloaded twice keeps one file and the first consumer keeps reading it`() = runBlocking {
		val d = downloader { identity() }
		val first = d.download(magiskEntry, release) as DownloadResult.Ok
		val second = d.download(magiskEntry, release) as DownloadResult.Ok
		assertEquals(first.file.canonicalPath, second.file.canonicalPath)
		assertTrue(payload.contentEquals(first.file.readBytes()))
		assertEquals(1, filesLeft().size)
	}

	@Test fun `the same release asked for again is served from the checked file, not downloaded again`() = runBlocking {
		val d = downloader { identity() }
		val first = d.download(magiskEntry, release) as DownloadResult.Ok
		val second = d.download(magiskEntry, release) as DownloadResult.Ok
		assertEquals(1, requests)
		assertEquals(first.file.canonicalPath, second.file.canonicalPath)
		assertEquals(payloadSha, second.verification.sha256)
		assertTrue(second.verification.signerPinned)
	}

	@Test fun `a stored file whose bytes changed is never reused`() = runBlocking {
		val d = downloader { identity() }
		val first = d.download(magiskEntry, release) as DownloadResult.Ok
		first.file.writeText("x".repeat(22))
		val again = d.download(magiskEntry, release) as DownloadResult.Ok
		assertEquals(2, requests)
		assertTrue(payload.contentEquals(again.file.readBytes()))
	}

	@Test fun `a stored file is checked against the pin again before it is reused`() = runBlocking {
		downloader { identity() }.download(magiskEntry, release)
		val strict = downloader { identity(signers = arrayOf("00".repeat(32))) }.download(magiskEntry, release)
		assertTrue(strict is DownloadResult.Failed)
		assertEquals(2, requests)
	}

	@Test fun `a discarded file is downloaded again`() = runBlocking {
		val d = downloader { identity() }
		d.discard((d.download(magiskEntry, release) as DownloadResult.Ok).file)
		d.download(magiskEntry, release)
		assertEquals(2, requests)
	}

	@Test fun `a failed download never removes a verified file another page still uses`() = runBlocking {
		val ok = downloader { identity() }.download(magiskEntry, release) as DownloadResult.Ok
		val bad = downloader { identity(signers = arrayOf("00".repeat(32))) }.download(magiskEntry, release)
		assertTrue(bad is DownloadResult.Failed)
		assertTrue(ok.file.isFile)
	}

	@Test fun `discard deletes the published file and its folder, and only files it published`() = runBlocking {
		val d = downloader { identity() }
		val ok = d.download(magiskEntry, release) as DownloadResult.Ok
		val outside = tmp.newFile("keep.apk")
		d.discard(outside)
		d.discard(File(tmp.root, "dl/magisk/../../keep.apk"))
		assertTrue(outside.isFile)
		d.discard(ok.file)
		assertFalse(ok.file.exists())
		assertFalse(ok.file.parentFile!!.exists())
	}

	@Test fun `leftovers older than a day are swept, recent ones are kept`() = runBlocking {
		val dl = File(tmp.root, "dl")
		val staging = File(dl, ".staging").apply { mkdirs() }
		val oldPart = File(staging, "dl-old.part").apply { writeText("x"); setLastModified(NOW - 2 * 86_400_000L) }
		val newPart = File(staging, "dl-new.part").apply { writeText("x"); setLastModified(NOW - 1_000L) }
		val oldDir = File(dl, "magisk/old").apply { mkdirs() }
		File(oldDir, "a.apk").writeText("x")
		oldDir.setLastModified(NOW - 2 * 86_400_000L)
		val freshDir = File(dl, "magisk/fresh").apply { mkdirs() }
		File(freshDir, "b.apk").writeText("x")
		freshDir.setLastModified(NOW - 1_000L)
		ReleaseDownloader(fakeClient { it.answer(200, payload) }, dl, { identity() }, Inline, { NOW }).download(magiskEntry, release)
		assertFalse(oldPart.exists() || oldDir.exists())
		assertTrue(newPart.exists() && File(freshDir, "b.apk").exists())
	}

	@Test fun `pin comparison ignores letter case`() {
		assertNull(ReleaseDownloader.pinProblem(pin.uppercase(), "31.2", identity()))
		assertNull(ReleaseDownloader.pinProblem(pin, "v31.2", identity(version = "31.2")))
	}

	@Test fun `a checksum that GitHub lists must match when there is no pin`() = runBlocking {
		val vector = releaseOf(vectorEntry, "2.3", digest = "sha256:" + "00".repeat(32), size = 22)
		val bad = downloader { null }.download(vectorEntry, vector)
		assertTrue(bad is DownloadResult.Failed)
		assertTrue(filesLeft().isEmpty())
		val good = downloader { null }.download(vectorEntry, releaseOf(vectorEntry, "2.3", digest = "sha256:$payloadSha", size = 22))
		good as DownloadResult.Ok
		assertTrue(good.verification.digestChecked)
		assertFalse(good.verification.signerPinned)
	}

	@Test fun `a pinned plugin also rejects a wrong listed checksum`() = runBlocking {
		val r = releaseOf(magiskEntry, "31.2", digest = "sha256:" + "00".repeat(32), size = 22)
		assertTrue(downloader { identity() }.download(magiskEntry, r) is DownloadResult.Failed)
	}

	@Test fun `no pin and no listed checksum still yields the SHA-256 to show`() = runBlocking {
		val ok = downloader { null }.download(vectorEntry, releaseOf(vectorEntry, "2.3", size = 22)) as DownloadResult.Ok
		assertEquals(payloadSha, ok.verification.sha256)
		assertFalse(ok.verification.signerPinned)
		assertFalse(ok.verification.digestChecked)
		assertFalse(ok.verification.trusted)
	}

	@Test fun `a download address outside the project's releases is refused before any request`() = runBlocking {
		val r = release.copy(asset = release.asset.copy(url = "https://example.com/Magisk-v31.2.apk"))
		assertTrue(downloader { identity() }.download(magiskEntry, r) is DownloadResult.Failed)
		val http = release.copy(asset = release.asset.copy(url = "http://github.com/${magiskEntry.repo}/releases/download/v31.2/Magisk-v31.2.apk"))
		assertTrue(downloader { identity() }.download(magiskEntry, http) is DownloadResult.Failed)
		assertEquals(0, requests)
	}

	@Test fun `a file name that could leave the folder is refused`() = runBlocking {
		val r = release.copy(asset = release.asset.copy(name = "../../x.apk", url = "https://github.com/${magiskEntry.repo}/releases/download/v31.2/x.apk"))
		assertTrue(downloader { identity() }.download(magiskEntry, r) is DownloadResult.Failed)
		assertEquals(0, requests)
	}

	@Test fun `a short or failed download is an error and leaves nothing`() = runBlocking {
		assertTrue(downloader(body = ByteArray(5)) { identity() }.download(magiskEntry, release) is DownloadResult.Failed)
		assertTrue(downloader(code = 404) { identity() }.download(magiskEntry, release) is DownloadResult.Failed)
		assertTrue(filesLeft().isEmpty())
	}

	@Test fun `progress is reported`() = runBlocking {
		val seen = mutableListOf<Long>()
		downloader { identity() }.download(magiskEntry, release) { done, _ -> seen += done }
		assertEquals(listOf(22L), seen)
	}

	@Test fun `SHA-256 of a file`() {
		val f = tmp.newFile().apply { writeText("abc") }
		assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ReleaseDownloader.sha256(f))
	}

	@Test fun `the certificate in the Magisk release equals the pin in engines json`() {
		val rsa = javaClass.classLoader!!.getResourceAsStream("fixtures/magisk-31.1-CERT.RSA")!!.use { it.readBytes() }
		val cert = CertificateFactory.getInstance("X.509").generateCertificates(rsa.inputStream()).single()
		val sha = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
		assertEquals(pin, sha)
	}
}
