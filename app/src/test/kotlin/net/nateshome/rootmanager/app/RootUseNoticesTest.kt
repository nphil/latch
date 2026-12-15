package net.nateshome.rootmanager.app

import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.engine.SuAction
import net.nateshome.rootmanager.core.engine.SuLogEntry
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Test

class RootUseNoticesTest {
	private var now = 1_000_000L
	private val own = 10361
	private val notices = RootUseNotices(own) { now }

	private fun row(id: Long, uid: Int = 10350, action: SuAction = SuAction.ALLOW, name: String = "Terminal", age: Long = 1_000) =
		SuLogEntry(now - age, uid, 1, 0, "pkg$uid", name, "sh", action, id = id)

	@Test fun theFirstLookOnlySetsTheBaseline() {
		val plan = notices.plan(listOf(row(7), row(8)), AppSettings.NO_ROW, emptySet())
		assertEquals(RootUsePlan(8, emptyList()), plan)
	}

	@Test fun onlyRowsNewerThanTheLastSeenIdAreShown() {
		val plan = notices.plan(listOf(row(9, name = "New"), row(8, uid = 10351, name = "Old")), 8, emptySet())
		assertEquals(RootUsePlan(9, listOf(RootUseLine(10350, "New", denied = false))), plan)
		assertEquals(emptyList<RootUseLine>(), notices.plan(listOf(row(9)), 9, emptySet()).lines)
	}

	@Test fun aBurstFromOneAppIsOneNoticeUntilTenSecondsPass() {
		val burst = (9L..20L).map { row(it) }
		assertEquals(1, notices.plan(burst, 8, emptySet()).lines.size)
		now += 5_000
		assertEquals(0, notices.plan(listOf(row(21)), 20, emptySet()).lines.size)
		now += 6_000
		assertEquals(1, notices.plan(listOf(row(22)), 21, emptySet()).lines.size)
	}

	@Test fun differentAppsAndDeniedUsesGetTheirOwnNotice() {
		val plan = notices.plan(
			listOf(row(9), row(10, uid = 10351, name = "Backup"), row(11, action = SuAction.DENY)), 8, emptySet()
		)
		assertEquals(
			listOf("Terminal used root", "Backup used root", "Terminal was denied root"),
			plan.lines.map { it.text }
		)
	}

	@Test fun anAppWithItsSwitchOffIsSkippedButItsRowsAreStillCounted() {
		val plan = notices.plan(listOf(row(9), row(10, uid = 10351)), 8, setOf(10350))
		assertEquals(listOf(10351), plan.lines.map { it.uid })
		assertEquals(10, plan.lastRowId)
	}

	@Test fun thisAppAndUidZeroAreNeverShown() {
		val plan = notices.plan(listOf(row(9, uid = own), row(10, uid = 1_000_000 + own), row(11, uid = 0)), 8, emptySet())
		assertEquals(emptyList<RootUseLine>(), plan.lines)
		assertEquals(11, plan.lastRowId)
	}

	@Test fun rowsFromWhileTheAppWasAsleepAreNotAnnounced() {
		val plan = notices.plan(listOf(row(9, age = 5 * 60_000)), 8, emptySet())
		assertEquals(emptyList<RootUseLine>(), plan.lines)
		assertEquals(9, plan.lastRowId)
	}

	@Test fun aRestartedHistoryStartsFromItsEnd() {
		assertEquals(RootUsePlan(2, emptyList()), notices.plan(listOf(row(1), row(2)), 50, emptySet()))
	}

	@get:org.junit.Rule val tmp = org.junit.rules.TemporaryFolder()

	private fun settings(scope: kotlinx.coroutines.CoroutineScope) =
		net.nateshome.rootmanager.core.data.Settings.create(tmp.newFolder().resolve("s.preferences_pb"), scope)

	@Test fun withNoticesOffTheHistoryIsNotEvenRead() = kotlinx.coroutines.runBlocking {
		val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.Job())
		val settings = settings(scope)
		settings.update { it.copy(rootUseNotice = net.nateshome.rootmanager.core.data.RootUseNotice.OFF) }
		var reads = 0
		RootUseHandler({ reads++; emptyList() }, settings, notices) { _, _ -> }.handle()
		assertEquals(0, reads)
		scope.cancel()
	}

	@Test fun aMissingCopyChangesNothingAndNeverShows() = kotlinx.coroutines.runBlocking {
		val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.Job())
		val settings = settings(scope)
		var shown = 0
		RootUseHandler({ null }, settings, notices) { _, _ -> shown++ }.handle()
		assertEquals(0, shown)
		assertEquals(AppSettings.NO_ROW, settings.flow.first().rootUseLastRowId)
		scope.cancel()
	}

	@Test fun aBroadcastDuringARunIsDropped() = kotlinx.coroutines.runBlocking {
		val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.Job())
		val settings = settings(scope)
		val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
		val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
		var reads = 0
		val handler = RootUseHandler({ reads++; entered.complete(Unit); kotlinx.coroutines.runBlocking { gate.await() }; emptyList() }, settings, notices) { _, _ -> }
		val first = scope.launch { handler.handle() }
		entered.await()
		handler.handle()
		gate.complete(Unit)
		first.join()
		assertEquals(1, reads)
		scope.cancel()
	}

	@Test fun theAppsOwnGrantStopsLoggingAndAlertingOnce() = kotlinx.coroutines.runBlocking {
		val engine = net.nateshome.rootmanager.core.fake.FakeEngine()
		quietOwnGrant(engine, 10350)
		val rows = (engine.grants() as net.nateshome.rootmanager.core.Outcome.Ok).value
		val row = rows.first { it.uid == 10350 }
		assertEquals(false, row.logging)
		assertEquals(false, row.notify)
		assertEquals(net.nateshome.rootmanager.core.engine.Policy.ALLOW, row.policy)
		// Another app's row is untouched.
		assertEquals(true, rows.first { it.uid == 10328 }.logging)
	}
}
