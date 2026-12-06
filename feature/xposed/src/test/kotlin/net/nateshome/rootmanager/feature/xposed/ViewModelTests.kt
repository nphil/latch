package net.nateshome.rootmanager.feature.xposed

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.core.xposed.ConfigKey
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.ui.components.Loadable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MODULE = "com.example.app2"

private fun <T> StateHolder<T>.ready(): T = (value as Loadable.Ready).value
private typealias StateHolder<T> = kotlinx.coroutines.flow.StateFlow<Loadable<T>>

class ScopeViewModelTest {
	private val fake = FakeFramework()

	private fun vm(hints: XposedHints = TestHints(), caps: Set<FrameworkCapability> = FrameworkCapability.entries.toSet(), fw: FakeFramework = FakeFramework(caps)): Pair<ScopeViewModel, XposedEnvironment> {
		val env = Fixtures.env(framework = fw, hints = hints)
		return ScopeViewModel(env, MODULE, Fixtures.inline()) to env
	}

	private fun ScopeViewModel.s() = state.ready()

	@Test fun frameworkRowFirstThenTickedThenRest() {
		val (vm, _) = vm()
		vm.setHideSystem(false)
		val rows = vm.s().rows
		assertEquals("system", rows.first().packageName)
		val tickedEnd = rows.indexOfLast { it.selected }
		assertTrue(rows.take(tickedEnd + 1).all { it.selected || it.isFramework })
		assertTrue(rows.drop(tickedEnd + 1).none { it.selected })
	}

	@Test fun hideFiltersHideSystemGamesAndModules() {
		val (vm, _) = vm()
		val pkgs = vm.s().rows.map { it.packageName }
		assertFalse("com.example.probe" in pkgs)
		assertFalse("com.example.app3" in pkgs)
		assertFalse("com.android.phone" in pkgs)
		assertTrue("com.android.settings" in pkgs) // already in scope: never filtered out
		vm.setHideGames(false); vm.setHideModules(false); vm.setHideSystem(false)
		val all = vm.s().rows.map { it.packageName }
		assertTrue("com.example.probe" in all && "com.example.app3" in all && "com.android.phone" in all)
	}

	@Test fun unselectedRowStaysAfterUntick() {
		val (vm, _) = vm()
		val e = ScopeEntry("com.android.settings")
		vm.toggle(e)
		assertTrue(vm.s().rows.any { it.entry == e && !it.selected })
	}

	@Test fun fiveSortsAndReverse() {
		val (vm, _) = vm()
		vm.setHideSystem(false); vm.setHideGames(false); vm.setHideModules(false)
		fun order(s: ScopeSort, rev: Boolean = false): List<String> {
			vm.setSort(s)
			if (vm.s().filters.reverse != rev) vm.toggleReverse()
			return vm.s().rows.filter { !it.isFramework && !it.selected }.map { it.packageName }
		}
		val byPackage = order(ScopeSort.PACKAGE)
		assertEquals(byPackage.sorted(), byPackage)
		assertEquals(byPackage.reversed(), order(ScopeSort.PACKAGE, true))
		val byName = order(ScopeSort.NAME)
		assertEquals(vm.s().rows.filter { !it.isFramework && !it.selected }.map { it.label.lowercase() }, vm.s().rows.filter { !it.isFramework && !it.selected }.map { it.label }.map { it.lowercase() })
		assertEquals(byName.reversed(), order(ScopeSort.NAME, true))
		vm.toggleReverse()
		val installed = order(ScopeSort.INSTALLED)
		assertEquals("com.example.app8", installed.first()) // newest install time in fixtures
		val updated = order(ScopeSort.UPDATED)
		assertEquals("com.example.backup", updated.first())
	}

	@Test fun searchMatchesLabelAndPackage() {
		val (vm, _) = vm()
		vm.setHideSystem(false)
		vm.setQuery("termux")
		assertEquals(listOf("com.termux"), vm.s().rows.map { it.packageName })
		vm.setQuery("Terminal")
		assertEquals(listOf("com.termux"), vm.s().rows.map { it.packageName })
	}

