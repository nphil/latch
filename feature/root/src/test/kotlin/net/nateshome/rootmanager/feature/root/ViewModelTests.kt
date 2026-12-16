package net.nateshome.rootmanager.feature.root

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.apps.AppSigners
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.MountNamespace
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.ui.components.Loadable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private fun OpViewModel.sync() = runBlocking { settle() }

class ViewModelTests {
	@get:Rule val tmp = TemporaryFolder()
	private val audit by lazy { newAudit(tmp.root) }
	private fun entries() = runBlocking { audit.entries() }

	/** Installed apps and signers a test can change between "shown" and "written". */
	private var installed = FakeApps.all
	private var signedBy = "key1"
	private val apps = InstalledApps { installed }
	private val signers = AppSigners { pkgs -> pkgs.map { "$it:$signedBy" } }

	private fun root(engine: FakeEngine, auth: suspend () -> Boolean = { true }) =
		RootViewModel(engine, audit, apps, signers, { NOW_MILLIS }, auth, Inline)

	private fun RootViewModel.data(): RootData = (state.value as Loadable.Ready).value
	private fun RootViewModel.grant(uid: Int) = data().rows.first { it.uid == uid }.grant

	private fun gatedEngine(gate: kotlinx.coroutines.CompletableDeferred<net.nateshome.rootmanager.core.Outcome<List<Grant>>>) =
		object : net.nateshome.rootmanager.core.engine.RootEngine by FakeEngine() {
			override suspend fun grants() = gate.await()
		}

	@Test fun opensOnTheSavedListWithoutALoadingScreenAndRefreshesInPlace() {
		val saved = root(FakeEngine()).data().rows
		val gate = kotlinx.coroutines.CompletableDeferred<net.nateshome.rootmanager.core.Outcome<List<Grant>>>()
		val kept = ArrayList<RootSnapshot>()
		val vm = RootViewModel(
			gatedEngine(gate), audit, apps, signers, { NOW_MILLIS }, { true }, Inline,
			initial = RootSnapshot(saved.take(2), at = NOW_MILLIS), onSnapshot = { kept += it }
		)
		// The engine has not answered: the saved rows are already there.
		assertEquals(saved.take(2).map { it.uid }, vm.data().rows.map { it.uid })
		assertNull((vm.state.value as Loadable.Ready).staleAge)
		gate.complete(net.nateshome.rootmanager.core.Outcome.ok(FakeData.grants))
		assertEquals(saved.size, vm.data().rows.size)
		assertEquals(saved.size, kept.single().rows.size)
	}

	@Test fun aFailedRefreshKeepsTheSavedListMarkedOld() {
		val saved = root(FakeEngine()).data().rows
		val gate = kotlinx.coroutines.CompletableDeferred<net.nateshome.rootmanager.core.Outcome<List<Grant>>>()
		var clock = NOW_MILLIS
		val vm = RootViewModel(
			gatedEngine(gate), audit, apps, signers, { clock }, { true }, Inline,
			initial = RootSnapshot(saved, at = NOW_MILLIS - 5 * 60_000)
		)
		gate.complete(net.nateshome.rootmanager.core.Outcome.err(net.nateshome.rootmanager.core.OpError.CommandFailed(1, "locked")))
		val ready = vm.state.value as Loadable.Ready
		assertEquals(saved.size, ready.value.rows.size)
		assertEquals("5 min ago", ready.staleAge)
	}

	@Test fun noSavedListAndAFailedReadIsAnError() {
		val gate = kotlinx.coroutines.CompletableDeferred<net.nateshome.rootmanager.core.Outcome<List<Grant>>>()
		val vm = RootViewModel(gatedEngine(gate), audit, apps, signers, { NOW_MILLIS }, { true }, Inline)
		assertTrue(vm.state.value is Loadable.Loading)
		gate.complete(net.nateshome.rootmanager.core.Outcome.err(net.nateshome.rootmanager.core.OpError.CommandFailed(1, "locked")))
		assertTrue(vm.state.value is Loadable.Error)
	}

