package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.fake.FakeEngine
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Store, repository service and update feed against a local server. No real network. */
class ServiceTest {
	@get:Rule val tmp = TemporaryFolder()
	private val http = UrlPolicy(allowHttp = true)
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
	private val server = MockWebServer()
	private val files = HashMap<String, String>()
	private val broken = HashSet<String>()
	private lateinit var store: DiscoverStore
	private lateinit var client: OkHttpClient
	private var now = 1_000_000L

	@Before fun start() {
		server.dispatcher = object : Dispatcher() {
			override fun dispatch(request: RecordedRequest): MockResponse {
				val path = request.path.orEmpty()
				if (path in broken) return MockResponse().setResponseCode(503)
				val body = files[path] ?: return MockResponse().setResponseCode(404)
				return MockResponse().setBody(body)
			}
		}
		server.start()
		store = DiscoverStore.create(File(tmp.newFolder(), "discover.preferences_pb"), scope, http)
		client = DiscoverHttp.newClient(tmp.newFolder(), http)
	}

	@After fun stop() {
		server.shutdown()
		scope.cancel()
	}

	private fun service() = RepoService(client, store, scope, { now }, http, blacklistUrl = null)
	private fun base() = server.url("/repo/").toString()

	@Test fun addingARepoFetchesItAndRemembersWhenItWasFetched() = runBlocking {
		files["/repo/json/modules.json"] = Fixtures.repoJson
		val svc = service()
		val added = (svc.add(base()) as Outcome.Ok).value
		assertEquals(base(), added.url)
		val state = svc.states.value.single()
		assertEquals(2, state.index?.modules?.size)
		assertFalse(state.stale)
		val saved = store.repos.first().single()
		assertEquals("Fixture Repo", saved.name)
		assertEquals(1_000_000L, saved.fetchedAtMillis)
		assertEquals(2, saved.moduleCount)
	}

	@Test fun anUnreadableRepoIsNotKept() = runBlocking {
		files["/repo/json/modules.json"] = "<html>not a repo</html>"
		val svc = service()
		assertTrue(svc.add(base()) is Outcome.Err)
		assertTrue(store.repos.first().isEmpty())
	}

	@Test fun addingTheSameRepoTwiceIsRefused() = runBlocking {
		files["/repo/json/modules.json"] = Fixtures.repoJson
		val svc = service()
		svc.add(base())
		assertTrue(svc.add(base()) is Outcome.Err)
		assertEquals(1, store.repos.first().size)
	}

	@Test fun productionPolicyRefusesPlainHttp() = runBlocking {
		val prod = DiscoverStore.create(File(tmp.newFolder(), "prod.preferences_pb"), scope)
		assertTrue(prod.addRepo(base()) is Outcome.Err)
	}

	@Test fun aFailedRefreshKeepsTheOldCopyAndSaysStale() = runBlocking {
		files["/repo/json/modules.json"] = Fixtures.repoJson
		val svc = service()
		svc.add(base())
		now += 60_000
		broken += "/repo/json/modules.json"
		svc.refresh(force = true)
		val state = svc.states.value.single()
		assertEquals(2, state.index?.modules?.size)
		assertTrue(state.stale)
		// the time of the last good fetch is not touched by the failure
		assertEquals(1_000_000L, store.repos.first().single().fetchedAtMillis)
		// and it recovers
		broken.clear()
		svc.refresh(force = true)
		assertFalse(svc.states.value.single().stale)
		assertNull(svc.states.value.single().error)
		assertEquals(1_060_000L, store.repos.first().single().fetchedAtMillis)
	}

	@Test fun savedCopiesLoadFromTheDiskCacheWithoutTheNetwork() = runBlocking {
		files["/repo/json/modules.json"] = Fixtures.repoJson
		service().add(base())
		val requests = server.requestCount
		val fresh = service()
		fresh.loadSaved()
		withTimeout(5000) { fresh.states.first { it.singleOrNull()?.index != null } }
		assertEquals(requests, server.requestCount)
	}

	@Test fun removingARepoForgetsIt() = runBlocking {
		files["/repo/json/modules.json"] = Fixtures.repoJson
		val svc = service()
		svc.add(base())
		svc.remove(base())
		assertTrue(svc.states.value.isEmpty())
		assertTrue(store.repos.first().isEmpty())
	}

