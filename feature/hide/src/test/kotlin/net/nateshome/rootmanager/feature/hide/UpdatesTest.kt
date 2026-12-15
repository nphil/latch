package net.nateshome.rootmanager.feature.hide

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import net.nateshome.rootmanager.core.engine.Update
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class UpdatesTest {
	@get:Rule val tmp = TemporaryFolder()

	private val hmaBody = resourceText("hma-releases.json")
	private val pifBody = resourceText("pif-releases.json")
	private val catalog = HideCatalog.bundled()
	private val hmaEntry = catalog.entry("hma")!!
	private val pifEntry = catalog.entry("pif")!!

	private fun serve(r: Request) = r.answer(200, if ("HMA-OSS" in r.url.toString()) hmaBody else pifBody, "ETag" to "\"e1\"")
	private fun updates(d: DeviceDir, handler: (Request) -> okhttp3.Response = ::serve) =
		HideUpdates(LocalSh(), HideReleaseFeed(fakeClient(handler), tmp.newFolder(), { 5L }, Dispatchers.Unconfined), catalog, d.root.path)

	@Test fun `real release lists give the newest stable release with its asset and digest`() {
		val hma = HideReleaseFeed.parse(hmaBody, hmaEntry)!!
		assertEquals(listOf("oss-179", "oss-177", "oss-175"), hma.map { it.version })
		assertEquals("HMA-OSS-ZYGISK-oss-179-release.zip", hma[0].assetName)
		assertEquals("c7b99d668db58bb0acb51cbb01859b8c7736b978957d4dcad83bd177edb65e4d", hma[0].sha256)
		val pif = HideReleaseFeed.parse(pifBody, pifEntry)!!
		assertEquals("v19", pif[0].version)
		assertEquals("PlayIntegrityFork-v19.zip", pif[0].assetName)
		assertEquals("83b4d5f32743805c5b5a69361d73b8ab9c095325e24f20711afa1abea837b58f", pif[0].sha256)
	}

	@Test fun `versions compare the way these projects number them`() {
		assertTrue(HideVersions.isNewer("oss-179", "oss-177"))
		assertTrue(HideVersions.isNewer("v19", "v18"))
		assertTrue(HideVersions.isNewer("v19.1", "v19"))
		assertTrue(HideVersions.isNewer("oss-1000", "oss-999"))
		assertFalse(HideVersions.isNewer("v19", "v19"))
		assertFalse(HideVersions.isNewer("oss-177", "oss-179"))
		assertFalse("no number: no claim", HideVersions.isNewer("latest", "v19"))
	}

	@Test fun `a feed only takes assets of its own repository, drafts and pre-releases out`() {
		val body = """[{"tag_name":"oss-300","draft":true,"prerelease":false,"assets":[{"name":"HMA-OSS-ZYGISK-oss-300-release.zip","size":1,"browser_download_url":"https://github.com/frknkrc44/HMA-OSS/releases/download/oss-300/HMA-OSS-ZYGISK-oss-300-release.zip"}]},
			{"tag_name":"oss-290","draft":false,"prerelease":true,"assets":[{"name":"HMA-OSS-ZYGISK-oss-290-release.zip","size":1,"browser_download_url":"https://github.com/frknkrc44/HMA-OSS/releases/download/oss-290/HMA-OSS-ZYGISK-oss-290-release.zip"}]},
			{"tag_name":"oss-280","draft":false,"prerelease":false,"assets":[{"name":"HMA-OSS-ZYGISK-oss-280-release.zip","size":1,"browser_download_url":"https://evil.example/HMA-OSS-ZYGISK-oss-280-release.zip"}]},
			{"tag_name":"oss-270","draft":false,"prerelease":false,"assets":[{"name":"HMA-OSS-ZYGISK-oss-270-release.zip","size":1,"browser_download_url":"https://github.com/frknkrc44/HMA-OSS/releases/download/oss-270/HMA-OSS-ZYGISK-oss-270-release.zip"}]}]"""
		val r = HideReleaseFeed.parse(body, hmaEntry)!!
		assertEquals(listOf("oss-270"), r.map { it.version })
		assertNull(r[0].sha256)
	}

	@Test fun `an installed module with a newer release is an update keyed by its module id`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("hma_oss_zygisk", "oss-177"); d.module("playintegrityfix", "v18")
		val found = updates(d).refresh()
		assertEquals(
			mapOf(
				"hma_oss_zygisk" to Update("oss-177", "oss-179", "https://github.com/frknkrc44/HMA-OSS/releases/download/oss-179/HMA-OSS-ZYGISK-oss-179-release.zip"),
				"playintegrityfix" to Update("v18", "v19", "https://github.com/osm0sis/PlayIntegrityFork/releases/download/v19/PlayIntegrityFork-v19.zip")
			),
			found
		)
	}

	@Test fun `up to date, not installed and already pending give no update`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("hma_oss_zygisk", "oss-179")
		assertTrue(updates(d).refresh().isEmpty())
		val pending = DeviceDir(tmp.newFolder()); pending.module("hma_oss_zygisk", "oss-175", pending = "oss-179"); pending.module("playintegrityfork", "v18", pending = "v19")
		assertTrue("a pending install counts as installed", updates(pending).refresh().isEmpty())
		assertTrue(updates(DeviceDir(tmp.newFolder())).refresh().isEmpty())
	}

	@Test fun `the flow carries the result and the asset digest can be looked up`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("hma_oss_zygisk", "oss-175")
		val u = updates(d)
		u.refresh()
		val update = u.current["hma_oss_zygisk"]!!
		assertEquals("c7b99d668db58bb0acb51cbb01859b8c7736b978957d4dcad83bd177edb65e4d", u.assetFor(update.url)!!.sha256)
		assertNull(u.assetFor("https://example.com/other.zip"))
		assertEquals(update, u.updates.first()["hma_oss_zygisk"])
	}

	@Test fun `offline keeps the saved release list and the answer is cached by ETag`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("hma_oss_zygisk", "oss-175")
		val cache = tmp.newFolder()
		var seen: String? = null
		val first = HideUpdates(LocalSh(), HideReleaseFeed(fakeClient { serve(it) }, cache, { 5L }, Dispatchers.Unconfined), catalog, d.root.path)
		assertEquals(1, first.refresh().size)
		val offline = HideUpdates(LocalSh(), HideReleaseFeed(fakeClient { seen = it.header("If-None-Match"); throw IOException("down") }, cache, { 9L }, Dispatchers.Unconfined), catalog, d.root.path)
		assertEquals("a stale list still finds the update", 1, offline.refresh().size)
		assertEquals("\"e1\"", seen)
		assertTrue(offline.feeds.value["hma"]!!.stale)
	}

	@Test fun `the bundled catalog is valid and kept apart from engines json`() {
		assertEquals(setOf("hma", "pif"), catalog.modules.map { it.key }.toSet())
		assertTrue(hmaEntry.matchesAsset("HMA-OSS-ZYGISK-oss-179-release.zip"))
		assertFalse(hmaEntry.matchesAsset("translators.json"))
		assertTrue(pifEntry.matchesAsset("PlayIntegrityFork-v19.zip"))
		assertEquals(listOf("playintegrityfork", "playintegrityfix"), pifEntry.moduleIds)
		assertEquals("autopif4.sh", pifEntry.updater!!.script)
	}
}