	@Test fun listShowsLabelsAndAllowedFirst() {
		val rows = root(FakeEngine()).data().rows
		assertEquals("Terminal", rows.first { it.uid == 10350 }.label)
		assertTrue(rows.takeWhile { it.grant.isAllowed }.size == rows.count { it.grant.isAllowed })
	}

	@Test fun revokeDeletesRowAndAudits() {
		val engine = FakeEngine()
		val vm = root(engine)
		vm.revoke(10323); vm.sync()
		assertTrue(vm.data().rows.none { it.uid == 10323 })
		assertTrue("revokeGrant:10323" in engine.operations)
		assertEquals(listOf("revoke"), entries().map { it.action })
		assertEquals("10323", entries().single().target)
	}

	@Test fun deniedAuthenticationChangesNothing() {
		val engine = FakeEngine()
		val vm = root(engine) { false }
		vm.revoke(10323); vm.sync()
		vm.setAllowed(10291, true); vm.sync()
		assertTrue(engine.operations.isEmpty())
		assertTrue(entries().isEmpty())
	}

	@Test fun allowAndDenyKeepOnlyWhatMakesSense() {
		val vm = root(FakeEngine())
		vm.setAllowed(10291, true); vm.sync()
		assertEquals(Policy.ALLOW, vm.grant(10291).policy)
		vm.setExpiry(10291, Expiry.TEN_MINUTES); vm.sync()
		assertEquals(NOW_MILLIS / 1000 + 600, vm.grant(10291).until)
		vm.setAllowed(10291, false); vm.sync()
		assertEquals(Policy.DENY, vm.grant(10291).policy)
		assertEquals(0L, vm.grant(10291).until)
	}

	@Test fun tenMinuteGrantShowsRemainingAndForeverClears() {
		val vm = root(FakeEngine())
		val g = vm.grant(10324)
		assertEquals("10 min", formatRemaining(g.until - vm.data().nowSeconds))
		vm.setExpiry(10324, Expiry.FOREVER); vm.sync()
		assertEquals(0L, vm.grant(10324).until)
	}

	@Test fun restrictToggleAndSwitches() {
		val vm = root(FakeEngine())
		vm.setRestricted(10350, true); vm.sync()
		assertEquals(Policy.RESTRICT, vm.grant(10350).policy)
		vm.setRestricted(10350, false); vm.sync()
		assertEquals(Policy.ALLOW, vm.grant(10350).policy)
		vm.setLogging(10350, false); vm.sync()
		assertFalse(vm.grant(10350).logging)
		assertEquals(listOf("restrict", "unrestrict", "logging off"), entries().map { it.action })
	}

	@Test fun missingCapabilitiesBlockTheCallAndExplain() {
		val engine = FakeEngine(capabilities = Capability.entries.toSet() - Capability.GRANT_EXPIRY - Capability.GRANT_RESTRICT)
		val vm = root(engine)
		vm.setExpiry(10350, Expiry.ONE_HOUR); vm.sync()
		vm.setRestricted(10350, true); vm.sync()
		assertTrue(engine.operations.isEmpty())
		assertTrue(entries().isEmpty())
		assertNotNull(vm.message.value)
		assertFalse(Capability.GRANT_EXPIRY in vm.data().capabilities)
		vm.consumeMessage()
		assertNull(vm.message.value)
	}

	@Test fun refusedAttemptShowsThenAllowCreatesGrant() {
		val engine = FakeEngine()
		val vm = root(engine)
		engine.emitRefused(10400)
		assertEquals(listOf(10400), vm.data().refused.map { it.uid })
		assertEquals("Bank", vm.data().refused.single().label)
		vm.requestAllowRefused(10400); vm.sync()
		assertTrue("nothing is written before the owner confirms", engine.operations.isEmpty())
		vm.confirmAllow(); vm.sync()
		assertEquals(Policy.ALLOW, vm.grant(10400).policy)
		assertEquals(listOf("com.example.bank"), vm.grant(10400).packages)
		assertTrue(vm.data().refused.isEmpty())
	}

