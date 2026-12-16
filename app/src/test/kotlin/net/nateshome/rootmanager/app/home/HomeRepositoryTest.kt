package net.nateshome.rootmanager.app.home

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.GrantCounts
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.shell.ShellResult
import net.nateshome.rootmanager.core.xposed.FrameworkStatus
import net.nateshome.rootmanager.core.xposed.XposedFramework
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.StatusKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class HomeRepositoryTest {
	@get:Rule val tmp = TemporaryFolder()
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

	@After fun stop() = scope.cancel()

	/** Counts every call that would reach the root shell. */
	private class CountingShell : RootShell {
		val calls = AtomicInteger()
		override suspend fun isRootAvailable(): Boolean { calls.incrementAndGet(); return true }
		override suspend fun run(command: String): ShellResult { calls.incrementAndGet(); return ShellResult(0, emptyList()) }
		override fun stream(command: String) = kotlinx.coroutines.flow.emptyFlow<ShellEvent>()
	}

	private class Engine(
		private val inner: RootEngine = FakeEngine(),
		var grantsResult: (suspend () -> Outcome<List<Grant>>)? = null,
		var statusResult: (suspend () -> Outcome<EngineStatus>)? = null
	) : RootEngine by inner {
		val statusCalls = AtomicInteger()
		override suspend fun status(): Outcome<EngineStatus> { statusCalls.incrementAndGet(); return statusResult?.invoke() ?: inner.status() }
		override suspend fun grants(): Outcome<List<Grant>> = grantsResult?.invoke() ?: inner.grants()
	}

	private class Framework(
		private val inner: XposedFramework = FakeFramework(),
		var statusResult: (suspend () -> Outcome<FrameworkStatus>)? = null
	) : XposedFramework by inner {
		override suspend fun status(): Outcome<FrameworkStatus> = statusResult?.invoke() ?: inner.status()
	}

	private val shell = CountingShell()
	private val visible = CompletableDeferred<Unit>()
	private var now = 10_000_000L

	private fun store(cached: HomeSnapshot? = null): HomeSnapshotStore {
		val f = File(tmp.root, "home-snapshot.json")
		if (cached != null) f.writeText(HomeSnapshotStore.encode(cached))
		return HomeSnapshotStore(f)
	}

	/** Like the app at start-up: the update lists are not loaded yet, so the saved count stands until [updatesReady] completes. */
	private val updatesReady = CompletableDeferred<Unit>()
	private var liveUpdates = kotlinx.coroutines.flow.flowOf(0)

	private fun repo(engine: RootEngine = Engine(), framework: XposedFramework = Framework(), cached: HomeSnapshot? = null) =
		HomeRepository(
			engine, framework, shell,
			checks = { emptyList() }, managerHooks = { emptyList() }, latestRelease = { null },
			pendingVersion = { null }, moduleUpdates = liveUpdates, moduleUpdatesReady = updatesReady,
			appVersion = "1.0", store = store(cached), scope = scope, clockMillis = { now }, onVisibleData = { visible.complete(Unit) }
		)

	/** What the app would have saved on an earlier run, 30 minutes ago and with an older engine version. */
	private fun oldSnapshot() = HomeSnapshot(
		engineName = "Magisk", frameworkName = "Vector",
		engine = Stamped(EngineRead(FakeData.magiskStatus.copy(version = "30.0"), rootGranted = true), now - 30 * 60_000),
		framework = Stamped(FakeData.vectorStatus.copy(version = "2.0"), now - 30 * 60_000),
		modules = Stamped(FakeData.modules.take(2), now - 30 * 60_000),
		grants = Stamped(GrantCounts(3, 1, 2, 0), now - 30 * 60_000),
		moduleUpdateCount = 1
	)

	private fun HomeUi.data() = (state as Loadable.Ready).value

	private fun <T> wait(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

	@Test fun snapshotSurvivesTheFile() {
		val s = oldSnapshot().copy(attention = listOf(Attention(StatusKind.Warn, "Reboot needed", AttentionAction.REBOOT)))
		val file = File(tmp.root, "round.json").apply { writeText(HomeSnapshotStore.encode(s)) }
		assertEquals(s, HomeSnapshotStore(file).cached)
	}

	@Test fun anUnreadableOrForeignSnapshotIsNoSnapshot() {
		assertNull(HomeSnapshotStore(File(tmp.root, "missing.json")).cached)
		assertNull(HomeSnapshotStore(File(tmp.root, "bad.json").apply { writeText("{not json") }).cached)
		val other = HomeSnapshotStore.encode(oldSnapshot()).replace("\"schema\":1", "\"schema\":99")
		assertNull(HomeSnapshotStore(File(tmp.root, "schema.json").apply { writeText(other) }).cached)
	}

	@Test fun saveWritesWhatTheNextStartReads() = wait {
		val file = File(tmp.root, "saved.json")
		HomeSnapshotStore(file).save(oldSnapshot())
		assertEquals(oldSnapshot(), HomeSnapshotStore(file).cached)
	}

	@Test fun firstFrameIsTheSavedHomeBeforeAnyShellCall() {
		val engine = Engine()
		val r = repo(engine, cached = oldSnapshot())
		val ui = r.ui.value
		assertEquals(0, shell.calls.get())
		assertEquals(0, engine.statusCalls.get())
		assertTrue(ui.progress.pending.isEmpty())
		assertEquals("30.0", ui.data().engine.version)
		assertEquals("2.0", ui.data().framework?.version)
		assertEquals(2, ui.data().modules.size)
		assertEquals(GrantCounts(3, 1, 2, 0), ui.data().grantCounts)
		assertEquals(1, ui.data().moduleUpdateCount)
	}

	@Test fun theSavedUpdateCountStandsUntilTheListsAreLoadedThenTheLiveOneReplacesIt() = wait {
		val r = repo(cached = oldSnapshot())
		assertEquals(1, r.ui.value.data().moduleUpdateCount)
		updatesReady.complete(Unit)
		assertEquals(0, r.ui.first { it.data().moduleUpdateCount == 0 }.data().moduleUpdateCount)
	}

	@Test fun aSnapshotOfAnotherEngineIsNotShown() {
		val r = repo(cached = oldSnapshot().copy(engineName = "KernelSU"))
		assertEquals(HomeSection.entries.toSet(), r.ui.value.progress.pending)
	}

	@Test fun noSnapshotShowsThePlaceholderLayoutNotLoading() {
		val ui = repo().ui.value
		assertTrue(ui.state is Loadable.Ready)
		assertEquals(HomeSection.entries.toSet(), ui.progress.pending)
	}

	@Test fun freshReadsReplaceSavedValuesInPlace() = wait {
		val r = repo(cached = oldSnapshot())
		r.refresh()
		visible.await()
		val ui = r.ui.first { !it.progress.refreshing }
		assertEquals(FakeData.magiskStatus.version, ui.data().engine.version)
		assertEquals(FakeData.vectorStatus.version, ui.data().framework?.version)
		assertNull((ui.state as Loadable.Ready).staleAge)
	}

	@Test fun aSlowFrameworkDoesNotHoldBackTheEngine() = wait {
		val release = CompletableDeferred<Unit>()
		val fw = Framework(statusResult = { release.await(); Outcome.ok(FakeData.vectorStatus) })
		val r = repo(framework = fw)
		r.refresh()
		val early = r.ui.first { HomeSection.ENGINE !in it.progress.pending && HomeSection.GRANTS !in it.progress.pending && HomeSection.MODULES !in it.progress.pending }
		assertEquals(FakeData.magiskStatus.version, early.data().engine.version)
		assertTrue(HomeSection.FRAMEWORK in early.progress.pending)
		assertTrue(early.progress.refreshing)
		release.complete(Unit)
		val done = r.ui.first { it.progress.pending.isEmpty() }
		assertEquals(FakeData.vectorStatus.version, done.data().framework?.version)
	}

	@Test fun aFailedReadKeepsTheSavedValueAndSaysItIsOld() = wait {
		val engine = Engine(grantsResult = { Outcome.err(OpError.CommandFailed(1, "database is locked")) })
		val r = repo(engine, cached = oldSnapshot())
		r.refresh()
		visible.await()
		val ui = r.ui.first { !it.progress.refreshing }
		assertEquals(GrantCounts(3, 1, 2, 0), ui.data().grantCounts)
		assertEquals("30 min ago", (ui.state as Loadable.Ready).staleAge)
		// The parts that did read are current.
		assertEquals(FakeData.magiskStatus.version, ui.data().engine.version)
	}

	@Test fun aFailedFirstReadIsUnavailableNotEmpty() = wait {
		val engine = Engine(grantsResult = { Outcome.err(OpError.CommandFailed(1, "database is locked")) })
		val r = repo(engine)
		r.refresh()
		visible.await()
		val ui = r.ui.first { !it.progress.refreshing }
		assertNull(ui.data().grantCounts)
		assertTrue(HomeSection.GRANTS !in ui.progress.pending)
		assertNull((ui.state as Loadable.Ready).staleAge)
	}

	@Test fun anEngineFailureWithNoSavedValueIsAnError() = wait {
		val engine = Engine(statusResult = { Outcome.err(OpError.CommandFailed(1, "boom")) })
		val r = repo(engine)
		r.refresh()
		val ui = r.ui.first { it.state is Loadable.Error }
		assertNotNull((ui.state as Loadable.Error).message)
	}

	@Test fun anEngineFailureWithASavedValueKeepsItMarkedOld() = wait {
		val engine = Engine(statusResult = { Outcome.err(OpError.CommandFailed(1, "boom")) })
		val r = repo(engine, cached = oldSnapshot())
		r.refresh()
		visible.await()
		val ui = r.ui.first { !it.progress.refreshing }
		assertEquals("30.0", ui.data().engine.version)
		assertEquals("30 min ago", (ui.state as Loadable.Ready).staleAge)
	}

	@Test fun refreshesWhileOneIsRunningJoinIt() = wait {
		val gate = CompletableDeferred<Unit>()
		val engine = Engine(statusResult = { gate.await(); Outcome.ok(FakeData.magiskStatus) })
		val r = repo(engine)
		r.refresh(); r.refresh(); r.refresh()
		gate.complete(Unit)
		visible.await()
		assertEquals(1, engine.statusCalls.get())
	}
}
