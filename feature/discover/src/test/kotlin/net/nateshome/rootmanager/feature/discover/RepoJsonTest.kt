package net.nateshome.rootmanager.feature.discover

import net.nateshome.rootmanager.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoJsonTest {
	private val index = (RepoJson.parse(Fixtures.repoJson) as Outcome.Ok).value

	@Test fun readsRepositoryHeader() {
		assertEquals("Fixture Repo", index.name)
		assertEquals("https://fixture.example/donate", index.donate)
		assertEquals("https://fixture.example/submit", index.submission)
		assertEquals(1, index.formatVersion)
		assertTrue(index.isCompatible)
	}

	@Test fun oneBadEntryCostsOnlyThatEntry() {
		assertEquals(listOf("stevenblock", "encore"), index.modules.map { it.id })
		// the duplicate, the entry without an id and the unreadable one
		assertEquals(3, index.skipped)
		assertEquals("StevenBlock", index.modules.first().name)
	}

	@Test fun readsVersionsTrackAndAntifeatures() {
		val m = index.modules.first()
		assertEquals(listOf(2000L, 2100L), m.versions.map { it.versionCode })
		assertEquals("https://fixture.example/cl-2.1.md", m.versions.last().changelog)
		assertEquals("GIT", m.track.type)
		assertEquals(listOf("Ads", "Tracking"), m.track.antifeatures)
		assertEquals(2100L, m.latestVersion?.versionCode)
	}

	@Test fun readsRequirementsScreenshotsAndLinks() {
		val m = index.modules.first()
		val magisk = m.requirements("magisk")
		assertEquals(24000L, magisk.min)
		assertEquals(listOf("zygisk_lsposed"), magisk.require)
		assertEquals(listOf("arm64-v8a"), magisk.arch)
		// another platform has no manager entry of its own, but the top level arch still applies
		assertNull(m.requirements("kernelsu").min)
		assertEquals(2, m.screenshots.orEmpty().size)
		assertEquals("https://github.com/mikropsoft/StevenBlock", m.readme)
		assertEquals(29, m.minApi)
		assertEquals(36, m.maxApi)
		assertTrue(FeatureTag.SERVICE in m.features!!.tags)
		assertTrue(FeatureTag.WEBUI in m.features!!.tags)
		assertFalse(FeatureTag.ACTION in m.features!!.tags)
	}

	@Test fun oldRootFieldIsKept() {
		assertEquals(">= 24.0", index.modules[1].root?.get("magisk"))
	}

	@Test fun blacklistKeepsValidEntriesOnly() {
		assertEquals(listOf("badmod"), index.blacklist.map { it.id })
		assertEquals("Steals data", index.blacklist.single().notes)
	}

	@Test fun standaloneBlacklistFile() {
		val text = """[{"id":"a","source":"https://x.example/a","notes":"n"},{"id":"b"},{"source":"s"}]"""
		val list = (RepoJson.parseBlacklist(text) as Outcome.Ok).value
		assertEquals(listOf("a"), list.map { it.id })
		assertTrue(RepoJson.parseBlacklist("{}") is Outcome.Err)
	}

	@Test fun notARepository() {
		assertTrue(RepoJson.parse("<html>nope</html>") is Outcome.Err)
		assertTrue(RepoJson.parse("""{"name":"x"}""") is Outcome.Err)
		val empty = RepoJson.parse("""{"name":"x","modules":[]}""")
		assertNotNull((empty as Outcome.Ok).value)
		// a repository from a newer format is read but flagged
		val future = (RepoJson.parse("""{"metadata":{"version":2},"modules":[]}""") as Outcome.Ok).value
		assertFalse(future.isCompatible)
	}

	@Test fun oddMetadataTypesAreIgnoredNotThrown() {
		for (meta in listOf("""{"version":{"x":1},"timestamp":[2]}""", """{"version":[1]}""", "[]", "null", "5")) {
			val r = RepoJson.parse("""{"name":"x","metadata":$meta,"modules":[]}""")
			assertTrue(meta, r is Outcome.Ok)
		}
	}
}