	@Test fun blacklistFromARepoWarnsOnlyWhileAlertsAreOn() = runBlocking {
		files["/repo/json/modules.json"] = Fixtures.repoJson
		val svc = service()
		svc.add(base())
		assertEquals(setOf("badmod"), withTimeout(5000) { svc.blacklist.first { it.isNotEmpty() } }.keys)
		store.setBlacklistAlerts(false)
		withTimeout(5000) { svc.blacklist.first { it.isEmpty() } }
		store.setBlacklistAlerts(true)
		withTimeout(5000) { svc.blacklist.first { it.isNotEmpty() } }
		Unit
	}

	@Test fun ignoreListIsSavedAndReadBack() = runBlocking {
		store.setIgnored("a", true)
		store.setIgnored("b", true)
		store.setIgnored("a", false)
		assertEquals(setOf("b"), store.ignored.first())
	}

	@Test fun viewPrefsRoundTrip() = runBlocking {
		store.updateView { it.copy(sort = SortBy.NAME, reverse = true, detailed = true, pins = setOf(Pin.INSTALLED)) }
		val p = store.view.first()
		assertEquals(SortBy.NAME, p.sort)
		assertTrue(p.reverse)
		assertTrue(p.detailed)
		assertEquals(setOf(Pin.INSTALLED), p.pins)
	}

	@Test fun feedMergesRepoAndOwnJsonAndHonoursMute() = runBlocking {
		files["/repo/json/modules.json"] = Fixtures.repoJson
		files["/sb.json"] = """{"version":"v2.2","versionCode":2200,"zipUrl":"${server.url("/sb-2.2.zip")}"}"""
		files["/enc.json"] = """{"version":"old","versionCode":1,"zipUrl":"${server.url("/e.zip")}"}"""
		val engine = FakeEngine(
			modules = listOf(
				Module("stevenblock", "StevenBlock", "v2.0", 2000, "a", updateJson = server.url("/sb.json").toString()),
				Module("encore", "Encore", "5.0", 1000, "a", updateJson = server.url("/enc.json").toString())
			)
		)
		val svc = service()
		svc.add(base())
		store.trustOrigin("encore", base())
		val feed = UpdateFeed(engine, svc, store, client, scope, { now }, http)
		feed.refresh(force = true)
		val updates = feed.updates.value
		// StevenBlock: repository has 2100, the module's own file has 2200 -> the module's file wins.
		assertEquals("v2.2", updates["stevenblock"]?.latest)
		// Encore: repository has 1571 > 1000; its own file is older -> the repository's version.
		assertEquals("5.2.2", updates["encore"]?.latest)
		assertEquals(0, feed.status.value.failures)
		assertEquals(1_000_000L, feed.status.value.lastCheckedMillis)

		store.setIgnored("stevenblock", true)
		withTimeout(5000) { feed.updates.first { "stevenblock" !in it } }
		assertEquals(2, feed.available.value.size)
		assertTrue(feed.available.value.first { it.module.id == "stevenblock" }.ignored)
	}

	@Test fun feedCountsOwnFilesThatFail() = runBlocking {
		broken += "/sb.json"
		val engine = FakeEngine(modules = listOf(Module("stevenblock", "S", "v1", 1, "a", updateJson = server.url("/sb.json").toString())))
		val feed = UpdateFeed(engine, service(), store, client, scope, { now }, http)
		feed.refresh()
		assertEquals(1, feed.status.value.failures)
		assertTrue(feed.updates.value.isEmpty())
	}

	@Test fun aRepositoryTheModuleWasNotInstalledFromGetsNoUpdateUntilApproved() = runBlocking {
		files["/repo/json/modules.json"] = Fixtures.repoJson
		val engine = FakeEngine(modules = listOf(Module("encore", "Encore", "5.0", 1000, "a")))
		val svc = service()
		svc.add(base())
		val feed = UpdateFeed(engine, svc, store, client, scope, { now }, http)
		feed.refresh(force = true)
		assertTrue(feed.updates.value.isEmpty())
		val pending = feed.available.value.single()
		assertTrue(pending.needsApproval)
		assertEquals(base(), pending.repoUrl)
		store.trustOrigin("encore", pending.repoUrl)
		assertEquals("5.2.2", withTimeout(5000) { feed.updates.first { it.isNotEmpty() } }["encore"]?.latest)
	}