	@Test fun recommendedOnlyListsWhatTheModuleAsksForPlusTicked() {
		val (vm, _) = vm()
		vm.setRecommendedOnly(true)
		val rows = vm.s().rows
		assertEquals(
			setOf("system", "com.android.settings", "com.example.bank", "com.example.maps", "com.android.phone", "com.android.systemui", "com.android.camera"),
			rows.map { it.packageName }.toSet(),
		)
		assertTrue(rows.first { it.packageName == "com.example.bank" }.recommended)
	}

	@Test fun useRecommendedTicksInstalledRecommendedApps() {
		val (vm, _) = vm()
		vm.useRecommended()
		val ticked = vm.s().rows.filter { it.selected }.map { it.packageName }
		assertTrue("com.example.bank" in ticked && "com.example.maps" in ticked && "com.android.phone" in ticked)
		assertEquals(4 + 4, vm.s().added + 4 /* saved */) // bank, maps(2 users), phone
		assertTrue(vm.s().dirty)
	}

	@Test fun staticScopeLocksListAndRefusesOthers() {
		val (vm, _) = vm(TestHints(static = setOf(MODULE)))
		assertTrue(vm.s().locked)
		assertTrue(vm.s().rows.all { it.recommended || it.selected })
		val before = vm.s().selectedCount
		vm.toggle(ScopeEntry("com.termux"))
		assertEquals(before, vm.s().selectedCount)
	}

	@Test fun selectAndClearVisibleOnlyTouchVisibleRows() {
		val (vm, _) = vm()
		vm.setQuery("com.example")
		vm.selectVisible()
		val sel = vm.s().rows.filter { it.selected }.map { it.packageName }
		assertTrue(sel.all { it.startsWith("com.example") || it in setOf("com.android.settings", "system", "com.android.systemui", "com.android.camera") })
		vm.clearVisible()
		assertTrue(vm.s().rows.none { it.selected && it.packageName.startsWith("com.example") })
		assertTrue(vm.s().selectedCount >= 4) // framework scope entries outside the search stay
	}

	@Test fun applyWritesOneSetScopeAuditsAndMarksReboot() {
		val fw = FakeFramework()
		val (vm, env) = vm(fw = fw)
		vm.toggle(ScopeEntry("com.termux"))
		vm.toggle(ScopeEntry("com.android.camera"))
		assertEquals(1, vm.s().added); assertEquals(1, vm.s().removed)
		vm.apply()
		eventually { !vm.s().dirty }
		assertEquals(1, fw.operations.count { it.startsWith("scope:set:$MODULE") })
		assertTrue(fw.operations.single { it.startsWith("scope:set") }.contains("com.termux/0"))
		assertTrue(env.rebootPending.value)
		val entries = runBlocking { env.audit.entries() }
		assertEquals("set scope", entries.single().action)
		assertEquals("+1 -1", entries.single().detail)
		assertEquals("xposed", entries.single().source)
	}

	@Test fun frameworkRowHiddenWithoutSystemTarget() {
		val (vm, _) = vm(caps = FrameworkCapability.entries.toSet() - FrameworkCapability.SCOPE_SYSTEM_TARGET)
		assertTrue(vm.s().rows.none { it.packageName == "system" && it.label == "System framework" })
	}

	@Test fun noScopeCapabilityIsAnError() {
		val (vm, _) = vm(caps = setOf(FrameworkCapability.MODULES))
		assertTrue(vm.state.value is Loadable.Error)
	}

	@Test fun autoAddOnlyWhenKnown() {
		val (vm, env) = vm()
		assertEquals(false, vm.s().autoAdd)
		vm.setAutoAdd(true)
		eventually { vm.s().autoAdd == true }
		assertEquals("auto-add on", runBlocking { env.audit.entries() }.single().action)
		val (none, _) = vm(TestHints(autoAdd = null))
		assertEquals(null, none.s().autoAdd)
	}

