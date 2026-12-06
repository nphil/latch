package net.nateshome.rootmanager.feature.ask

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.engine.SuNotification
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeInstalledApps
import net.nateshome.rootmanager.core.shell.FakeShell
import net.nateshome.rootmanager.ui.screens.AskChoice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AskControllerTest {
	@get:Rule val tmp = TemporaryFolder()

	private val t0 = 1_800_000_000_000L
	private val nowSeconds = t0 / 1000
	private var now = t0
	private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
	private val shell = FakeShell()
	private val audit by lazy { AuditLog(tmp.newFile("audit.jsonl")) }

	private val mail = 10403 // Mail
	private val wallet = 10401 // Wallet
	private val files = 10322 // Files and Files Pro share this uid

	@After fun tearDown() = scope.cancel()

	private val notifier = RecordingNotifier()

	private class RecordingNotifier(var canPost: Boolean = true) : AskNotifier {
		data class Shown(val delivery: NoticeDelivery, val uid: Int, val text: String)

		val shown = java.util.concurrent.CopyOnWriteArrayList<Shown>()
		override fun canPostNotifications() = canPost
		override fun show(delivery: NoticeDelivery, uid: Int, text: String) {
			shown += Shown(delivery, uid, text)
		}
	}

	private fun controller(engine: RootEngine) = AskController(engine, shell, audit, scope, FakeInstalledApps(), notifier, clock = { now })
	private fun emptyEngine() = FakeEngine(grants = emptyList())

	private fun <T> wait(block: suspend () -> T): T = runBlocking { withTimeout(5_000) { block() } }
	private fun AskController.await(stage: Stage, uid: Int? = null) = wait { state.first { it.stage == stage && (uid == null || it.uid == uid) } }
	private fun AskController.nextEvents(count: Int) = wait { events.take(count).toList() }
	private fun entries(): List<AuditEntry> = runBlocking { audit.entries() }
	private fun grantOf(engine: RootEngine, uid: Int): Grant? = runBlocking { engine.grants().getOrNull()?.firstOrNull { it.uid == uid } }
	private fun FakeEngine.writes() = operations.filter { it.startsWith("setGrant") }

	private fun markerSync(vararg uids: Int) = HelperState.syncDeny(uids.toSet()).also { shell.reply(it, "") }

	@Test fun allowForTenMinutesWritesAnExpiringRowAndAuditsIt() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING, mail)
		assertEquals("Mail", c.identity(mail)?.label)
		c.choose(AskChoice.ALLOW_10_MIN)
		c.await(Stage.ALLOWED)

		assertEquals(Grant(mail, listOf("com.example.mail"), Policy.ALLOW, until = nowSeconds + 600), grantOf(engine, mail))
		assertEquals(listOf(AuditEntry(t0, "ask", "allow 10 min", "com.example.mail", "uid $mail", true)), entries())
	}

	@Test fun alwaysAllowNeverExpires() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.setRemember(true)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.ALLOWED)
		assertEquals(Grant(mail, listOf("com.example.mail"), Policy.ALLOW, until = 0), grantOf(engine, mail))
		assertEquals(listOf("allow always"), entries().map { it.action })
	}

	@Test fun aPlainDenyStoresNothingButIsAudited() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.DENY)
		c.await(Stage.IDLE)
		assertTrue(engine.writes().isEmpty())
		assertNull(grantOf(engine, mail))
		assertEquals(listOf("deny"), entries().map { it.action })
		assertEquals(listOf<AskUiEvent>(AskUiEvent.Finish), c.nextEvents(1))
	}

	@Test fun alwaysDenyWritesADenyRowAndTheHelperMarker() {
		markerSync()
		val withMail = markerSync(mail)
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.setRemember(true)
		c.choose(AskChoice.ALWAYS_DENY)
		c.await(Stage.IDLE)
		assertEquals(Grant(mail, listOf("com.example.mail"), Policy.DENY, until = 0), grantOf(engine, mail))
		assertEquals(withMail, shell.commands.last())
		assertEquals(listOf("deny always"), entries().map { it.action })
	}

	@Test fun noChoiceInThirtySecondsDeniesAndStoresNothing() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		now = t0 + 30_000
		c.dispatch(AskEvent.Tick(now))
		c.await(Stage.IDLE)
		assertTrue(engine.writes().isEmpty())
		assertEquals(listOf("deny (timeout)"), entries().map { it.action })
		assertEquals(t0 + 30_000, entries().single().timeMillis)
	}

	@Test fun backDeniesAndStoresNothing() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.dismiss()
		c.await(Stage.IDLE)
		assertTrue(engine.writes().isEmpty())
		assertEquals(listOf("deny (dismissed)"), entries().map { it.action })
	}

	@Test fun aRememberedDenyOpensNoWindowAndIsNotAudited() {
		val engine = FakeEngine(grants = listOf(Grant(10357, policy = Policy.DENY)))
		markerSync(10357)
		val c = controller(engine)
		c.submit(10357)
		assertEquals(listOf<AskUiEvent>(AskUiEvent.Finish), c.nextEvents(1))
		assertEquals(Stage.IDLE, c.state.value.stage)
		assertTrue(entries().isEmpty())
		assertEquals(listOf(HelperState.syncDeny(setOf(10357))), shell.commands)
	}

	@Test fun anAppThatIsNotInstalledOpensNoWindow() {
		val c = controller(emptyEngine())
		c.submit(10999)
		assertEquals(listOf<AskUiEvent>(AskUiEvent.Finish), c.nextEvents(1))
		assertEquals(Stage.IDLE, c.state.value.stage)
	}

	@Test fun theSameUidWithinSixtySecondsOpensNoSecondWindow() {
		markerSync()
		val c = controller(emptyEngine())
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.DENY)
		c.await(Stage.IDLE)
		c.nextEvents(1) // Finish of the first window
		now = t0 + 10_000
		c.submit(mail)
		assertEquals(listOf<AskUiEvent>(AskUiEvent.Finish), c.nextEvents(1))
		assertEquals(Stage.IDLE, c.state.value.stage)
		assertEquals(1, entries().size)
	}

	@Test fun aSharedUidShowsEveryAppAndStoresThemAll() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(files)
		c.await(Stage.ASKING)
		val app = c.identity(files)!!
		assertEquals("Files, Files Pro", app.label)
		assertEquals("com.example.files, com.example.files.pro", app.packageText)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.ALLOWED)
		assertEquals(listOf("com.example.files", "com.example.files.pro"), grantOf(engine, files)?.packages)
	}

	@Test fun requestsAreShownOneAtATime() {
		markerSync()
		val c = controller(emptyEngine())
		c.submit(mail)
		c.submit(wallet)
		c.await(Stage.ASKING, mail)
		assertEquals(listOf(wallet), c.state.value.queue)
		c.choose(AskChoice.DENY)
		c.await(Stage.ASKING, wallet)
		assertEquals(emptyList<Int>(), c.state.value.queue)
		c.choose(AskChoice.DENY)
		c.await(Stage.IDLE)
		assertEquals(listOf("com.example.mail", "com.example.wallet"), entries().map { it.target })
	}

	@Test fun reopenAfterAllowOpensTheAppThenCloses() {
		markerSync()
		val c = controller(emptyEngine())
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALLOW_10_MIN)
		c.await(Stage.ALLOWED)
		c.reopen()
		val events = c.nextEvents(2)
		assertEquals(AskUiEvent.Reopen(c.identity(mail)!!, more = false), events[0])
		assertEquals(AskUiEvent.Finish, events[1])
	}

	@Test fun reopenWithAnotherRequestWaitingSaysSo() {
		markerSync()
		val c = controller(emptyEngine())
		c.submit(mail)
		c.submit(wallet)
		c.await(Stage.ASKING, mail)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.ALLOWED)
		c.reopen()
		assertEquals(AskUiEvent.Reopen(c.identity(mail)!!, more = true), c.nextEvents(1).single())
		c.await(Stage.ASKING, wallet)
	}

	@Test fun anAllowThatCouldNotBeWrittenIsReportedAuditedAndNeverShownAsAllowed() {
		val engine = FakeEngine(capabilities = Capability.entries.toSet() - Capability.GRANTS)
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.IDLE)
		val events = c.nextEvents(2)
		assertTrue(events[0] is AskUiEvent.Failed)
		assertEquals(AskUiEvent.Finish, events[1])
		val entry = entries().single()
		assertEquals("allow always", entry.action)
		assertFalse(entry.ok)
	}

	@Test fun anEngineWithoutExpiringRowsStillAllowsAlways() {
		markerSync()
		val engine = FakeEngine(grants = emptyList(), capabilities = Capability.entries.toSet() - Capability.GRANT_EXPIRY)
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALLOW_10_MIN)
		c.await(Stage.IDLE)
		assertTrue(c.nextEvents(1).single() is AskUiEvent.Failed)
		assertFalse(entries().single().ok)
		now = t0 + 61_000
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.ALLOWED)
		assertEquals(Policy.ALLOW, grantOf(engine, mail)?.policy)
	}

	@Test fun aMarkerFolderThatCouldNotBeWrittenIsNotedInTheAuditEntry() {
		// No reply recorded for the marker command: the shell answers like a missing program.
		val c = controller(emptyEngine())
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALWAYS_DENY)
		c.await(Stage.IDLE)
		val entry = entries().single()
		assertTrue(entry.ok)
		assertTrue(entry.detail.contains("deny marker not written"))
	}

	private fun engineWithNotification(mode: Int) = FakeEngine(grants = emptyList(), settings = mapOf(SettingKey.SU_NOTIFICATION to mode))

	@Test fun anAllowIsAnnouncedInTheWayTheEngineSettingAsks() {
		markerSync()
		val c = controller(engineWithNotification(SuNotification.STATUS_BAR.raw))
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALLOW_10_MIN)
		c.await(Stage.ALLOWED)
		assertEquals(listOf(RecordingNotifier.Shown(NoticeDelivery.STATUS_BAR, mail, "Root allowed for Mail, 10 min")), notifier.shown.toList())
	}

	@Test fun withoutNotificationPermissionTheStatusBarNoticeBecomesAToast() {
		markerSync()
		notifier.canPost = false
		val c = controller(engineWithNotification(SuNotification.STATUS_BAR.raw))
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.ALLOWED)
		assertEquals(listOf(NoticeDelivery.TOAST), notifier.shown.map { it.delivery })
	}

	@Test fun everyKindOfDenyIsAnnouncedAndNoneStaysQuiet() {
		markerSync()
		val c = controller(engineWithNotification(SuNotification.TOAST.raw))
		c.submit(mail)
		c.await(Stage.ASKING)
		now = t0 + 30_000
		c.dispatch(AskEvent.Tick(now))
		c.await(Stage.IDLE)
		assertEquals(listOf(RecordingNotifier.Shown(NoticeDelivery.TOAST, mail, "Root denied for Mail")), notifier.shown.toList())

		notifier.shown.clear()
		now = t0 + 100_000
		val quiet = controller(engineWithNotification(SuNotification.NONE.raw))
		quiet.submit(wallet)
		quiet.await(Stage.ASKING)
		quiet.choose(AskChoice.ALWAYS_DENY)
		quiet.await(Stage.IDLE)
		assertTrue(notifier.shown.isEmpty())
	}

	@Test fun aDecisionThatCouldNotBeWrittenIsNotAnnounced() {
		val c = controller(FakeEngine(capabilities = Capability.entries.toSet() - Capability.GRANTS))
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.IDLE)
		assertTrue(notifier.shown.isEmpty())
	}
}
