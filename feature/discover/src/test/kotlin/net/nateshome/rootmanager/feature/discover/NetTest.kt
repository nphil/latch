package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RepoUrlTest {
	private fun ok(input: String) = (RepoUrl.normalize(input) as Outcome.Ok).value

	@Test fun addsSchemeAndTrailingSlash() {
		assertEquals("https://repo.example/", ok("repo.example"))
		assertEquals("https://repo.example/mods/", ok("https://repo.example/mods"))
	}

	@Test fun dropsIndexFileQueryAndFragment() {
		assertEquals("https://repo.example/mods/", ok("https://repo.example/mods/json/modules.json"))
		assertEquals("https://repo.example/mods/", ok("https://repo.example/mods/?x=1#top"))
	}

	@Test fun rejectsWhatIsNotHttps() {
		assertTrue(RepoUrl.normalize("http://repo.example/") is Outcome.Err)
		assertTrue(RepoUrl.normalize("ftp://repo.example/") is Outcome.Err)
		assertTrue(RepoUrl.normalize("file:///sdcard/x") is Outcome.Err)
		assertTrue(RepoUrl.normalize("https://user:pw@repo.example/") is Outcome.Err)
		assertTrue(RepoUrl.normalize("   ") is Outcome.Err)
		assertTrue(RepoUrl.normalize("repo example") is Outcome.Err)
	}

	@Test fun httpOnlyWhenThePolicyAllowsIt() {
		val r = RepoUrl.normalize("http://localhost:8080/r", UrlPolicy(allowHttp = true))
		assertEquals("http://localhost:8080/r/", (r as Outcome.Ok).value)
		assertEquals("https://repo.example/mods/json/modules.json", RepoUrl.indexUrl("https://repo.example/mods/"))
	}

	@Test fun downloadAddressesAreHttpsOnly() {
		assertTrue(Urls.isHttps("https://a.example/x.zip"))
		assertFalse(Urls.isHttps("http://a.example/x.zip"))
		assertFalse(Urls.isHttps("javascript:alert(1)"))
	}
}

class ZipDownloaderTest {
	@get:Rule val tmp = TemporaryFolder()
	private val server = MockWebServer()
	private val http = UrlPolicy(allowHttp = true)

	@After fun stop() = server.shutdown()

	private fun zipBytes(extra: Int = 1000) = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(extra) { it.toByte() }

	private fun serve(bytes: ByteArray, code: Int = 200) {
		server.enqueue(MockResponse().setResponseCode(code).setBody(Buffer().write(bytes)))
		server.start()
	}

	@Test fun savesTheFileAndReportsItsSha256() = runBlocking {
		val bytes = zipBytes()
		serve(bytes)
		val dest = tmp.newFile("a.zip")
		val r = ZipDownloader(OkHttpClient(), policy = http).download(server.url("/a.zip").toString(), dest)
		val done = (r as Outcome.Ok).value
		assertEquals(bytes.size.toLong(), done.bytes)
		assertEquals(ZipDownloader.sha256Hex(bytes), done.sha256)
		assertEquals(done.sha256, ZipDownloader.sha256Hex(dest))
		assertEquals(64, done.sha256.length)
		assertTrue(dest.readBytes().contentEquals(bytes))
		assertFalse(java.io.File(dest.path + ".part").exists())
	}

	@Test fun sha256OfKnownText() {
		assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ZipDownloader.sha256Hex("abc".toByteArray()))
	}

	@Test fun refusesAFileOverTheLimit() = runBlocking {
		serve(zipBytes(5000))
		val dest = tmp.newFile("big.zip").also { it.delete() }
		val r = ZipDownloader(OkHttpClient(), maxBytes = 1000, policy = http).download(server.url("/big.zip").toString(), dest)
		assertTrue(r is Outcome.Err)
		assertTrue(((r as Outcome.Err).error as OpError.Failed).message.contains("too large"))
		assertFalse(dest.exists())
		assertFalse(java.io.File(dest.path + ".part").exists())
	}

	@Test fun refusesWhatIsNotAZip() = runBlocking {
		serve("<html>login</html>".toByteArray())
		val dest = tmp.newFile("x.zip").also { it.delete() }
		val r = ZipDownloader(OkHttpClient(), policy = http).download(server.url("/x.zip").toString(), dest)
		assertTrue(r is Outcome.Err)
		assertFalse(dest.exists())
	}

	@Test fun serverErrorIsAnError() = runBlocking {
		serve(ByteArray(0), 404)
		val dest = tmp.newFile("n.zip").also { it.delete() }
		assertTrue(ZipDownloader(OkHttpClient(), policy = http).fetch(server.url("/n.zip").toString(), dest) is Outcome.Err)
	}

	@Test fun plainHttpIsNeverRequestedInProduction() = runBlocking {
		serve(zipBytes())
		val dest = tmp.newFile("p.zip").also { it.delete() }
		val r = ZipDownloader(OkHttpClient()).fetch(server.url("/p.zip").toString(), dest)
		assertTrue(r is Outcome.Err)
		assertEquals(0, server.requestCount)
	}

	@Test fun fileNamesAreSafeAndAlwaysZip() {
		val n = ZipDownloader.safeFileName("../../Evil Mod/..", "v1.0 beta", 7)
		assertTrue(n.endsWith(".zip"))
		assertFalse("/" in n)
		assertFalse(".." in n)
		assertTrue(ZipDownloader.safeFileName("", "", 0).endsWith(".zip"))
	}
}