	@Test fun pickerSearchSystemFilterAndGrant() {
		val vm = picker(FakeEngine())
		fun apps() = ((vm.state.value as Loadable.Ready).value).apps.map { it.packageName }
		assertFalse("com.example.shell" in apps())
		assertFalse("com.android.settings" in apps())
		vm.setShowSystem(true); vm.sync()
		assertTrue("com.android.settings" in apps())
		vm.setQuery("MAP"); vm.sync()
		assertEquals(listOf("com.example.maps", "com.example.maps"), apps())
		var done = false
		vm.pick(FakeApps.all.first { it.uid == 10402 }); vm.sync()
		assertEquals(listOf("com.example.maps"), vm.confirm.value!!.owner.packages)
		vm.confirmGrant { done = true }; vm.sync()
		assertTrue(done)
		assertEquals(1, apps().size)
		assertEquals(listOf("grant"), entries().map { it.action })
	}

	private fun picker(engine: FakeEngine, auth: suspend () -> Boolean = { true }) =
		GrantPickerViewModel(engine, audit, apps, signers, { NOW_MILLIS }, auth, Inline)

	private fun FakeEngine.row(uid: Int): Grant? = runBlocking { grants() }.getOrNull()!!.firstOrNull { it.uid == uid }

	@Test fun liftingARestrictionOrLengtheningAGrantNeedsTheLock() {
		val engine = FakeEngine()
		val vm = root(engine) { false }
		vm.setRestricted(10323, false); vm.sync()
		assertEquals(Policy.RESTRICT, engine.row(10323)!!.policy)
		val ten = engine.row(10324)!!.until
		vm.setExpiry(10324, Expiry.FOREVER); vm.sync()
		vm.setExpiry(10324, Expiry.ONE_DAY); vm.sync()
		assertEquals(ten, engine.row(10324)!!.until)
		vm.setRestricted(10291, true); vm.sync()
		assertEquals(Policy.DENY, engine.row(10291)!!.policy)
		assertTrue(engine.operations.isEmpty())
	}

	@Test fun takingAccessAwayNeedsNoLock() {
		val engine = FakeEngine()
		val vm = root(engine) { false }
		vm.setRestricted(10350, true); vm.sync()
		assertEquals(Policy.RESTRICT, engine.row(10350)!!.policy)
		vm.setExpiry(10328, Expiry.TEN_MINUTES); vm.sync()
		assertEquals(NOW_MILLIS / 1000 + 600, engine.row(10328)!!.until)
		vm.setLogging(10328, false); vm.setAllowed(10322, false); vm.sync()
		assertEquals(Policy.DENY, engine.row(10322)!!.policy)
		assertFalse(engine.row(10328)!!.logging)
	}

	@Test fun privilegeIncreaseIsPolicyOrLongerExpiryOnly() {
		val allow = Grant(1, policy = Policy.ALLOW)
		val restricted = allow.copy(policy = Policy.RESTRICT)
		val deny = allow.copy(policy = Policy.DENY)
		assertTrue(isPrivilegeIncrease(restricted, allow))
		assertTrue(isPrivilegeIncrease(deny, restricted))
		assertTrue(isPrivilegeIncrease(allow.copy(until = 100), allow))
		assertTrue(isPrivilegeIncrease(allow.copy(until = 100), allow.copy(until = 200)))
		assertFalse(isPrivilegeIncrease(allow, restricted))
		assertFalse(isPrivilegeIncrease(allow, allow.copy(until = 100)))
		assertFalse(isPrivilegeIncrease(allow, deny))
		assertFalse(isPrivilegeIncrease(allow, allow.copy(logging = false)))
	}

	@Test fun anEditFromAStaleScreenCannotBringBackARevokedGrant() {
		val engine = FakeEngine()
		val vm = root(engine)
		runBlocking { engine.revokeGrant(10350) }
		vm.setLogging(10350, false); vm.sync()
		assertNull(engine.row(10350))
		assertNotNull(vm.message.value)
		assertTrue(vm.data().rows.none { it.uid == 10350 })
	}

	@Test fun anEditFromAStaleScreenCannotOverwriteAChangedRow() {
		val engine = FakeEngine()
		val vm = root(engine)
		runBlocking { engine.setGrant(Grant(10350, listOf("com.termux"), Policy.RESTRICT)) }
		vm.setLogging(10350, false); vm.sync()
		assertEquals(Policy.RESTRICT, engine.row(10350)!!.policy)
		assertTrue(engine.row(10350)!!.logging)
		assertNotNull(vm.message.value)
		assertEquals(Policy.RESTRICT, vm.grant(10350).policy)
	}