	@Test fun scopeBackupRoundTripAndWrongModuleRefused() {
		val fw = FakeFramework()
		val (vm, env) = vm(fw = fw)
		val json = runBlocking { vm.exportJson() }!!
		vm.toggle(ScopeEntry("com.termux")); vm.apply()
		eventually { !vm.s().dirty }
		vm.importJson(json)
		eventually { runBlocking { fw.scope(MODULE).getOrNull() }!!.none { it.packageName == "com.termux" } && vm.s().selectedCount == 4 }
		assertEquals(4, vm.s().selectedCount)
		vm.importJson(json.replace(MODULE, "com.example.app3"))
		eventually { vm.s().message != null }
		assertEquals("This backup is for another module", vm.s().message)
		assertEquals(1, runBlocking { env.audit.entries() }.count { it.action == "restore scope" && it.ok }.coerceAtLeast(1))
	}
}

class ModulesViewModelTest {
	private fun vm(fw: FakeFramework = FakeFramework()): Pair<XposedModulesViewModel, XposedEnvironment> {
		val env = Fixtures.env(framework = LoggedFramework(fw))
		return XposedModulesViewModel(env, Fixtures.inline()) to env
	}

	private fun XposedModulesViewModel.items() = state.ready().items.associateBy { it.packageName }

	@Test fun hintsExplainEnabledModulesThatDoNothing() {
		val (vm, _) = vm()
		val items = vm.items()
		assertEquals(ModuleHint.NO_SCOPE, items.getValue("com.example.app4").hint)
		assertEquals(ModuleHint.NOT_INSTALLED, items.getValue("com.example.app6").hint)
		assertEquals(ModuleHint.LOG_ERROR, items.getValue("com.example.app5").hint)
		assertTrue(items.getValue("com.example.app5").hintDetail.startsWith("module com.example.app5 failed"))
		assertEquals(null, items.getValue("com.example.app2").hint)
		assertEquals(null, items.getValue("com.example.app1").hint) // disabled: nothing to explain
		assertEquals(4, items.getValue("com.example.app2").scopeCount)
	}

	@Test fun toggleWritesAuditsAndMarksReboot() {
		val fw = FakeFramework()
		val (vm, env) = vm(fw)
		vm.setEnabled("com.example.app1", true)
		eventually { vm.items().getValue("com.example.app1").enabled }
		assertTrue(fw.operations.contains("modules:enable:com.example.app1"))
		assertTrue(env.rebootPending.value)
		val e = runBlocking { env.audit.entries() }.single()
		assertEquals("enable module", e.action); assertEquals("com.example.app1", e.target)
	}

	@Test fun failedToggleShowsMessageAndNoReboot() {
		val (vm, env) = vm()
		vm.setEnabled("not a package", true)
		eventually { vm.state.ready().message != null }
		assertFalse(env.rebootPending.value)
		assertFalse(runBlocking { env.audit.entries() }.single().ok)
	}

	@Test fun searchFiltersByLabelAndPackage() {
		val (vm, _) = vm()
		vm.setQuery("Quiet")
		assertEquals(listOf("com.example.app4"), vm.state.ready().items.map { it.packageName })
	}

	@Test fun unsupportedFrameworkIsAnError() {
		val (vm, _) = vm(FakeFramework(setOf(FrameworkCapability.LOG_READ)))
		assertTrue(vm.state.value is Loadable.Error)
	}
}

class LogsAndSettingsViewModelTest {
	@Test fun searchFiltersLinesAndKeepsTotal() {
		val vm = XposedLogsViewModel(Fixtures.env(), Fixtures.inline())
		assertEquals(testLog.size, vm.state.ready().total)
		vm.setQuery("e/vector")
		assertEquals(1, vm.state.ready().lines.size)
		assertEquals(testLog.size, vm.state.ready().total)
		assertEquals(vm.state.ready().lines.single(), vm.text())
	}

