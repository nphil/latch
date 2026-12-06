package net.nateshome.rootmanager.feature.discover

import net.nateshome.rootmanager.core.engine.Module
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateMergeTest {
	private fun mod(id: String, code: Int, pendingRemove: Boolean = false) =
		Module(id, id, "v$code", code, "a", pendingRemove = pendingRemove, updateJson = "https://x.example/$id.json")

	private fun v(name: String, code: Long) = Fixtures.version(name, code)
	private fun offer(code: Long, repo: String = "Repo", url: String = REPO) = listOf(RepoOffer(v("r$code", code), repo, url))

	/** Every installed module here is pinned to [REPO], the repository the offers come from. */
	private fun merge(installed: List<Module>, repo: Map<String, List<RepoOffer>>, own: Map<String, VersionItem>, ignored: Set<String>) =
		UpdateMerge.merge(installed, repo, own, ignored, installed.associate { it.id to REPO })

	@Test fun nothingNewerMeansNoUpdate() {
		val out = merge(listOf(mod("a", 10)), mapOf("a" to offer(10)), mapOf("a" to v("o9", 9)), emptySet())
		assertTrue(out.isEmpty())
	}

	@Test fun repositoryAloneOffersUpdate() {
		val out = merge(listOf(mod("a", 10)), mapOf("a" to offer(12, "Fixture")), emptyMap(), emptySet()).single()
		assertEquals(UpdateSource.REPOSITORY, out.source)
		assertEquals("Fixture", out.sourceName)
		assertEquals("r12", out.update.latest)
		assertEquals("v10", out.update.current)
	}

	@Test fun moduleOwnJsonAloneOffersUpdate() {
		val out = merge(listOf(mod("a", 10)), emptyMap(), mapOf("a" to v("o11", 11)), emptySet()).single()
		assertEquals(UpdateSource.MODULE, out.source)
		assertEquals("o11", out.version.version)
	}

	@Test fun higherVersionCodeWins() {
		val a = merge(listOf(mod("a", 10)), mapOf("a" to offer(15)), mapOf("a" to v("o12", 12)), emptySet()).single()
		assertEquals(UpdateSource.REPOSITORY, a.source)
		val b = merge(listOf(mod("a", 10)), mapOf("a" to offer(12)), mapOf("a" to v("o15", 15)), emptySet()).single()
		assertEquals(UpdateSource.MODULE, b.source)
	}

	@Test fun aTieGoesToTheModulesOwnJson() {
		val out = merge(listOf(mod("a", 10)), mapOf("a" to offer(12)), mapOf("a" to v("o12", 12)), emptySet()).single()
		assertEquals(UpdateSource.MODULE, out.source)
	}

	@Test fun aLowerCandidateNeverWinsEvenIfTheOtherIsOld() {
		// own is not newer than installed, so only the repository counts
		val out = merge(listOf(mod("a", 10)), mapOf("a" to offer(11)), mapOf("a" to v("o8", 8)), emptySet()).single()
		assertEquals(UpdateSource.REPOSITORY, out.source)
	}

	@Test fun removedAndUnknownModulesAreSkipped() {
		val installed = listOf(mod("gone", 1, pendingRemove = true), mod("unknown", -1), mod("ok", 1))
		val offers = installed.associate { it.id to offer(5) }
		assertEquals(listOf("ok"), merge(installed, offers, emptyMap(), emptySet()).map { it.module.id })
	}

	@Test fun mutedModulesAreFlaggedNotDropped() {
		val out = merge(listOf(mod("a", 1), mod("b", 1)), mapOf("a" to offer(5), "b" to offer(5)), emptyMap(), setOf("b"))
		assertFalse(out.first { it.module.id == "a" }.ignored)
		assertTrue(out.first { it.module.id == "b" }.ignored)
	}

	@Test fun repoOffersPickHighestCodeAndSkipDisabledAndHttp() {
		fun state(url: String, enabled: Boolean, vararg m: OnlineModule) =
			RepoState(Repo(url, url, enabled), RepoIndex(url, m.toList()))
		val insecure = Fixtures.stevenblock.copy(id = "http_only", versions = listOf(VersionItem(1.0, "1", 9, "http://x.example/a.zip", 1, "")))
		val offers = UpdateMerge.repoOffers(
			listOf(
				state("one", true, Fixtures.stevenblock, insecure),
				state("two", true, Fixtures.stevenblock.copy(versions = listOf(Fixtures.version("v3.0", 3000)))),
				state("off", false, Fixtures.stevenblock.copy(versions = listOf(Fixtures.version("v9.0", 9000))))
			)
		)
		// one offer per repository, so a module is never silently taken over by the repository that claims the higher code
		assertEquals(listOf("one" to "v2.1", "two" to "v3.0"), offers["stevenblock"]?.map { it.repoUrl to it.version.version })
		assertNull(offers["http_only"])
	}

	@Test fun updateJsonReadsTheModuleFormat() {
		val ok = UpdateJson.parse("""{"version":"v2.2","versionCode":2200,"zipUrl":"https://x.example/a.zip","changelog":"https://x.example/c.md"}""")
		assertEquals(2200L, ok?.versionCode)
		assertEquals("https://x.example/c.md", ok?.changelog)
		assertNull(UpdateJson.parse("""{"version":"v2.2","versionCode":2200,"zipUrl":"http://x.example/a.zip"}"""))
		assertNull(UpdateJson.parse("not json"))
		assertNull(UpdateJson.parse("""{"version":"x"}"""))
	}

	@Test fun anotherRepositoryCannotTakeOverAnInstalledModule() {
		// Pinned to REPO; "evil" claims the same id with a much higher code. The installed source's version wins.
		val offers = mapOf("a" to (offer(12) + RepoOffer(v("evil99", 99), "Evil", "https://evil/")))
		val out = UpdateMerge.merge(listOf(mod("a", 10)), offers, emptyMap(), emptySet(), mapOf("a" to REPO)).single()
		assertEquals("r12", out.version.version)
		assertFalse(out.needsApproval)
		assertTrue(out.installable)
	}

	@Test fun anUpdateFromAnUntrustedRepositoryNeedsApproval() {
		val offers = mapOf("a" to listOf(RepoOffer(v("evil99", 99), "Evil", "https://evil/")))
		for (origins in listOf(emptyMap(), mapOf("a" to REPO))) {
			val out = UpdateMerge.merge(listOf(mod("a", 10)), offers, emptyMap(), emptySet(), origins).single()
			assertTrue(out.needsApproval)
			assertFalse(out.installable)
			assertEquals("https://evil/", out.repoUrl)
		}
	}

	@Test fun theModulesOwnFeedBeatsAnUntrustedRepository() {
		val offers = mapOf("a" to listOf(RepoOffer(v("evil99", 99), "Evil", "https://evil/")))
		val out = UpdateMerge.merge(listOf(mod("a", 10)), offers, mapOf("a" to v("o11", 11)), emptySet(), emptyMap()).single()
		assertEquals(UpdateSource.MODULE, out.source)
		assertFalse(out.needsApproval)
	}

	@Test fun blacklistedModulesAreFlaggedAndNotInstallable() {
		val out = UpdateMerge.merge(listOf(mod("a", 10)), mapOf("a" to offer(12)), emptyMap(), emptySet(), mapOf("a" to REPO), setOf("a")).single()
		assertTrue(out.blocked)
		assertFalse(out.installable)
	}

	private companion object {
		const val REPO = "https://repo.example/"
	}
}