	@Test fun refusedAllowShowsEveryPackageOnTheUidAndTheUser() {
		val vm = root(FakeEngine())
		vm.requestAllowRefused(10322); vm.sync()
		val owner = vm.confirm.value!!.owner
		assertEquals(listOf("com.example.files", "com.example.files.pro"), owner.packages)
		assertEquals(0, owner.userId)
		assertEquals("Until you revoke it", vm.confirm.value!!.durationText)
		vm.cancelConfirm()
		vm.requestAllowRefused(1010402); vm.sync()
		assertEquals(10, vm.confirm.value!!.owner.userId)
	}

	@Test fun refusedAllowRefusesWhenTheUidChangedHands() {
		val engine = FakeEngine()
		val vm = root(engine)
		vm.requestAllowRefused(10400); vm.sync()
		// A different package takes over the uid before the owner confirms.
		installed = installed.map { if (it.uid == 10400) it.copy(packageName = "com.evil.copy") else it }
		vm.confirmAllow(); vm.sync()
		assertNull(engine.row(10400))
		assertNotNull(vm.message.value)
		assertTrue(engine.operations.isEmpty())
		assertNull(vm.confirm.value)
	}

	@Test fun refusedAllowRefusesWhenTheSignerChangedOrTheAppIsGone() {
		val engine = FakeEngine()
		val vm = root(engine)
		vm.requestAllowRefused(10400); vm.sync()
		signedBy = "key2"
		vm.confirmAllow(); vm.sync()
		assertNull(engine.row(10400))
		assertNotNull(vm.message.value)
		vm.consumeMessage()
		signedBy = "key1"
		installed = installed.filter { it.uid != 10401 }
		vm.requestAllowRefused(10401); vm.sync()
		assertNull(vm.confirm.value)
		assertNotNull(vm.message.value)
	}

	@Test fun refusedAllowNeedsTheLockAfterConfirming() {
		val engine = FakeEngine()
		val vm = root(engine) { false }
		vm.requestAllowRefused(10400); vm.sync()
		vm.confirmAllow(); vm.sync()
		assertNull(engine.row(10400))
		assertTrue(engine.operations.isEmpty())
	}

	@Test fun pickerRefusesWhenTheUidChangedHandsOrIsGone() {
		val engine = FakeEngine()
		val vm = picker(engine)
		val maps = FakeApps.all.first { it.uid == 10402 }
		vm.pick(maps); vm.sync()
		installed = installed.map { if (it.uid == 10402) it.copy(packageName = "com.evil.maps") else it }
		vm.confirmGrant(); vm.sync()
		assertNull(engine.row(10402))
		assertNotNull(vm.message.value)
		vm.consumeMessage()
		installed = installed.filter { it.uid != 10402 }
		vm.pick(maps); vm.sync()
		assertNull(vm.confirm.value)
		assertNotNull(vm.message.value)
		assertTrue(engine.operations.isEmpty())
	}

	@Test fun pickerGrantCoversTheWholeSharedUid() {
		val engine = FakeEngine(grants = emptyList())
		val vm = picker(engine)
		vm.pick(FakeApps.all.first { it.packageName == "com.example.files" }); vm.sync()
		assertEquals(listOf("com.example.files", "com.example.files.pro"), vm.confirm.value!!.owner.packages)
		vm.confirmGrant(); vm.sync()
		assertEquals(listOf("com.example.files", "com.example.files.pro"), engine.row(10322)!!.packages)
	}

	private fun deny(engine: FakeEngine = FakeEngine()) = DenyListViewModel(engine, audit, FakeApps, { NOW_MILLIS }, Inline)
	private fun DenyListViewModel.s() = (state.value as Loadable.Ready).value