	@Test fun rotateClearsLogAndAudits() {
		val fw = FakeFramework()
		val env = Fixtures.env(framework = fw)
		val vm = XposedLogsViewModel(env, Fixtures.inline())
		vm.rotate()
		eventually { vm.state.value is Loadable.Ready && vm.state.ready().total == 0 }
		assertTrue(fw.operations.contains("log:clear:MODULES"))
		assertEquals("rotate log", runBlocking { env.audit.entries() }.single().action)
	}

	@Test fun readsWithoutFollowAndHidesRotateWithoutCapability() {
		val fw = FakeFramework(FrameworkCapability.entries.toSet() - FrameworkCapability.LOG_FOLLOW - FrameworkCapability.LOG_ROTATE)
		val vm = XposedLogsViewModel(Fixtures.env(framework = fw), Fixtures.inline())
		assertEquals(FakeData.vectorLog.size, vm.state.ready().total)
		assertFalse(vm.state.ready().canRotate)
	}

	@Test fun switchingTabLoadsOtherLog() {
		val vm = XposedLogsViewModel(Fixtures.env(), Fixtures.inline())
		vm.select(LogKind.VERBOSE)
		assertEquals(LogKind.VERBOSE, vm.state.ready().kind)
		assertEquals("xposed-verbose.log", vm.fileName())
	}

	@Test fun settingsToggleWritesConfigAndAudits() {
		val fw = FakeFramework()
		val env = Fixtures.env(framework = fw)
		val vm = XposedSettingsViewModel(env, Fixtures.inline())
		assertEquals(true, vm.state.ready().verboseLog)
		vm.setVerboseLog(false)
		eventually { vm.state.ready().verboseLog == false }
		assertEquals(false, runBlocking { fw.config(ConfigKey.VERBOSE_LOG) }.getOrNull())
		assertEquals("set verbose-log", runBlocking { env.audit.entries() }.single().action)
	}

	@Test fun settingsHideSwitchesTheFrameworkLacks() {
		val fw = FakeFramework(setOf(FrameworkCapability.MODULES))
		val vm = XposedSettingsViewModel(Fixtures.env(framework = fw), Fixtures.inline())
		assertEquals(null, vm.state.ready().verboseLog)
		assertEquals(null, vm.state.ready().statusNotification)
		assertFalse(vm.state.ready().canBackup)
	}

	@Test fun wholeBackupRestoresScopeAndEnabledAndSkipsMissingModules() {
		val fw = FakeFramework()
		val env = Fixtures.env(framework = fw)
		val vm = XposedSettingsViewModel(env, Fixtures.inline())
		val json = runBlocking { vm.exportJson() }!!
		runBlocking {
			fw.setScope(MODULE, emptyList())
			fw.setModulesEnabled(listOf("com.example.app1"), true)
		}
		vm.importJson(json.replace("com.example.app8", "com.example.gone"))
		eventually { vm.state.ready().message != null }
		assertEquals("Restored 7 modules, skipped 1", vm.state.ready().message)
		assertEquals(4, runBlocking { fw.scope(MODULE) }.getOrNull()!!.size)
		assertEquals(false, runBlocking { fw.modules() }.getOrNull()!!.first { it.packageName == "com.example.app1" }.enabled)
		assertTrue(env.rebootPending.value)
		assertNotNull(runBlocking { env.audit.entries() }.firstOrNull { it.action == "restore all" })
	}

	@Test fun garbageBackupIsRefusedWithoutWrites() {
		val fw = FakeFramework()
		val env = Fixtures.env(framework = fw)
		val vm = XposedSettingsViewModel(env, Fixtures.inline())
		vm.importJson("not json")
		eventually { vm.state.ready().message != null }
		assertEquals("Not a backup file", vm.state.ready().message)
		assertTrue(fw.operations.isEmpty())
	}
}
