package net.nateshome.rootmanager.feature.bridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.core.shell.FakeShell
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.core.xposed.XModule
import net.nateshome.rootmanager.ui.components.Loadable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeViewModelTest {
	private val own = "net.nateshome.rootmanager"
	private val now = 1_700_000_300_000L

	private fun reading(helperCode: Int?, alive: Int?, config: String, active: String, events: String, hooks: String = ""): String = buildString {
		append("@@helper\n")
		if (helperCode != null) append("versionCode=$helperCode\n")
		append("@@alive\n").append(alive?.toString().orEmpty()).append("\n")
		append("@@hooks\n").append(hooks)
		append("@@config\n").append(config)
		append("@@active\n").append(active)
		append("@@events\n").append(events)
	}

	private class Rig(val shell: FakeShell, val framework: FakeFramework, var saved: BridgeSettings?, val snaps: MutableList<BridgeSnapshot> = mutableListOf())

	private fun rig(output: String, enabled: Boolean, scope: Boolean, settings: BridgeSettings = BridgeSettings()): Pair<BridgeViewModel, Rig> {
		val shell = FakeShell()
		shell.reply(BridgeCommands.read, output)
		val written = BridgeCommands.write(BridgeFiles.CONFIG, BridgeConfig.of(settings).render())
		shell.reply(written, "")
		val fw = FakeFramework(modules = listOf(XModule(own, 10200, enabled)), scopes = if (scope) mapOf(own to listOf(ScopeEntry.FRAMEWORK)) else emptyMap())
		val r = Rig(shell, fw, null)
		val env = BridgeEnvironment(
			shell, fw, own, settings, { r.saved = it }, { setOf("com.android.chrome", "com.chrome.beta") }, {},
			onSnapshot = { r.snaps += it }, clockMillis = { now }
		)
		return BridgeViewModel(env, Dispatchers.Unconfined) to r
	}

	private fun BridgeViewModel.data(): BridgeData = ((state.value.data) as Loadable.Ready).value

	private val events = "1700000000|attach|0e8d:2000|02/02/00|MT65xx Preloader|mediatek|\n1700000001|hook|0e8d:2000|||mediatek|serial\n"

	@Test fun readyWhenHelperAndHooksAreLiveAndShowsTheRecentDevice() = runBlocking {
		val cfg = BridgeConfig.of(BridgeSettings()).render()
		val (vm, r) = rig(reading(BridgeFiles.HELPER_VERSION_CODE, BridgeFiles.HOOK_REVISION, cfg, "0e8d:2000\n", events), enabled = true, scope = true)
		vm.settle()
		val d = vm.data()
		assertEquals(HelperCheck.READY, d.helper)
		assertEquals(HookCheck.ACTIVE, d.hook)
		assertTrue(d.ready)
		assertEquals(1, d.attached)
		assertEquals("MT65xx Preloader", d.recent.single().name)
		assertEquals(listOf("Serial number added"), d.recent.single().did)
		assertEquals(listOf("com.android.chrome", "com.chrome.beta"), d.browsers.map { it.packageName })
		assertEquals(1, r.snaps.size)
		assertFalse("config already matches: nothing is written", r.shell.commands.any { it.startsWith("mkdir") })
	}

	@Test fun aMissingCoreHookMeansNotReadyAndNamesTheProblem() = runBlocking {
		val cfg = BridgeConfig.of(BridgeSettings()).render()
		val hooks = "permission|on|2|\nserial|missing|0|class UsbSerialReader\npicker|on|1|\nkill|failing|1|IllegalStateException: x\n"
		val (vm, _) = rig(reading(BridgeFiles.HELPER_VERSION_CODE, BridgeFiles.HOOK_REVISION, cfg, "", "", hooks), enabled = true, scope = true)
		vm.settle()
		val d = vm.data()
		assertEquals(HookCheck.ACTIVE, d.hook)
		assertTrue(d.coreBroken)
		assertFalse(d.ready)
		assertEquals(listOf("serial", "kill"), d.hookProblems.map { it.id })
	}

	@Test fun aBrokenOptionalHookIsShownButTheBridgeIsStillReady() = runBlocking {
		val cfg = BridgeConfig.of(BridgeSettings()).render()
		val hooks = "permission|on|2|\nserial|on|1|\ngreeze|missing|0|class GreezeManagerService\n"
		val (vm, _) = rig(reading(BridgeFiles.HELPER_VERSION_CODE, BridgeFiles.HOOK_REVISION, cfg, "", "", hooks), enabled = true, scope = true)
		vm.settle()
		assertTrue(vm.data().ready)
		assertEquals(listOf("greeze"), vm.data().hookProblems.map { it.id })
	}

	@Test fun anOldHookFileIsIgnoredUntilTheRestart() = runBlocking {
		val cfg = BridgeConfig.of(BridgeSettings()).render()
		val (vm, _) = rig(reading(BridgeFiles.HELPER_VERSION_CODE, BridgeFiles.HOOK_REVISION - 1, cfg, "", "", "permission|missing|0|\n"), enabled = true, scope = true)
		vm.settle()
		assertEquals(HookCheck.RESTART, vm.data().hook)
		assertTrue(vm.data().hookProblems.isEmpty())
	}

	@Test fun notReadyUntilTheHooksRunAndTheHelperIsCurrent() = runBlocking {
		val (a, _) = rig(reading(5, null, "", "", ""), enabled = false, scope = false)
		a.settle()
		assertEquals(HelperCheck.OUTDATED, a.data().helper)
		assertEquals(HookCheck.OFF, a.data().hook)
		assertFalse(a.data().ready)
		val (b, _) = rig(reading(null, null, "", "", ""), enabled = true, scope = true)
		b.settle()
		assertEquals(HelperCheck.MISSING, b.data().helper)
		assertEquals("enabled and scoped but not started yet", HookCheck.RESTART, b.data().hook)
		val (c, _) = rig(reading(6, 0, "", "", ""), enabled = true, scope = false)
		c.settle()
		assertEquals("module on without the system scope", HookCheck.OFF, c.data().hook)
	}

	@Test fun theConfigIsWrittenWhenTheDeviceHasNoneOrAnOldOne() = runBlocking {
		val (vm, r) = rig(reading(6, 1, "", "", ""), enabled = true, scope = true)
		vm.settle()
		assertTrue(r.shell.commands.any { it.contains("/data/system/hwbridge") && it.contains("mediatek=0e8d:0003") })
	}

	@Test fun switchesAreSavedAndWrittenToTheDevice() = runBlocking {
		val cfg = BridgeConfig.of(BridgeSettings()).render()
		val (vm, r) = rig(reading(6, 1, cfg, "", ""), enabled = true, scope = true)
		vm.settle()
		val next = BridgeSettings(types = BridgeSettings().types - DeviceKind.ESP)
		r.shell.reply(BridgeCommands.write(BridgeFiles.CONFIG, BridgeConfig.of(next).render()), "")
		vm.setType(DeviceKind.ESP, false)
		vm.settle()
		assertEquals(next, r.saved)
		assertFalse(DeviceKind.ESP in vm.data().types)
		assertTrue(r.shell.commands.last().let { it.contains("mediatek=") && !it.contains("esp=") })
		assertEquals("Add an unlisted device and remove it again", 0, vm.data().settings.custom.size)
	}

	@Test fun addingAndRemovingADeviceChangesTheListedSet() = runBlocking {
		val cfg = BridgeConfig.of(BridgeSettings()).render()
		val (vm, r) = rig(reading(6, 1, cfg, "", "1700000100|attach|1234:abcd|02/02/00|Gadget||\n"), enabled = true, scope = true)
		vm.settle()
		val row = vm.data().recent.single()
		assertFalse(row.listed)
		vm.add(row)
		vm.settle()
		assertEquals(listOf(CustomDevice(UsbId(0x1234, 0xabcd), "Gadget")), r.saved!!.custom)
		assertTrue(vm.data().recent.single().listed)
		vm.remove(UsbId(0x1234, 0xabcd))
		assertTrue(r.saved!!.custom.isEmpty())
	}

	@Test fun turningOnTheHooksEnablesTheModuleWithTheSystemScope() = runBlocking {
		val (vm, r) = rig(reading(6, null, "", "", ""), enabled = false, scope = false)
		vm.settle()
		assertEquals(HookCheck.OFF, vm.data().hook)
		vm.turnOnHooks()
		vm.settle()
		assertEquals(HookCheck.RESTART, vm.data().hook)
		assertTrue(r.framework.operations.isNotEmpty())
		assertNotNull(vm.data())
	}

	@Test fun anUnreadableDeviceKeepsTheOldScreenAsStale() = runBlocking {
		val shell = FakeShell()
		val env = BridgeEnvironment(
			shell, FakeFramework(modules = listOf(XModule(own, 1, true))), own, BridgeSettings(), {}, { emptySet() }, {},
			initial = BridgeSnapshot(emptyList(), HelperCheck.READY, HookCheck.ACTIVE, 0, 1L), clockMillis = { now }
		)
		val vm = BridgeViewModel(env, Dispatchers.Unconfined)
		vm.settle()
		val ready = vm.state.value.data as Loadable.Ready
		assertNotNull("opens on the last read and keeps it when the read fails", ready.staleAge)
	}
}