	@Test fun aBlacklistedModuleNeverReachesTheUpdateList() = runBlocking {
		files["/repo/json/modules.json"] = Fixtures.repoJson.replace("\"id\": \"badmod\"", "\"id\": \"encore\"")
		val engine = FakeEngine(modules = listOf(Module("encore", "Encore", "5.0", 1000, "a")))
		val svc = service()
		svc.add(base())
		store.trustOrigin("encore", base())
		val feed = UpdateFeed(engine, svc, store, client, scope, { now }, http)
		feed.refresh(force = true)
		withTimeout(5000) { feed.available.first { l -> l.any { it.blocked } } }
		assertTrue(feed.updates.value.isEmpty())
		assertTrue(feed.available.value.single().blocked)
	}

	@Test fun anUnreadableIndexIsRemovedFromTheDiskCache() = runBlocking {
		files["/repo/json/modules.json"] = Fixtures.repoJson
		val svc = service()
		svc.add(base())
		files["/repo/json/modules.json"] = """{"metadata":{"version":{}},"modules":"x"}"""
		svc.refresh(force = true)
		val cached = client.cache!!.urls().asSequence().toList()
		assertTrue(cached.toString(), cached.none { it.endsWith("/repo/json/modules.json") })
	}

	@Test fun everyApprovedRepositoryIsKeptNotOnlyTheLastOne() = runBlocking {
		store.trustOrigin("a", "https://one/")
		store.trustOrigin("a", "https://two/")
		store.trustOrigin("a", "https://two/")
		store.trustOrigin("b", "https://one/")
		assertEquals(mapOf("a" to setOf("https://one/", "https://two/"), "b" to setOf("https://one/")), store.origins.first())
	}

	private suspend fun feedWith(installedCode: Int): Pair<UpdateFeed, ModulesEngine> {
		files["/repo/json/modules.json"] = Fixtures.repoJson
		val engine = ModulesEngine(FakeEngine(), listOf(Module("encore", "Encore", "5.0", installedCode, "a")))
		val svc = service()
		svc.add(base())
		store.trustOrigin("encore", base())
		val feed = UpdateFeed(engine, svc, store, client, scope, { now }, http)
		feed.refresh(force = true)
		return feed to engine
	}

	@Test fun aFinishedInstallLeavesTheListWithoutARefresh() = runBlocking {
		val (feed, engine) = feedWith(1000)
		assertEquals("5.2.2", feed.updates.value["encore"]?.latest)
		feed.installStarted("encore")
		// While the zip is with the console the update is neither offered nor startable a second time.
		assertTrue(feed.updates.value.isEmpty())
		assertEquals(InstallStep.Installing, feed.installs.value["encore"])
		engine.list = listOf(Module("encore", "Encore", "5.2.2", 1571, "a", pendingUpdate = true))
		feed.installFinished("encore", ok = true)
		assertTrue(feed.updates.value.isEmpty())
		assertTrue(feed.available.value.isEmpty())
		assertTrue(feed.installs.value.isEmpty())
	}

	@Test fun aFailedInstallKeepsTheUpdateWithItsReasonAndTryAgainWorks() = runBlocking {
		val (feed, _) = feedWith(1000)
		feed.installStarted("encore")
		feed.installFinished("encore", ok = false, reason = "Zip is damaged")
		assertEquals(InstallStep.Failed("Zip is damaged"), feed.installs.value["encore"])
		assertEquals("5.2.2", feed.updates.value["encore"]?.latest)
		feed.clearInstall("encore")
		assertTrue(feed.installs.value.isEmpty())
	}

	@Test fun anInstallThatLeavesTheModuleBelowItsOfferIsNeverOfferedAgain() = runBlocking {
		val (feed, engine) = feedWith(1000)
		feed.installStarted("encore")
		// The catalogue promised 1571; the zip really held 1200. Installing it again would change nothing.
		engine.list = listOf(Module("encore", "Encore", "1.2", 1200, "a"))
		feed.installFinished("encore", ok = true)
		assertTrue(feed.updates.value.isEmpty())
		assertTrue(feed.available.value.isEmpty())
		// And the app remembers across a restart.
		val again = UpdateFeed(engine, service(), store, client, scope, { now }, http)
		again.refresh(force = true)
		assertTrue(again.available.value.isEmpty())
	}

