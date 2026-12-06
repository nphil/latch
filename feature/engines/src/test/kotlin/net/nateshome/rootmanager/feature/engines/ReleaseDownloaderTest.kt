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
