package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.shell.FakeShell
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** "Update all" and "Try again" from the queue, against a local server and an engine whose modules the test changes. */
class DiscoverViewModelTest {
	@get:Rule val tmp = TemporaryFolder()
	private val http = UrlPolicy(allowHttp = true)
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
	private val server = MockWebServer()
	private val files = ConcurrentHashMap<String, ByteArray>()
	private val hits = ConcurrentHashMap<String, Int>()
	private val handed = CopyOnWriteArrayList<Triple<File, String, String?>>()
	private lateinit var store: DiscoverStore
	private lateinit var client: OkHttpClient
	private lateinit var engine: ModulesEngine
	private lateinit var feed: UpdateFeed
	private lateinit var vm: DiscoverViewModel

	@After fun stop() {
		server.shutdown()
		scope.cancel()
	}

	private fun json(vararg mods: Pair<String, Int>) = """
		{ "name": "T", "metadata": { "version": 1, "timestamp": 1796000000.0 }, "modules": [ ${
		mods.joinToString(",") { (id, code) ->
			"""{ "id": "$id", "name": "${id.uppercase()}", "version": "v$code", "versionCode": $code, "author": "x",
			   "track": { "type": "GIT", "added": 1690000000.0 },
			   "versions": [ { "timestamp": 1790000000.0, "version": "v$code", "versionCode": $code, "zipUrl": "${server.url("/$id.zip")}" } ] }"""
		}
	} ] }
	""".trimIndent()

	/** Modules [installed] (id to code) with a trusted catalogue offering [offered]; each zip says what [zips] says. */
	private suspend fun start(installed: Map<String, Int>, offered: Map<String, Int>, trusted: Boolean = true) {
		server.dispatcher = object : Dispatcher() {
			override fun dispatch(request: RecordedRequest): MockResponse {
				val path = request.path.orEmpty()
				hits.merge(path, 1, Int::plus)
				val body = files[path] ?: return MockResponse().setResponseCode(404)
				return MockResponse().setBody(Buffer().write(body))
			}
		}
		server.start()
		files["/repo/json/modules.json"] = json(*offered.toList().toTypedArray()).toByteArray()
		store = DiscoverStore.create(File(tmp.newFolder(), "discover.preferences_pb"), scope, http)
		client = DiscoverHttp.newClient(tmp.newFolder(), http)
		engine = ModulesEngine(FakeEngine(), installed.map { (id, code) -> Module(id, id.uppercase(), "v$code", code, "x") })
		val svc = RepoService(client, store, scope, { 1L }, http, blacklistUrl = null)
		svc.add(server.url("/repo/").toString())
		if (trusted) installed.keys.forEach { store.trustOrigin(it, server.url("/repo/").toString()) }
		feed = UpdateFeed(engine, svc, store, client, scope, { 1L }, http)
		feed.refresh(force = true)
		val env = DiscoverEnvironment(
			engine, FakeShell(), AuditLog(File(tmp.newFolder(), "audit.log")), store, svc, feed, client, tmp.newFolder(),
			onInstallZip = { zip, name, id -> handed += Triple(zip, name, id) },
			device = DeviceInfo("test", listOf("arm64-v8a"), 34), policy = http, clockMillis = { 1L }
		)
		vm = DiscoverViewModel(env, scope)
	}

	private fun zip(id: String, code: Int, zipId: String = id) {
		files["/$id.zip"] = moduleZip("id=$zipId\nversion=v$code\nversionCode=$code")
	}

	private suspend fun until(what: String, check: () -> Boolean) {
		withTimeout(10_000) { while (!check()) delay(10) }
	}

	private fun row(id: String) = vm.queue.value.updates.firstOrNull { it.id == id }

	@Test fun oneTapDownloadsOnceHandsOverOnceAndASecondTapIsIgnored() = runBlocking {
		start(mapOf("a" to 1, "b" to 1), mapOf("a" to 2, "b" to 5))
		zip("a", 2)
		zip("b", 5)
		until("both rows") { vm.queue.value.updates.size == 2 }
		vm.updateAll()
		until("both handed on") { handed.size == 2 }
		assertEquals(setOf("a", "b"), handed.map { it.third }.toSet())
		// The console now has them: a second tap, here or on one row, must not queue them again or fetch them again.
		until("ledger") { vm.queue.value.updates.all { it.progress == ItemProgress.Installing } }
		vm.updateAll()
		vm.updateOne("a")
		delay(100)
		assertEquals(2, handed.size)
		assertEquals(1, hits["/a.zip"])
		assertEquals(1, hits["/b.zip"])
		// The console reports back: both leave the list at once, with no refresh.
		engine.list = engine.list.map { it.copy(version = "new", versionCode = if (it.id == "a") 2 else 5, pendingUpdate = true) }
		feed.installFinished("a", ok = true)
		feed.installFinished("b", ok = true)
		assertTrue(vm.queue.value.updates.isEmpty())
		assertTrue(feed.updates.value.isEmpty())
		// Installed, waiting for a reboot: counted as installed, and the Updates tab says so.
		assertEquals(listOf("A", "B"), vm.queue.value.rebootPending)
	}

