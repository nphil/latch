package net.nateshome.rootmanager.feature.engines

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ReleaseFeedTest {
	@get:Rule val tmp = TemporaryFolder()

	private val repo = magiskEntry.repo

	private fun asset(name: String, url: String = "https://github.com/$repo/releases/download/v31.2/$name", size: Int = 100, digest: String? = null) =
		"""{"name":"$name","browser_download_url":"$url","size":$size${digest?.let { ""","digest":"$it"""" }.orEmpty()}}"""

	private fun release(tag: String, assets: String, draft: Boolean = false, pre: Boolean = false) =
		"""{"tag_name":"$tag","name":"Magisk $tag","draft":$draft,"prerelease":$pre,"published_at":"2026-11-30T10:00:00Z","body":"notes","assets":[$assets]}"""

	private fun body(vararg releases: String) = releases.joinToString(",", "[", "]")

	private val sample = body(
		release("v31.1", asset("Magisk-v31.1-debug.apk", "https://github.com/$repo/releases/download/v31.1/Magisk-v31.1-debug.apk") + "," + asset("Magisk-v31.1.apk", "https://github.com/$repo/releases/download/v31.1/Magisk-v31.1.apk")),
		release("v31.2", asset("Magisk-v31.2.apk") + "," + asset("uninstall.zip")),
		release("v32.0", asset("Magisk-v32.0.apk"), draft = true),
		release("v31.3-beta", asset("Magisk-v31.3.apk"), pre = true),
		release("v31.0", asset("Magisk-v31.0.apk", "https://example.com/evil/Magisk-v31.0.apk")),
		release("v30.9", asset("notes.txt"))
	)

	@Test fun `parse keeps real releases newest first and drops drafts, prereleases, foreign and unmatched assets`() {
		val releases = ReleaseFeed.parse(sample, magiskEntry)!!
		assertEquals(listOf("31.2", "31.1"), releases.map { it.version })
		assertEquals("Magisk-v31.2.apk", releases[0].asset.name)
		assertEquals("notes", releases[0].notes)
	}

	@Test fun `beta lists pre-releases too, flagged, and puts a final release above its own beta`() {
		val beta = ReleaseFeed.parse(sample, magiskEntry, UpdateChannel.BETA)!!
		assertEquals(listOf("31.3-beta", "31.2", "31.1"), beta.map { it.version })
		assertEquals(listOf(true, false, false), beta.map { it.prerelease })
		val same = body(
			release("v31.3-beta", asset("Magisk-v31.3.apk", "https://github.com/$repo/releases/download/v31.3/Magisk-v31.3.apk"), pre = true),
			release("v31.3", asset("Magisk-v31.3.apk", "https://github.com/$repo/releases/download/v31.3/Magisk-v31.3.apk"))
		)
		assertEquals(listOf(false, true), ReleaseFeed.parse(same, magiskEntry, UpdateChannel.BETA)!!.map { it.prerelease })
	}

	@Test fun `stable never lists a pre-release and drafts are never listed`() {
		assertTrue(ReleaseFeed.parse(sample, magiskEntry, UpdateChannel.STABLE)!!.none { it.prerelease })
		assertTrue(ReleaseFeed.parse(sample, magiskEntry, UpdateChannel.BETA)!!.none { it.version.startsWith("32") })
	}

	@Test fun `switching channel re-reads the saved answer, also after a 304 and offline`() = runBlocking {
		var calls = 0
		val feed = feed { calls++; if (calls == 1) it.answer(200, sample, "ETag" to "\"v1\"") else if (calls == 2) it.answer(304) else throw IOException("down") }
		assertEquals("31.2", feed.load(magiskEntry, UpdateChannel.STABLE).latest!!.version)
		assertEquals("31.3-beta", feed.load(magiskEntry, UpdateChannel.BETA).latest!!.version)
		val offline = feed.load(magiskEntry, UpdateChannel.STABLE)
		assertTrue(offline is Feed.Stale)
		assertEquals("31.2", offline.latest!!.version)
	}

	@Test fun `parse prefers the normal build over the debug build`() {
		val releases = ReleaseFeed.parse(sample, magiskEntry)!!
		assertEquals("Magisk-v31.1.apk", releases[1].asset.name)
	}

	@Test fun `parse reads the published digest and size`() {
		val digest = "sha256:" + "ab".repeat(32)
		val r = ReleaseFeed.parse(body(release("v31.2", asset("Magisk-v31.2.apk", size = 4242, digest = digest))), magiskEntry)!!.single()
		assertEquals(digest, r.asset.digest)
		assertEquals(4242L, r.asset.sizeBytes)
	}

	@Test fun `parse sorts by number not by text`() {
		val a = release("v9.0", asset("Magisk-v9.0.apk", "https://github.com/$repo/releases/download/v9.0/Magisk-v9.0.apk"))
		val b = release("v10.0", asset("Magisk-v10.0.apk", "https://github.com/$repo/releases/download/v10.0/Magisk-v10.0.apk"))
		assertEquals(listOf("10.0", "9.0"), ReleaseFeed.parse(body(a, b), magiskEntry)!!.map { it.version })
	}

	@Test fun `parse rejects a body that is not a release list`() {
		assertNull(ReleaseFeed.parse("""{"message":"Not Found"}""", magiskEntry))
		assertNull(ReleaseFeed.parse("<html>", magiskEntry))
	}

	private fun feed(clock: () -> Long = { NOW }, handler: (okhttp3.Request) -> okhttp3.Response) =
		ReleaseFeed(fakeClient(handler), tmp.root, clock, Inline)

	@Test fun `first load asks for the list and keeps it`() = runBlocking {
		var seen: okhttp3.Request? = null
		val feed = feed { seen = it; it.answer(200, sample, "ETag" to "\"v1\"") }
		val result = feed.load(magiskEntry)
		assertTrue(result is Feed.Fresh)
		assertEquals(listOf("31.2", "31.1"), result.releases.map { it.version })
		assertEquals("application/vnd.github+json", seen!!.header("Accept"))
		assertNull(seen!!.header("If-None-Match"))
		assertTrue(seen!!.url.toString().startsWith("https://api.github.com/"))
	}

	@Test fun `a second load sends the saved ETag and a 304 is served from the cache`() = runBlocking {
		var calls = 0
		var inm: String? = null
		var clock = NOW
		val feed = feed({ clock }) { calls++; inm = it.header("If-None-Match"); if (calls == 1) it.answer(200, sample, "ETag" to "\"v1\"") else it.answer(304) }
		feed.load(magiskEntry)
		clock = NOW + 60_000
		val second = feed.load(magiskEntry)
		assertEquals("\"v1\"", inm)
		assertTrue(second is Feed.Fresh)
		assertEquals(NOW + 60_000, (second as Feed.Fresh).fetchedAtMillis)
		assertEquals(2, second.releases.size)
	}

	@Test fun `the cache survives a new feed object (app restart)`() = runBlocking {
		feed { it.answer(200, sample, "ETag" to "\"v1\"") }.load(magiskEntry)
		var inm: String? = null
		val again = feed { inm = it.header("If-None-Match"); it.answer(304) }.load(magiskEntry)
		assertEquals("\"v1\"", inm)
		assertTrue(again is Feed.Fresh)
	}

	@Test fun `offline with a cache shows the old list as stale with its age`() = runBlocking {
		feed { it.answer(200, sample, "ETag" to "\"v1\"") }.load(magiskEntry)
		val stale = feed({ NOW + 3_600_000 }) { throw IOException("unreachable") }.load(magiskEntry)
		assertTrue(stale is Feed.Stale)
		stale as Feed.Stale
		assertEquals(NOW, stale.fetchedAtMillis)
		assertEquals("No connection", stale.reason)
		assertEquals(2, stale.releases.size)
		assertEquals("1 h ago", ageText(NOW + 3_600_000, stale.fetchedAtMillis))
	}

	@Test fun `offline without a cache is offline`() = runBlocking {
		val result = feed { throw IOException("unreachable") }.load(magiskEntry)
		assertEquals(Feed.Offline("No connection"), result)
		assertTrue(result.releases.isEmpty())
	}

	@Test fun `a rate limit with a cache is stale, without one offline`() = runBlocking {
		assertEquals(Feed.Offline("GitHub is limiting requests right now"), feed { it.answer(403, "{}") }.load(magiskEntry))
		feed { it.answer(200, sample) }.load(magiskEntry)
		val stale = feed { it.answer(429, "{}") }.load(magiskEntry)
		assertTrue(stale is Feed.Stale)
	}

	@Test fun `an unreadable answer never replaces a good cache`() = runBlocking {
		feed { it.answer(200, sample, "ETag" to "\"v1\"") }.load(magiskEntry)
		val garbled = feed { it.answer(200, "<html>oops</html>") }.load(magiskEntry)
		assertTrue(garbled is Feed.Stale)
		var inm: String? = null
		feed { inm = it.header("If-None-Match"); it.answer(304) }.load(magiskEntry)
		assertEquals("\"v1\"", inm)
	}

	@Test fun `a server error is reported with its code`() = runBlocking {
		assertEquals(Feed.Offline("GitHub answered 500"), feed { it.answer(500) }.load(magiskEntry))
	}

	@Test fun `a releases address outside the GitHub API is refused without any request`() = runBlocking {
		var calls = 0
		val result = feed { calls++; it.answer(200, "[]") }.load(magiskEntry.copy(releasesUrl = "https://evil.example/releases"))
		assertTrue(result is Feed.Offline)
		assertEquals(0, calls)
	}

	@Test fun `each plugin has its own cache`() = runBlocking {
		feed { it.answer(200, sample, "ETag" to "\"magisk\"") }.load(magiskEntry)
		var inm: String? = "unset"
		feed { inm = it.header("If-None-Match"); it.answer(200, "[]") }.load(vectorEntry)
		assertNull(inm)
	}
}
