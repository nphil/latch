package net.nateshome.rootmanager.feature.modules

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.ui.components.Loadable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModulesViewModelTest {
	@get:Rule val tmp = TemporaryFolder()

	private lateinit var audit: AuditLog
	private val opened = ArrayList<String>()

	private fun vm(
		engine: FakeEngine = FakeEngine(),
		framework: FakeFramework? = FakeFramework(),
		fetcher: ZipFetcher? = null,
		callbacks: ModulesCallbacks = ModulesCallbacks(onOpenWebUi = { opened += "webui:$it" }, onOpenScope = { opened += "scope:$it" }),
	): ModulesViewModel {
		audit = AuditLog(tmp.newFile())
		return ModulesViewModel(
			engine, framework, audit, tmp.newFolder(), CoroutineScope(Dispatchers.Unconfined), callbacks,
			updates = flowOf(FakeData.moduleUpdates), fetcher = fetcher,
			io = Dispatchers.Unconfined, now = { 42L },
		)
	}

	private fun ModulesViewModel.ready(): ModulesState = (state.value as Loadable.Ready).value
	private fun ModulesViewModel.item(key: String) = ready().items.first { it.key == key }

	/** Audit writes finish on another thread; wait for [n] entries. */
	private fun awaitAudit(n: Int) = runBlocking {
		repeat(500) { if (audit.entries().size >= n) return@runBlocking; kotlinx.coroutines.delay(10) }
		assertEquals(n, audit.entries().size)
	}

	/** Writes finish on another thread (the audit log); wait for the state they lead to. */
	private fun await(what: String, cond: () -> Boolean) = runBlocking {
		repeat(500) { if (cond()) return@runBlocking; kotlinx.coroutines.delay(10) }
		throw AssertionError("Timed out waiting for $what")
	}

	private fun zip(name: String, body: String = "zip") = ZipSource(name) { f -> f.writeText(body); Outcome.unit }

	private fun gated(gate: CompletableDeferred<Outcome<List<net.nateshome.rootmanager.core.engine.Module>>>, saved: ModulesSnapshot?, clock: Long = 30 * 60_000L, kept: MutableList<ModulesSnapshot> = ArrayList()): ModulesViewModel {
		audit = AuditLog(tmp.newFile())
		val engine = object : net.nateshome.rootmanager.core.engine.RootEngine by FakeEngine() {
			override suspend fun modules() = gate.await()
		}
		return ModulesViewModel(
			engine, null, audit, tmp.newFolder(), CoroutineScope(Dispatchers.Unconfined),
			io = Dispatchers.Unconfined, now = { clock }, initial = saved, onSnapshot = { kept += it },
		)
	}

	@Test fun opensOnTheSavedListAndRefreshesInPlace() {
		val gate = CompletableDeferred<Outcome<List<net.nateshome.rootmanager.core.engine.Module>>>()
		val kept = ArrayList<ModulesSnapshot>()
		val vm = gated(gate, ModulesSnapshot(FakeData.modules.take(2), emptyList(), emptyMap(), at = 0L), kept = kept)
		// The engine has not answered: the saved list is already there, and it is not marked old.
		assertEquals(2, vm.ready().items.size)
		assertNull((vm.state.value as Loadable.Ready).staleAge)
		gate.complete(Outcome.ok(FakeData.modules))
		assertEquals(FakeData.modules.size, vm.ready().items.size)
		assertEquals(FakeData.modules.size, kept.single().rootModules.size)
	}

	@Test fun aFailedRefreshKeepsTheSavedListMarkedOld() {
		val gate = CompletableDeferred<Outcome<List<net.nateshome.rootmanager.core.engine.Module>>>()
		val vm = gated(gate, ModulesSnapshot(FakeData.modules.take(2), emptyList(), emptyMap(), at = 0L))
		gate.complete(Outcome.err(OpError.CommandFailed(1, "locked")))
		assertEquals(2, vm.ready().items.size)
		assertEquals("30 min ago", (vm.state.value as Loadable.Ready).staleAge)
	}

	@Test fun noSavedListAndAFailedReadIsAnError() {
		val gate = CompletableDeferred<Outcome<List<net.nateshome.rootmanager.core.engine.Module>>>()
		val vm = gated(gate, null)
		assertTrue(vm.state.value is Loadable.Loading)
		gate.complete(Outcome.err(OpError.CommandFailed(1, "locked")))
		assertTrue(vm.state.value is Loadable.Error)
	}

	@Test fun listsRootAndXposedModulesTogetherAndFilters() {
		val vm = vm()
		assertEquals(13, vm.ready().items.size)
		vm.setFilter(ModuleFilter.ROOT); assertEquals(5, vm.ready().visible.size)
		vm.setFilter(ModuleFilter.XPOSED); assertEquals(8, vm.ready().visible.size)
		vm.setFilter(ModuleFilter.UPDATES); assertEquals(listOf("root:stevenblock"), vm.ready().visible.map { it.key })
		vm.setFilter(ModuleFilter.DISABLED)
		assertEquals(setOf("root:qs_icon_fix", "xposed:com.example.app1", "xposed:com.example.app7"), vm.ready().visible.map { it.key }.toSet())
	}

	@Test fun withoutFrameworkOnlyRootModulesShow() {
		val vm = vm(framework = null)
		assertEquals(5, vm.ready().items.size)
		assertFalse(vm.ready().hasFramework)
	}

	@Test fun rootToggleWritesEngineAuditsAndMarksRebootPending() {
		val engine = FakeEngine()
		val vm = vm(engine)
		assertFalse(vm.ready().rebootPending)
		vm.setEnabled(vm.item("root:encore"), false)
		await("disabled") { !vm.item("root:encore").enabled }
		assertTrue("moduleEnabled:encore=false" in engine.operations)
		assertFalse(vm.item("root:encore").enabled)
		assertTrue(vm.ready().rebootPending)
		val e = runBlocking { audit.entries() }.single()
		assertEquals("modules", e.source); assertEquals("disable", e.action); assertEquals("encore", e.target); assertTrue(e.ok)
	}

	@Test fun xposedToggleUsesFrameworkAndNeedsNoReboot() {
		val framework = FakeFramework()
		val vm = vm(framework = framework)
		vm.setEnabled(vm.item("xposed:com.example.app1"), true)
		await("enabled") { vm.item("xposed:com.example.app1").enabled }
		assertTrue("modules:enable:com.example.app1" in framework.operations)
		assertTrue(vm.item("xposed:com.example.app1").enabled)
		assertFalse(vm.ready().rebootPending)
	}

	@Test fun removeThenRestore() {
		val vm = vm()
		vm.setRemoved(vm.item("root:encore"), true)
		await("removed") { vm.item("root:encore").pendingRemove }
		assertTrue(vm.ready().rebootPending)
		vm.setRemoved(vm.item("root:encore"), false)
		await("restored") { !vm.item("root:encore").pendingRemove }
		awaitAudit(2)
		assertEquals(listOf("remove", "restore"), runBlocking { audit.entries() }.map { it.action })
	}

	@Test fun xposedModuleCannotBeRemoved() {
		val engine = FakeEngine()
		val vm = vm(engine)
		vm.setRemoved(vm.item("xposed:com.example.app2"), true)
		assertTrue(engine.operations.none { it.startsWith("moduleRemoved") })
	}

	@Test fun failedWriteShowsMessageOnce() {
		val vm = vm(framework = FakeFramework(capabilities = emptySet()))
		vm.setEnabled(ModuleItem("xposed:nope", "nope", ModuleKind.XPOSED, "nope"), true)
		await("message") { vm.ready().message != null }
		assertNotNull(vm.ready().message)
		vm.dismissMessage()
		assertNull(vm.ready().message)
	}

	@Test fun installQueueRunsZipsInOrderCleansUpAndAudits() {
		val engine = FakeEngine()
		val vm = vm(engine)
		vm.enqueueInstall(listOf(zip("a.zip"), zip("b.zip")))
		awaitAudit(2)
		await("idle") { !vm.console.value.running && vm.ready().rebootPending }
		val c = vm.console.value
		assertEquals(listOf("a.zip", "b.zip"), c.jobs.map { it.title })
		assertTrue(c.jobs.all { it.phase == JobPhase.Done })
		assertTrue(c.open && !c.running)
		assertEquals(2, engine.operations.count { it.startsWith("installModule:") })
		assertTrue(c.jobs[0].lines.isNotEmpty())
		assertTrue(vm.ready().rebootPending)
		val staged = File(tmpCache(vm), "modules")
		assertTrue(staged.listFiles().orEmpty().isEmpty())
		assertEquals(listOf("install", "install"), runBlocking { audit.entries() }.map { it.action })
	}

	private fun tmpCache(vm: ModulesViewModel): File = tmp.root.listFiles()!!.filter { it.isDirectory }.first { File(it, "modules").exists() }

	@Test fun failedCopyFailsThatJobOnlyAndQueueContinues() {
		val vm = vm()
		vm.enqueueInstall(listOf(
			ZipSource("bad.zip") { Outcome.err(OpError.Failed("Could not read the file")) },
			zip("ok.zip"),
		))
		awaitAudit(2)
		val jobs = vm.console.value.jobs
		assertTrue(jobs[0].phase is JobPhase.Failed)
		assertEquals("Could not read the file", jobs[0].lines.single().text)
		assertEquals(JobPhase.Done, jobs[1].phase)
	}

	@Test fun installIsIgnoredWithoutTheCapability() {
		val vm = vm(FakeEngine(capabilities = Capability.entries.toSet() - Capability.MODULE_INSTALL))
		vm.enqueueInstall(listOf(zip("a.zip")))
		assertTrue(vm.console.value.jobs.isEmpty())
		assertFalse(vm.ready().canInstall)
	}

	@Test fun actionStreamsIntoConsoleAndNeedsNoReboot() {
		val vm = vm()
		vm.runAction(vm.item("root:encore"))
		awaitAudit(1)
		val job = vm.console.value.jobs.single()
		assertEquals(JobKind.ACTION, job.kind)
		assertEquals(JobPhase.Done, job.phase)
		assertEquals("- Action: Encore Tweaks", job.lines.first().text)
		assertFalse(vm.ready().rebootPending)
	}

	@Test fun moduleWithoutActionDoesNotRun() {
		val vm = vm()
		vm.runAction(vm.item("root:qs_icon_fix"))
		assertTrue(vm.console.value.jobs.isEmpty())
	}

	@Test fun updateDownloadsThenInstalls() {
		val urls = ArrayList<String>()
		val engine = FakeEngine()
		val vm = vm(engine, fetcher = ZipFetcher { id, u, dest -> urls += "$id ${u.url}"; dest.writeText("z"); Outcome.unit })
		assertTrue(vm.ready().canUpdate)
		vm.update(vm.item("root:stevenblock"))
		awaitAudit(1)
		assertEquals(listOf("stevenblock https://example.org/stevenblock-v2.1.zip"), urls)
		assertEquals(JobPhase.Done, vm.console.value.jobs.single().phase)
		assertEquals(1, engine.operations.count { it.startsWith("installModule:") })
	}

	@Test fun updateNeedsAFetcher() {
		val vm = vm()
		assertFalse(vm.ready().canUpdate)
		vm.update(vm.item("root:stevenblock"))
		assertTrue(vm.console.value.jobs.isEmpty())
	}

	@Test fun anUpdateQueuedOrRunningIsNeverQueuedAgain() = runBlocking {
		val started = ArrayList<String>()
		val gate = CompletableDeferred<Unit>()
		var copies = 0
		val vm = vm(callbacks = ModulesCallbacks(onInstallStarted = { started += it }))
		val source = { ZipSource("Nano", moduleId = "nano-ndk") { f -> copies++; gate.await(); f.writeText("z"); Outcome.unit } }
		vm.enqueueInstall(listOf(source()))
		// The user taps again, or "Update all" arrives while it is still going: nothing new is queued.
		vm.enqueueInstall(listOf(source()))
		assertEquals(1, vm.console.value.jobs.size)
		gate.complete(Unit)
		awaitAudit(1)
		assertEquals(1, copies)
		assertEquals(listOf("nano-ndk"), started)
	}

	@Test fun everyUpdateInstallReportsBackSoTheUpdateListsCanRefresh() {
		val finished = ArrayList<Triple<String, Boolean, String?>>()
		val vm = vm(callbacks = ModulesCallbacks(onInstallFinished = { id, ok, why -> finished += Triple(id, ok, why) }))
		vm.enqueueInstall(listOf(
			ZipSource("Bad", moduleId = "bad") { Outcome.err(OpError.Failed("Not enough space")) },
			ZipSource("Good", moduleId = "good") { f -> f.writeText("z"); Outcome.unit },
			zip("Manual.zip"),
		))
		awaitAudit(3)
		// The manual zip has no module id and reports nothing; the others say how they ended.
		assertEquals(listOf(Triple("bad", false, "Not enough space"), Triple("good", true, null)), finished)
	}

	@Test fun tryAgainRerunsOnlyTheFailedInstallsFromTheirSourceAndTheSummaryIsOneLine() {
		val finished = ArrayList<Pair<String, Boolean>>()
		var attempts = 0
		var goodCopies = 0
		val vm = vm(callbacks = ModulesCallbacks(onInstallFinished = { id, ok, _ -> finished += id to ok }))
		vm.enqueueInstall(listOf(
			ZipSource("Flaky", moduleId = "flaky") { f -> if (attempts++ == 0) Outcome.err(OpError.Failed("Disk is full")) else { f.writeText("z"); Outcome.unit } },
			ZipSource("Good", moduleId = "good") { f -> goodCopies++; f.writeText("z"); Outcome.unit },
		))
		await("both ended") { vm.console.value.summary(false) != null && vm.ready().rebootPending }
		assertEquals("1 updated, 1 failed, reboot to apply", vm.console.value.summary(vm.ready().rebootPending)?.text)
		assertEquals("Disk is full", vm.console.value.failedInstalls.single().failure)
		vm.retryFailed()
		await("retry ended") { vm.console.value.summary(false)?.text == "2 updated" && vm.ready().rebootPending }
		assertEquals(2, attempts)
		assertEquals(1, goodCopies)
		assertEquals("2 updated, reboot to apply", vm.console.value.summary(vm.ready().rebootPending)?.text)
		assertEquals(listOf("flaky" to false, "good" to true, "flaky" to true), finished)
		assertTrue(vm.console.value.failedInstalls.isEmpty())
	}

	@Test fun anUpdateTheRootToolCannotInstallIsReportedNotLeftHanging() {
		val finished = ArrayList<Triple<String, Boolean, String?>>()
		val vm = vm(
			FakeEngine(capabilities = Capability.entries.toSet() - Capability.MODULE_INSTALL),
			callbacks = ModulesCallbacks(onInstallFinished = { id, ok, why -> finished += Triple(id, ok, why) }),
		)
		vm.enqueueInstall(listOf(ZipSource("A", moduleId = "a") { Outcome.unit }))
		assertEquals(1, finished.size)
		assertFalse(finished.single().second)
	}

	@Test fun aModuleWaitingForRebootShowsNoUpdateButton() {
		val m = net.nateshome.rootmanager.core.engine.Module("a", "A", "2", 2, "x", pendingUpdate = true)
		val update = net.nateshome.rootmanager.core.engine.Update("1", "3", "https://x/a.zip")
		assertNull(moduleItems(listOf(m), emptyList(), mapOf("a" to update)).single().update)
		assertNotNull(moduleItems(listOf(m.copy(pendingUpdate = false)), emptyList(), mapOf("a" to update)).single().update)
	}

	@Test fun closingFinishedConsoleClearsIt() {
		val vm = vm()
		vm.enqueueInstall(listOf(zip("a.zip")))
		awaitAudit(1)
		vm.closeConsole()
		assertEquals(ConsoleState(), vm.console.value)
	}

	@Test fun logTextIsPlainAndNamedAfterTheJob() {
		val vm = vm()
		vm.enqueueInstall(listOf(zip("My Mod 1.zip")))
		awaitAudit(1)
		assertEquals("- Installing module\n- Checking environment\n- Working\n- Done", vm.logText())
		assertEquals("My_Mod_1.zip.log", vm.logFileName())
	}

	@Test fun rebootGoesThroughTheEngineUnlessCallbackGiven() {
		val engine = FakeEngine()
		vm(engine).reboot()
		awaitAudit(1)
		assertTrue("reboot:SYSTEM" in engine.operations)
		var called = false
		vm(engine, callbacks = ModulesCallbacks(onReboot = { called = true })).reboot()
		assertTrue(called)
	}

	@Test fun settingsAndScopeOpenOnlyWhereTheyApply() {
		val vm = vm()
		vm.openWebUi(vm.item("root:encore"))
		vm.openWebUi(vm.item("root:qs_icon_fix"))
		vm.openScope(vm.item("xposed:com.example.app2"))
		vm.openScope(vm.item("root:encore"))
		assertEquals(listOf("webui:encore", "scope:com.example.app2"), opened)
	}

	@Test fun sortReversePinOrderTheList() {
		val vm = vm()
		vm.setSort(ModuleSort.NAME)
		val names = vm.ready().visible.map { it.name.lowercase() }
		assertEquals(names.sorted(), names)
		vm.toggleReverse()
		assertEquals(names.sorted().reversed(), vm.ready().visible.map { it.name.lowercase() })
		vm.setPinUpdates(true)
		assertEquals("root:stevenblock", vm.ready().visible.first().key)
		vm.setPinUpdates(false); vm.setSort(ModuleSort.GROUPED); vm.toggleReverse(); vm.setPinEnabled(true)
		assertTrue(vm.ready().visible.takeWhile { it.enabled }.size == vm.ready().visible.count { it.enabled })
	}

	@Test fun bulkEnableAndDisableAcrossRootAndXposed() {
		val engine = FakeEngine(); val framework = FakeFramework()
		val vm = vm(engine, framework)
		vm.toggleSelect("root:encore"); vm.toggleSelect("xposed:com.example.app2"); vm.toggleSelect("xposed:com.example.app3")
		assertTrue(vm.ready().selecting)
		vm.setSelectedEnabled(false)
		await("disabled") { !vm.item("root:encore").enabled && !vm.item("xposed:com.example.app3").enabled }
		assertFalse(vm.item("xposed:com.example.app2").enabled)
		assertTrue("modules:disable:com.example.app2,com.example.app3" in framework.operations)
		assertFalse(vm.ready().selecting)
		awaitAudit(1)
		assertEquals("bulk disable", runBlocking { audit.entries() }.single().action)
	}

	@Test fun togglingLastSelectedEndsSelecting() {
		val vm = vm()
		vm.toggleSelect("root:encore"); vm.toggleSelect("root:encore")
		assertFalse(vm.ready().selecting)
	}

	@Test fun tapWithoutSelectionNeverSelects() {
		val vm = vm()
		assertFalse(vm.tapRow("root:encore"))
		assertFalse(vm.tapRow("root:stevenblock"))
		assertTrue(vm.ready().selection.isEmpty())
	}

	@Test fun longPressStartsSelectingAndTapsThenFlipOneRowEach() {
		val vm = vm()
		vm.toggleSelect("root:encore")
		assertEquals(setOf("root:encore"), vm.ready().selection)
		assertTrue(vm.tapRow("xposed:com.example.app2"))
		assertEquals(setOf("root:encore", "xposed:com.example.app2"), vm.ready().selection)
		assertTrue(vm.tapRow("root:encore"))
		assertEquals(setOf("xposed:com.example.app2"), vm.ready().selection)
		assertTrue(vm.tapRow("xposed:com.example.app2"))
		assertFalse(vm.ready().selecting)
		assertFalse(vm.tapRow("root:encore"))
	}

	@Test fun selectAllTakesOnlyWhatTheFilterShowsAndClearEnds() {
		val vm = vm()
		vm.setFilter(ModuleFilter.XPOSED)
		vm.selectAll()
		val shown = vm.ready().visible.map { it.key }.toSet()
		assertTrue(shown.isNotEmpty() && shown.all { it.startsWith("xposed:") })
		assertEquals(shown, vm.ready().selection)
		vm.clearSelection()
		assertFalse(vm.ready().selecting)
	}
}