	@Test fun anExtraSourceUpdatesThroughTheSameLedgerAndLeavesWhenTheModuleReportsTheNewVersion() = runBlocking {
		val engine = ModulesEngine(FakeEngine(), listOf(Module("hma", "Hide", "v1.0", 10, "a")))
		val feed = UpdateFeed(engine, service(), store, client, scope, { now }, http)
		feed.refresh(force = true)
		val offers = MutableStateFlow<Map<String, Update>>(emptyMap())
		feed.addSource("Hide", offers)
		offers.value = mapOf("hma" to Update("v1.0", "v1.1", "https://github.com/o/p/releases/download/v1.1/h.zip"))
		withTimeout(5_000) { feed.updates.first { "hma" in it } }
		assertEquals("v1.1", feed.updates.value["hma"]?.latest)
		feed.installStarted("hma")
		assertTrue(feed.updates.value.isEmpty())
		assertEquals(InstallStep.Installing, feed.installs.value["hma"])
		engine.list = listOf(Module("hma", "Hide", "v1.1", 11, "a", pendingUpdate = true))
		feed.installFinished("hma", ok = true)
		// The source still names v1.1 as the latest; the module reports it, so it is installed, awaiting reboot.
		assertTrue(feed.available.value.isEmpty())
		assertTrue(feed.installs.value.isEmpty())
	}

	@Test fun anExtraOfferThatInstallsToAnotherVersionNameIsNotOfferedAgain() = runBlocking {
		val engine = ModulesEngine(FakeEngine(), listOf(Module("hma", "Hide", "v1.0", 10, "a")))
		val feed = UpdateFeed(engine, service(), store, client, scope, { now }, http)
		feed.refresh(force = true)
		feed.addSource("Hide", kotlinx.coroutines.flow.flowOf(mapOf("hma" to Update("v1.0", "v1.1", "https://github.com/o/p/releases/download/v1.1/h.zip"))))
		withTimeout(5_000) { feed.updates.first { "hma" in it } }
		feed.installStarted("hma")
		engine.list = listOf(Module("hma", "Hide", "1.1-r2", 11, "a"))
		feed.installFinished("hma", ok = true)
		assertTrue(feed.available.value.isEmpty())
	}

	@Test fun aSourcesDigestRuleCoversItsAddressesAndOutlivesTheOffer() = runBlocking {
		val engine = ModulesEngine(FakeEngine(), listOf(Module("hma", "Hide", "v1.0", 10, "a")))
		val feed = UpdateFeed(engine, service(), store, client, scope, { now }, http)
		feed.refresh(force = true)
		val withSum = "https://github.com/o/p/releases/download/v1.1/h.zip"
		val withoutSum = "https://github.com/o/q/releases/download/v2/q.zip"
		val unruled = "https://github.com/o/r/releases/download/v3/r.zip"
		val offers = MutableStateFlow(mapOf("hma" to Update("v1.0", "v1.1", withSum), "pif" to Update("1", "2", withoutSum)))
		feed.addSource("Hide", offers, expectedSha256 = { url -> "ABCD".takeIf { url == withSum } })
		feed.addSource("Other", kotlinx.coroutines.flow.flowOf(mapOf("x" to Update("1", "2", unruled))))
		withTimeout(5_000) { feed.updates.first { "hma" in it } }
		assertEquals(Digest.Published("abcd"), feed.digestFor(withSum))
		assertEquals(Digest.Missing, feed.digestFor(withoutSum))
		assertEquals(Digest.Unchecked, feed.digestFor(unruled))
		assertEquals(Digest.Unchecked, feed.digestFor("https://repo.example/never-offered.zip"))
		// The offer going away (installed, or the list refreshed) does not drop the check on a retry.
		offers.value = emptyMap()
		withTimeout(5_000) { feed.available.first { it.isEmpty() } }
		assertEquals(Digest.Published("abcd"), feed.digestFor(withSum))
	}
}