	@Test fun tryAgainAfterAFailedInstallStartsAtTheInstallNotTheDownload() = runBlocking {
		start(mapOf("a" to 1), mapOf("a" to 2))
		zip("a", 2)
		until("row") { row("a") != null }
		vm.updateOne("a")
		until("handed") { handed.size == 1 }
		feed.installFinished("a", ok = false, reason = "Not enough space")
		// The batch removes its own "Ready" mark just after the hand-over, so the ledger's reason shows a moment later.
		until("reason shown") { row("a")?.progress == ItemProgress.Failed("Not enough space") }
		until("handed again") { if (handed.size < 2) vm.updateOne("a"); handed.size == 2 }
		assertEquals(1, hits["/a.zip"])
		assertNull((row("a")?.progress as? ItemProgress.Failed))
	}

	@Test fun aFailedDownloadShowsItsReasonAndTryAgainFetchesOnlyThatOne() = runBlocking {
		start(mapOf("a" to 1, "b" to 1), mapOf("a" to 2, "b" to 5))
		zip("b", 5)
		until("rows") { vm.queue.value.updates.size == 2 }
		vm.updateAll()
		until("b handed") { handed.size == 1 }
		until("a failed") { row("a")?.progress is ItemProgress.Failed }
		assertEquals("b", handed.single().third)
		assertTrue((row("a")?.progress as ItemProgress.Failed).message.contains("404"))
		zip("a", 2)
		// A tap while the first batch is still finishing is ignored by design, so tap until one is taken.
		until("a handed") { if (handed.size < 2) vm.updateOne("a"); handed.size == 2 }
		assertEquals(1, hits["/b.zip"])
	}

	@Test fun aZipThatIsNotNewerThanWhatIsInstalledIsNotInstalledAndStopsBeingOffered() = runBlocking {
		// The catalogue says 60507; the zip's own module.prop says 1, which is what is installed.
		start(mapOf("a" to 1), mapOf("a" to 60507))
		files["/a.zip"] = moduleZip("id=a\nversion=v1\nversionCode=1")
		until("row") { row("a") != null }
		vm.updateOne("a")
		until("told why") { vm.message.value != null }
		until("offer withdrawn") { feed.available.value.isEmpty() }
		assertTrue(handed.isEmpty())
		assertTrue(vm.message.value!!.text.contains("not newer"))
		// And it does not come back with the next catalogue check.
		feed.refresh(force = true)
		assertTrue(feed.available.value.isEmpty())
	}

	@Test fun aZipForAnotherModuleIsNeverHandedOn() = runBlocking {
		start(mapOf("a" to 1), mapOf("a" to 2))
		zip("a", 2, zipId = "other")
		until("row") { row("a") != null }
		vm.updateOne("a")
		until("told why") { vm.message.value != null }
		assertTrue(handed.isEmpty())
		assertTrue(vm.message.value!!.text.contains("\"other\""))
	}

	@Test fun approvingASourceOnceIsEnoughAndIsRemembered() = runBlocking {
		start(mapOf("a" to 1), mapOf("a" to 2), trusted = false)
		zip("a", 2)
		until("needs approval") { vm.queue.value.approvals.size == 1 }
		vm.approveSource("a")
		until("offered") { vm.queue.value.updates.size == 1 }
		assertTrue(vm.queue.value.approvals.isEmpty())
		assertEquals(setOf(server.url("/repo/").toString()), store.origins.first()["a"])
		assertNotNull(row("a"))
	}

	private fun sha(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

	/** Module "a" at v1 with an update to v2 from an extra source whose published checksum is [published] (given the real one). */
	private suspend fun offerFromSource(published: (actual: String) -> String?): String {
		start(mapOf("a" to 1), emptyMap())
		zip("a", 2)
		val actual = sha(files["/a.zip"]!!)
		feed.addSource(
			"Hide", kotlinx.coroutines.flow.MutableStateFlow(mapOf("a" to net.nateshome.rootmanager.core.engine.Update("v1", "v2", server.url("/a.zip").toString()))),
			expectedSha256 = { published(actual) }
		)
		until("row") { row("a") != null }
		return actual
	}

	@Test fun aSourceChecksumThatMatchesLetsTheUpdateThrough() = runBlocking {
		offerFromSource { it.uppercase() }
		vm.updateAll()
		until("handed") { handed.size == 1 }
	}

	@Test fun aDownloadThatIsNotTheChecksumTheSourcePublishedIsRefusedAndNotKept() = runBlocking {
		offerFromSource { "f".repeat(64) }
		vm.updateAll()
		until("refused") { row("a")?.progress is ItemProgress.Failed }
		assertTrue((row("a")?.progress as ItemProgress.Failed).message.contains("does not match the checksum"))
		assertTrue(handed.isEmpty())
		// The refused file was deleted, so trying again fetches it again instead of reusing it.
		until("fetched again") { if ((hits["/a.zip"] ?: 0) < 2) vm.updateOne("a"); (hits["/a.zip"] ?: 0) >= 2 }
		assertTrue(handed.isEmpty())
	}

	@Test fun anUpdateWithNoPublishedChecksumShowsItsFingerprintAndWaitsForTheUsersOk() = runBlocking {
		val actual = offerFromSource { null }
		vm.updateAll()
		until("waiting") { row("a")?.progress is ItemProgress.NeedsConfirm }
		assertEquals(ItemProgress.NeedsConfirm(actual), row("a")?.progress)
		assertTrue(handed.isEmpty())
		// A tap while the first batch is still finishing is ignored by design, so confirm until one is taken.
		until("handed") { if (handed.isEmpty()) vm.confirmDigest("a"); handed.size == 1 }
		assertEquals(1, hits["/a.zip"])
	}
}
