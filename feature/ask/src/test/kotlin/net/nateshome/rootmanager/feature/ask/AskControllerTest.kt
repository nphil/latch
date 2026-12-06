package net.nateshome.rootmanager.feature.ask

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.awaitCancellation
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.apps.AppSigners
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.engine.MultiuserMode
import net.nateshome.rootmanager.core.fake.FakeData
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

	private class FakeAuth(var required: Boolean = false, var answer: Boolean = true, var hang: Boolean = false) : AskAuth {
		var prompts = 0
		override suspend fun required() = required
		override suspend fun confirm(title: String): Boolean {
			prompts++
			if (hang) awaitCancellation()
			return answer
		}
	}

	private val auth = FakeAuth()
	private var installed: List<AppInfo> = FakeData.apps
	private var signerOf: (String) -> String = { "sig-$it" }

	/** The wall clock can be set apart from the monotonic one; by default they move together. */
	private var wallSkew = 0L
	private fun mono() = now - t0 + 5_000

	private fun controller(engine: RootEngine, authTimeoutMillis: Long = 30_000) = AskController(
		engine, shell, audit, scope, InstalledApps { installed }, notifier, auth,
		AppSigners { pkgs -> pkgs.map(signerOf) },
		clock = { now + wallSkew }, elapsed = ::mono, authTimeoutMillis = authTimeoutMillis,
	)

	private fun AskController.choose(choice: AskChoice) = choose(state.value.token, choice)
	private fun AskController.setRemember(remember: Boolean) = setRemember(state.value.token, remember)
	private fun AskController.reopen() = reopen(state.value.token)
	private fun emptyEngine() = FakeEngine(grants = emptyList())

	private fun <T> wait(block: suspend () -> T): T = runBlocking { withTimeout(5_000) { block() } }
	private fun AskController.await(stage: Stage, uid: Int? = null) = wait { state.first { it.stage == stage && (uid == null || it.uid == uid) } }
	private fun AskController.nextEvents(count: Int) = wait { events.take(count).toList() }
	private fun entries(): List<AuditEntry> = runBlocking { audit.entries() }
	private fun grantOf(engine: RootEngine, uid: Int): Grant? = runBlocking { engine.grants().getOrNull()?.firstOrNull { it.uid == uid } }
	private fun FakeEngine.writes() = operations.filter { it.startsWith("setGrant") }

	private fun markerSync(vararg uids: Int) =
		HelperState.syncDeny(uids.associateWith { 0L }, MultiuserMode.OWNER_ONLY).also { shell.reply(it, "") }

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
		c.dispatch(AskEvent.Tick(mono()))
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
		assertEquals(listOf(HelperState.syncDeny(mapOf(10357 to 0L), MultiuserMode.OWNER_ONLY)), shell.commands)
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

	private fun engineWithNotification(mode: Int) = FakeEngine(grants = emptyList(), settings = mapOf(SettingKey.SU_NOTIFICATION to mode, SettingKey.MULTIUSER_MODE to 0))

	@Test fun anAllowIsAnnouncedInTheWayTheEngineSettingAsks() {
		markerSync()
		val c = controller(engineWithNotification(SuNotification.STATUS_BAR.raw))
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALLOW_10_MIN)
		c.await(Stage.ALLOWED)
		assertEquals(listOf(RecordingNotifier.Shown(NoticeDelivery.STATUS_BAR, mail, "Root allowed for Mail this time")), notifier.shown.toList())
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
		c.dispatch(AskEvent.Tick(mono()))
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

	// ---- device lock (the "confirm with device lock before a grant changes" setting) ----

	@Test fun anAllowWaitsForTheDeviceLockWhenTheSettingIsOn() {
		markerSync()
		auth.required = true
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALLOW_10_MIN)
		c.await(Stage.ALLOWED)
		assertEquals(1, auth.prompts)
		assertEquals(Policy.ALLOW, grantOf(engine, mail)?.policy)
	}

	@Test fun aCancelledDeviceLockStoresNothingAndIsAudited() {
		markerSync()
		auth.required = true
		auth.answer = false
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.IDLE)
		assertTrue(engine.writes().isEmpty())
		assertTrue(c.nextEvents(2)[0] is AskUiEvent.Failed)
		val entry = entries().single()
		assertEquals("allow always", entry.action)
		assertFalse(entry.ok)
		assertTrue(notifier.shown.isEmpty())
	}

	@Test fun aDeviceLockThatNeverAnswersExpiresAndStoresNothing() {
		markerSync()
		auth.required = true
		auth.hang = true
		val engine = emptyEngine()
		val c = controller(engine, authTimeoutMillis = 50)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALLOW_10_MIN)
		c.await(Stage.IDLE)
		assertTrue(engine.writes().isEmpty())
		assertFalse(entries().single().ok)
	}

	@Test fun deniesAndASettingThatIsOffNeverAskForTheLock() {
		markerSync()
		auth.required = true
		val c = controller(emptyEngine())
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALWAYS_DENY)
		c.await(Stage.IDLE)
		auth.required = false
		now = t0 + 61_000
		c.submit(wallet)
		c.await(Stage.ASKING, wallet)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.ALLOWED)
		assertEquals(0, auth.prompts)
	}

	@Test fun theTenMinutesStartWhenTheLockWasConfirmedNotWhenTheButtonWasTapped() {
		markerSync()
		auth.required = true
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		wallSkew = 20_000 // the lock screen took 20 s
		c.choose(AskChoice.ALLOW_10_MIN)
		c.await(Stage.ALLOWED)
		assertEquals(nowSeconds + 20 + 600, grantOf(engine, mail)?.until)
	}

	// ---- who owns the uid ----

	@Test fun aUidThatChangedHandsBeforeTheWriteStoresNothing() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		installed = installed.map { if (it.uid == mail) it.copy(packageName = "com.other.app") else it }
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.IDLE)
		assertTrue(engine.writes().isEmpty())
		val entry = entries().single()
		assertFalse(entry.ok)
		assertEquals("com.example.mail", entry.target)
	}

	@Test fun theSamePackageNameSignedByAnotherKeyStoresNothing() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		signerOf = { "other-$it" }
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.IDLE)
		assertTrue(engine.writes().isEmpty())
		assertFalse(entries().single().ok)
	}

	@Test fun aUidThatIsGoneBeforeTheWriteStoresNothing() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		installed = installed.filter { it.uid != mail }
		c.choose(AskChoice.ALWAYS_DENY)
		c.await(Stage.IDLE)
		assertTrue(engine.writes().isEmpty())
	}

	@Test fun anUnchangedOwnerStillGetsItsRow() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.ALLOWED)
		assertEquals(1, engine.writes().size)
	}

	// ---- multiuser mode ----

	private val secondUserMail = 1010403
	private fun withSecondUser() {
		installed = installed + AppInfo("com.example.mail", "Mail", secondUserMail)
	}

	private fun multiuserEngine(mode: Int, grants: List<Grant> = emptyList()) =
		FakeEngine(grants = grants, settings = mapOf(SettingKey.MULTIUSER_MODE to mode))

	@Test fun ownerOnlyNeverAsksAboutAnotherUsersApp() {
		withSecondUser()
		val engine = multiuserEngine(0)
		val c = controller(engine)
		c.submit(secondUserMail)
		assertEquals(listOf<AskUiEvent>(AskUiEvent.Finish), c.nextEvents(1))
		assertEquals(Stage.IDLE, c.state.value.stage)
		assertTrue(engine.writes().isEmpty())
	}

	@Test fun ownerManagedKeepsOneDecisionPerAppIdWhoeverAsked() {
		withSecondUser()
		val engine = multiuserEngine(1)
		val c = controller(engine)
		c.submit(secondUserMail)
		c.await(Stage.ASKING, secondUserMail)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.ALLOWED)
		assertEquals(Policy.ALLOW, grantOf(engine, mail)?.policy)
		assertNull(grantOf(engine, secondUserMail))
	}

	@Test fun ownerManagedAdmissionUsesTheAppIdRow() {
		withSecondUser()
		val c = controller(multiuserEngine(1, listOf(Grant(mail, policy = Policy.DENY))))
		c.submit(secondUserMail)
		assertEquals(listOf<AskUiEvent>(AskUiEvent.Finish), c.nextEvents(1))
		assertEquals(Stage.IDLE, c.state.value.stage)
		val allowed = controller(multiuserEngine(1, listOf(Grant(mail, policy = Policy.ALLOW))))
		now = t0 + 100_000
		allowed.submit(secondUserMail)
		assertEquals(listOf<AskUiEvent>(AskUiEvent.Finish), allowed.nextEvents(1))
	}

	@Test fun userIndependentKeepsDecisionsPerFullUid() {
		withSecondUser()
		val engine = multiuserEngine(2, listOf(Grant(mail, policy = Policy.DENY)))
		val c = controller(engine)
		// The owner's deny does not cover the other user's copy.
		c.submit(secondUserMail)
		c.await(Stage.ASKING, secondUserMail)
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.ALLOWED)
		assertEquals(Policy.ALLOW, grantOf(engine, secondUserMail)?.policy)
		assertEquals(Policy.DENY, grantOf(engine, mail)?.policy)
	}

	@Test fun aModeThatChangesToOwnerOnlyWhileTheWindowIsUpStoresNothing() {
		withSecondUser()
		val engine = multiuserEngine(2)
		val c = controller(engine)
		c.submit(secondUserMail)
		c.await(Stage.ASKING, secondUserMail)
		runBlocking { engine.setSetting(SettingKey.MULTIUSER_MODE, 0) }
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.IDLE)
		assertTrue(engine.writes().isEmpty())
	}

	// ---- clocks ----

	@Test fun aWallClockJumpNeitherCutsNorStretchesTheCountdown() {
		markerSync()
		val c = controller(emptyEngine())
		c.submit(mail)
		c.await(Stage.ASKING)
		wallSkew = 3_600_000 // someone set the clock an hour ahead
		now = t0 + 10_000
		c.dispatch(AskEvent.Tick(mono()))
		assertEquals(Stage.ASKING, c.state.value.stage)
		assertEquals(20, c.state.value.secondsLeft)
		wallSkew = -3_600_000
		now = t0 + 30_000
		c.dispatch(AskEvent.Tick(mono()))
		c.await(Stage.IDLE)
		assertEquals(listOf("deny (timeout)"), entries().map { it.action })
	}

	@Test fun theSixtySecondRepeatRuleIgnoresTheWallClock() {
		markerSync()
		val c = controller(emptyEngine())
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.DENY)
		c.await(Stage.IDLE)
		c.nextEvents(1)
		wallSkew = 3_600_000
		now = t0 + 10_000
		c.submit(mail)
		assertEquals(listOf<AskUiEvent>(AskUiEvent.Finish), c.nextEvents(1))
		assertEquals(1, entries().size)
	}

	@Test fun storedExpiryAndAuditUseTheWallClock() {
		markerSync()
		val engine = emptyEngine()
		wallSkew = 7_000_000
		val c = controller(engine)
		c.submit(mail)
		c.await(Stage.ASKING)
		c.choose(AskChoice.ALLOW_10_MIN)
		c.await(Stage.ALLOWED)
		assertEquals(nowSeconds + 7_000 + 600, grantOf(engine, mail)?.until)
		assertEquals(t0 + 7_000_000, entries().single().timeMillis)
	}

	// ---- stale taps ----

	@Test fun aTapDrawnForTheFirstRequestCannotAnswerTheSecond() {
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(mail)
		c.submit(wallet)
		c.await(Stage.ASKING, mail)
		val firstToken = c.state.value.token
		c.choose(firstToken, AskChoice.DENY)
		c.await(Stage.ASKING, wallet)
		c.choose(firstToken, AskChoice.ALWAYS_ALLOW)
		assertEquals(Stage.ASKING, c.state.value.stage)
		assertEquals(wallet, c.state.value.uid)
		assertTrue(engine.writes().isEmpty())
	}

	private val shellPackage = AppInfo("com.android.shell", "Shell", 2000, isSystem = true, isCore = true)

	@Test fun theAdbShellAsksAndAllowWritesTheUid2000PolicyRow() {
		installed = FakeData.apps + shellPackage
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(2000, "sh -c su -c id")
		c.await(Stage.ASKING, 2000)
		assertEquals("ADB shell (USB computer)", c.identity(2000)?.label)
		assertEquals("sh -c su -c id", c.via(2000))
		c.choose(AskChoice.ALLOW_10_MIN)
		c.await(Stage.ALLOWED)

		assertEquals(Grant(2000, listOf("com.android.shell"), Policy.ALLOW, until = nowSeconds + 600), grantOf(engine, 2000))
		val entry = entries().single()
		assertEquals("allow 10 min", entry.action)
		assertEquals("ADB shell (USB computer)", entry.target)
		assertEquals("uid 2000; started by sh -c su -c id", entry.detail)
		assertEquals(listOf(RecordingNotifier.Shown(NoticeDelivery.STATUS_BAR, 2000, "Root allowed for ADB shell (USB computer) this time")), notifier.shown.toList())
	}

	@Test fun alwaysAllowForTheShellNeverExpiresAndItsRecheckDoesNotNeedTheListedPackage() {
		installed = FakeData.apps // the package list does not show com.android.shell at all
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(2000)
		c.await(Stage.ASKING, 2000)
		assertNull(c.via(2000))
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.ALLOWED)
		assertEquals(Grant(2000, listOf("com.android.shell"), Policy.ALLOW, until = 0), grantOf(engine, 2000))
		assertTrue(entries().single().ok)
	}

	@Test fun theShellSignerIsCheckedAgainBeforeTheRowIsWritten() {
		installed = FakeData.apps + shellPackage
		markerSync()
		val engine = emptyEngine()
		val c = controller(engine)
		c.submit(2000)
		c.await(Stage.ASKING, 2000)
		signerOf = { "other-$it" }
		c.choose(AskChoice.ALWAYS_ALLOW)
		c.await(Stage.IDLE)
		assertNull(grantOf(engine, 2000))
		assertFalse(entries().single().ok)
		assertTrue(entries().single().detail.contains("The app behind this request changed"))
	}

	@Test fun aPreviewBelongsToItsOwnRequestOnly() {
		installed = FakeData.apps + shellPackage
		markerSync()
		val c = controller(emptyEngine())
		c.submit(2000, "sh")
		c.await(Stage.ASKING, 2000)
		c.choose(AskChoice.DENY)
		c.await(Stage.IDLE)
		now = t0 + 61_000
		c.submit(2000)
		c.await(Stage.ASKING, 2000)
		assertNull(c.via(2000))
	}
}