	@Test fun denyListFiltersSortsAndKeepsHiddenOnTop() {
		val vm = deny()
		assertEquals(listOf("com.example.bank", "com.example.wallet"), vm.s().rows.take(2).map { it.app.packageName })
		assertTrue(vm.s().rows.none { it.app.isSystem })
		vm.setShowSystem(true); vm.sync()
		assertTrue(vm.s().rows.any { it.app.packageName == "com.android.settings" })
		assertTrue(vm.s().rows.none { it.app.isCore })
		vm.setShowCore(true); vm.sync()
		assertTrue(vm.s().rows.any { it.app.isCore })
		vm.setSort(DenySort.INSTALLED); vm.sync()
		val plain = vm.s().rows.drop(2).filter { it.app.installTime > 0 }.map { it.app.installTime }
		assertEquals(plain.sorted(), plain)
		vm.setReverse(true); vm.sync()
		val rev = vm.s().rows.drop(2).filter { it.app.installTime > 0 }.map { it.app.installTime }
		assertEquals(rev.sortedDescending(), rev)
		vm.setQuery("push"); vm.sync()
		assertEquals(listOf("com.example.bank"), vm.s().rows.map { it.app.packageName })
	}

	@Test fun denyListTogglesAppAndSingleProcess() {
		val engine = FakeEngine()
		val vm = deny(engine)
		val bank = FakeApps.all.first { it.packageName == "com.example.bank" }
		assertEquals(2, vm.s().rows.first { it.app == bank }.checkedCount)
		vm.setApp(bank, true); vm.sync()
		assertTrue(vm.s().rows.first { it.app == bank }.allChecked)
		vm.setProcess(bank, "com.example.bank:push", false); vm.sync()
		assertEquals(2, vm.s().rows.first { it.app == bank }.checkedCount)
		vm.setApp(bank, false); vm.sync()
		assertEquals(0, vm.s().rows.first { it.app == bank }.checkedCount)
		assertTrue(runBlocking { engine.denyList() }.getOrNull()!!.none { it.packageName == "com.example.bank" })
		assertEquals(listOf("hide", "unhide", "unhide", "unhide"), entries().map { it.action })
		assertEquals(DenyEntry("com.example.wallet", "com.example.wallet") in runBlocking { engine.denyList() }.getOrNull()!!, true)
	}

	@Test fun denyListIsAnErrorWithoutTheCapability() {
		val vm = deny(FakeEngine(capabilities = Capability.entries.toSet() - Capability.DENYLIST))
		assertTrue(vm.state.value is Loadable.Error)
	}

	private fun settings(engine: FakeEngine) = SettingsViewModel(engine, audit, { NOW_MILLIS }, Inline)
	private fun SettingsViewModel.d() = (state.value as Loadable.Ready).value

	@Test fun zygiskChangeNeedsRebootNotice() {
		val engine = FakeEngine(status = FakeData.magiskStatus.copy(zygisk = false), settings = FakeData.magiskSettings + (SettingKey.ZYGISK to 0))
		val vm = settings(engine)
		assertFalse(vm.d().zygiskNeedsReboot)
		vm.setZygisk(true); vm.sync()
		assertTrue(vm.d().zygisk)
		assertTrue(vm.d().zygiskNeedsReboot)
		vm.reboot(); vm.sync()
		assertTrue("reboot:SYSTEM" in engine.operations)
		assertEquals(listOf("zygisk on", "reboot"), entries().map { it.action })
	}

	@Test fun settingsWriteTheEnginesValuesAndGateByCapability() {
		val engine = FakeEngine()
		val vm = settings(engine)
		vm.setMountNamespace(MountNamespace.ISOLATE); vm.sync()
		vm.setRestrictNew(true); vm.sync()
		assertEquals(MountNamespace.ISOLATE, vm.d().mountNamespace)
		assertTrue(vm.d().restrictNew)
		vm.createHosts(); vm.sync()
		assertTrue(vm.d().hostsCreated)

		val limited = FakeEngine(capabilities = setOf(Capability.GRANTS))
		val lv = settings(limited)
		lv.setZygisk(true); lv.sync()
		lv.setRestrictNew(true); lv.sync()
		lv.createHosts(); lv.sync()
		assertTrue(limited.operations.isEmpty())
		assertTrue(lv.d().values.isEmpty())
	}

	private fun logs(engine: FakeEngine) = LogsViewModel(engine, audit, { NOW_MILLIS }, Inline)
	private fun LogsViewModel.l() = (state.value as Loadable.Ready).value

	@Test fun logsTabsExportAndClear() {
		val vm = logs(FakeEngine())
		assertEquals(listOf(LogTab.SU, LogTab.ENGINE), vm.l().tabs)
		assertEquals(3, vm.exportText().lines().size)
		assertEquals("su-log.txt", vm.exportName())
		vm.select(LogTab.ENGINE); vm.sync()
		assertTrue(vm.exportText().contains("daemon started"))
		vm.clear(); vm.sync()
		assertTrue(vm.l().isEmpty)
		assertEquals(listOf("clear engine log"), entries().map { it.action })
	}

	@Test fun unavailableUsageHistoryIsNotShownAsAnEmptyLog() {
		val engine = FakeEngine()
		engine.suLogUnavailable = true
		val vm = logs(engine)
		assertTrue(vm.l().suUnavailable)
		assertEquals("", vm.exportText())
		vm.select(LogTab.ENGINE); vm.sync()
		assertFalse(vm.l().suUnavailable)
		engine.suLogUnavailable = false
		vm.select(LogTab.SU); vm.sync()
		assertFalse(vm.l().suUnavailable)
	}

	@Test fun unreadableHistoryIsItsOwnState() {
		val engine = FakeEngine()
		engine.suLogUnreadable = true
		val vm = logs(engine)
		assertTrue(vm.l().suError)
		assertFalse(vm.l().suUnavailable)
	}

	@Test fun rootListShowsLastAllowedUse() {
		val engine = FakeEngine()
		val vm = root(engine)
		vm.sync()
		assertTrue((vm.state.value as Loadable.Ready).value.lastUsed.containsKey(10350))
	}

	@Test fun logsHideTabsTheEngineLacks() {
		val engine = FakeEngine(capabilities = setOf(Capability.ENGINE_LOG))
		val vm = logs(engine)
		assertEquals(listOf(LogTab.ENGINE), vm.l().tabs)
		vm.select(LogTab.SU); vm.sync()
		assertEquals(LogTab.ENGINE, vm.l().tab)
		val none = logs(FakeEngine(capabilities = emptySet()))
		assertTrue(none.l().tabs.isEmpty())
	}

	@Test fun remainingTimeWording() {
		assertEquals("10 min", formatRemaining(600))
		assertEquals("<1 min", formatRemaining(20))
		assertEquals("1 h", formatRemaining(3600))
		assertEquals("1 h 5 min", formatRemaining(3900))
		assertEquals("2 d", formatRemaining(2 * 86_400L + 5))
		assertEquals("Expired", formatRemaining(0))
	}

	@Test fun theAdbShellRowAndRefusedAttemptAreNamedAsAUsbComputer() {
		installed = installed + net.nateshome.rootmanager.core.apps.AppInfo("com.android.shell", "Shell", 2000, isSystem = true, isCore = true)
		val engine = FakeEngine(grants = listOf(Grant(2000, listOf("com.android.shell"), Policy.ALLOW)))
		val vm = root(engine)
		assertEquals("ADB shell (USB computer)", vm.data().rows.single().label)
		engine.emitRefused(2000)
		assertEquals("ADB shell (USB computer)", vm.data().refused.single().label)
		vm.requestAllowRefused(2000); vm.sync()
		assertEquals(listOf("ADB shell (USB computer)"), vm.confirm.value!!.owner.labels)
		assertEquals(listOf("com.android.shell"), vm.confirm.value!!.owner.packages)
	}

	@Test fun historyNamesTheAdbShellByItsLabelAndAppsByPackage() {
		val shell = net.nateshome.rootmanager.core.engine.SuLogEntry(
			NOW_MILLIS, 2000, 5100, 0, "com.android.shell", "Shell", "id", net.nateshome.rootmanager.core.engine.SuAction.ALLOW,
		)
		assertTrue(shell.format().contains(" ALLOW ADB shell (USB computer) (2000>0 pid 5100)"))
		assertFalse(shell.format().contains("com.android.shell"))
		assertTrue(shell.copy(fromUid = 10350, packageName = "com.termux").format().contains(" com.termux (10350>0"))
	}
}
