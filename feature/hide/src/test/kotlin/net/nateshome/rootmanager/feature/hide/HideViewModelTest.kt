package net.nateshome.rootmanager.feature.hide

import kotlinx.coroutines.Dispatchers
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeInstalledApps
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.ui.components.Loadable
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HideViewModelTest {
	@get:Rule val tmp = TemporaryFolder()

	private val hmaBody = resourceText("hma-releases.json")
	private val pifBody = resourceText("pif-releases.json")
	private val installs = mutableListOf<Pair<String, String>>()
	private val urls = mutableListOf<String>()

	private fun serve(r: Request, noDigest: Boolean = false): okhttp3.Response {
		val body = if ("HMA-OSS" in r.url.toString()) hmaBody else pifBody
		return r.answer(200, if (noDigest) body.replace("sha256:", "md5:") else body)
	}

	private fun vm(
		d: DeviceDir, engine: FakeEngine = FakeEngine(denyList = emptyList()), noDigest: Boolean = false,
		apps: List<AppInfo> = listOf(AppInfo("com.example.mail", "Mail", 10403)),
		shell: RootShell = LocalSh()
	): Pair<HideViewModel, AuditLog> {
		val audit = AuditLog(tmp.newFile())
		val updates = HideUpdates(shell, HideReleaseFeed(fakeClient { serve(it, noDigest) }, tmp.newFolder(), { 1L }, Dispatchers.Unconfined), HideCatalog.bundled(), d.root.path)
		val env = HideEnvironment(
			engine, shell, FakeInstalledApps(apps), audit, updates, "net.example.manager",
			onInstallModule = { u, n -> installs += u to n }, onOpenDenyList = {}, openUrl = { urls += it },
			dataRoot = d.root.path, clockMillis = { 7L }, hmaRetryDelayMillis = 0
		)
		return HideViewModel(env, Dispatchers.Unconfined) to audit
	}

	private fun HideViewModel.overview() = (state.value.overview as Loadable.Ready).value

	@Test fun `the cards show what the device and the release lists say`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("hma_oss_zygisk", "oss-177"); d.hma("{}", 1); d.module("playintegrityfix", "v19")
		val (vm, _) = vm(d)
		vm.settle()
		val ov = vm.overview()
		assertEquals(ModuleStatus.ACTIVE, ov.hma.state.status)
		assertEquals("oss-179", ov.hma.update!!.latest)
		assertNull(ov.pif.update)
		assertEquals(ModuleStatus.ACTIVE, ov.pif.state.status)
		assertTrue(ov.canInstall && ov.canRefreshFingerprint)
	}

	@Test fun `an install needs a tap, then a confirmed checksum, and then goes through the app's verified download`() = blocking {
		val d = DeviceDir(tmp.newFolder())
		val (vm, audit) = vm(d)
		vm.settle()
		assertTrue("nothing installs by itself", installs.isEmpty())
		vm.requestInstall("hma")
		val p = vm.state.value.pending!!
		assertEquals("c7b99d668db58bb0acb51cbb01859b8c7736b978957d4dcad83bd177edb65e4d", p.release.sha256)
		assertTrue(installs.isEmpty())
		vm.confirmInstall()
		vm.settle()
		assertEquals(listOf("https://github.com/frknkrc44/HMA-OSS/releases/download/oss-179/HMA-OSS-ZYGISK-oss-179-release.zip" to "HMA-OSS oss-179"), installs)
		assertNull(vm.state.value.pending)
		assertTrue(audit.entries().single().detail.contains("sha256:c7b99d"))
	}

	@Test fun `a release without a checksum is refused until the user confirms it`() = blocking {
		val d = DeviceDir(tmp.newFolder())
		val (vm, _) = vm(d, noDigest = true)
		vm.settle()
		vm.requestInstall("pif")
		assertNull(vm.state.value.pending!!.release.sha256)
		vm.confirmInstall(withoutChecksum = false)
		assertTrue(installs.isEmpty())
		assertTrue(vm.state.value.message!!.contains("no checksum"))
		vm.confirmInstall(withoutChecksum = true)
		assertEquals(1, installs.size)
	}

	@Test fun `an engine that cannot install modules never offers an install`() = blocking {
		val d = DeviceDir(tmp.newFolder())
		val (vm, _) = vm(d, FakeEngine(capabilities = Capability.entries.toSet() - Capability.MODULE_INSTALL))
		vm.settle()
		vm.requestInstall("hma")
		assertNull(vm.state.value.pending)
		assertFalse(vm.overview().canInstall)
		assertTrue(installs.isEmpty())
	}

	@Test fun `Enforce is a tap, capability checked and audited`() = blocking {
		val d = DeviceDir(tmp.newFolder())
		val (vm, audit) = vm(d)
		vm.settle()
		assertFalse(vm.overview().denyEnforced)
		vm.setEnforce(true)
		vm.settle()
		assertTrue(vm.overview().denyEnforced)
		assertEquals("enforce", audit.entries().single().action)
	}

	@Test fun `Refresh fingerprint runs the module's own updater and then applies it`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("playintegrityfix", "v19")
		val dir = d.root.resolve("adb/modules/playintegrityfix")
		dir.resolve("autopif4.sh").writeText("echo \"autopif args=[\$*]\"\n")
		dir.resolve("killpi.sh").writeText("echo killed\n")
		val (vm, audit) = vm(d)
		vm.settle()
		vm.refreshFingerprint()
		vm.settle()
		val c = vm.state.value.console!!
		assertEquals(listOf("autopif args=[-m]", "killed"), c.lines)
		assertEquals(0, c.exitCode); assertFalse(c.running)
		assertEquals(HidePage.CONSOLE, vm.state.value.page)
		assertEquals("refresh-fingerprint", audit.entries().single().action)
		// The module's own skip flag drops -m, as its action script does.
		dir.resolve("skipmatchdevice").writeText("")
		vm.back(); vm.refreshFingerprint(); vm.settle()
		assertEquals("autopif args=[]", vm.state.value.console!!.lines.first())
	}

	@Test fun `a failing updater is shown as failed and does not apply`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("playintegrityfork", "v19")
		val dir = d.root.resolve("adb/modules/playintegrityfork")
		dir.resolve("autopif4.sh").writeText("echo no network\nexit 3\n")
		dir.resolve("killpi.sh").writeText("echo killed\n")
		val (vm, audit) = vm(d)
		vm.settle()
		vm.refreshFingerprint(); vm.settle()
		val c = vm.state.value.console!!
		assertEquals(listOf("no network"), c.lines)
		assertEquals(3, c.exitCode)
		assertFalse(audit.entries().single().ok)
	}

	@Test fun `Refresh fingerprint needs the module installed and active`() = blocking {
		val d = DeviceDir(tmp.newFolder())
		val (vm, _) = vm(d)
		vm.settle()
		vm.refreshFingerprint()
		assertNull(vm.state.value.console)
		assertTrue(vm.state.value.message != null)
	}

	@Test fun `the updater command only ever runs the catalog's scripts, quoted`() {
		val u = HideCatalog.bundled().entry("pif")!!.updater!!
		val cmd = HideViewModel.fingerprintCommand("/data", "playintegrityfix", u)
		assertTrue(cmd.contains("d='/data/adb/modules/playintegrityfix'"))
		assertTrue(cmd.contains("sh \"\$d/autopif4.sh\" \$args && sh \"\$d/killpi.sh\""))
		runCatching { HideViewModel.fingerprintCommand("/data", "bad id; rm -rf /", u) }.let { assertTrue(it.isFailure) }
		runCatching { HideViewModel.fingerprintCommand("/data", "ok", u.copy(args = listOf("; reboot"))) }.let { assertTrue(it.isFailure) }
		runCatching { HideViewModel.fingerprintCommand("/data", "ok", u.copy(script = "../x.sh;")) }.let { assertTrue(it.isFailure) }
	}

	@Test fun `hiding an app from the list updates the rows and the overview count`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("hma_oss_zygisk", "oss-179"); d.hma(resourceText("hma-config-default.json").trim(), 1)
		val (vm, _) = vm(d)
		vm.settle()
		vm.open(HidePage.APPS)
		vm.settle()
		val mail = (vm.state.value.apps as Loadable.Ready).value.rows.single().app
		vm.setHidden(mail, true)
		vm.settle()
		assertTrue((vm.state.value.apps as Loadable.Ready).value.rows.single().hidden)
		assertEquals(1, vm.overview().denyCount)
	}

	@Test fun `coming back reads the DenyList and HMA-OSS again, counting an app hidden in either`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("hma_oss_zygisk", "oss-179"); d.hma(resourceText("hma-config-default.json").trim(), 1)
		val engine = FakeEngine(denyList = emptyList())
		val (vm, _) = vm(d, engine)
		vm.settle()
		assertEquals(0, vm.overview().hiddenCount)
		engine.addDeny(DenyEntry("com.example.mail", "com.example.mail"))
		vm.reload()
		vm.settle()
		assertEquals(1, vm.overview().hiddenCount)
		assertEquals(1, vm.overview().unfinishedCount)
		val row = (vm.state.value.apps as Loadable.Ready).value.rows.single()
		assertEquals(HideGap.TRACES_ONLY, row.gap)
		vm.setHidden(row.app, true)
		vm.settle()
		assertEquals(0, vm.overview().unfinishedCount)
	}

	@Test fun `the switch flips at once, and a write that cannot land puts it back with a plain message and Try again`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("hma_oss_zygisk", "oss-179")
		val config = d.hma(resourceText("hma-config-default.json").trim(), 1).resolve("config.json")
		val shell = MeddlingShell(LocalSh(), config, times = Int.MAX_VALUE)
		val (vm, _) = vm(d, shell = shell)
		vm.settle()
		val mail = AppInfo("com.example.mail", "Mail", 10403)
		val hold = kotlinx.coroutines.CompletableDeferred<Unit>().also { shell.hold = it }
		vm.setHidden(mail, true)
		assertEquals("the row shows the new state while the write runs", mapOf(mail.packageName to true), vm.state.value.toggling)
		hold.complete(Unit)
		vm.settle()
		val s = vm.state.value
		assertTrue(s.toggling.isEmpty())
		assertEquals("Couldn't update HMA-OSS. Try again", s.appsMessage!!.text)
		assertNotNull(s.appsMessage!!.retry)
		assertEquals(0, vm.overview().hiddenCount)
		// Once HMA-OSS leaves the file alone, Try again does it.
		shell.times = 0
		vm.retryHidden()
		vm.settle()
		assertNull(vm.state.value.appsMessage)
		assertEquals(1, vm.overview().hiddenCount)
		assertEquals(0, vm.overview().unfinishedCount)
	}

	@Test fun `checking an app produces findings and Back returns to the list`() = blocking {
		val d = DeviceDir(tmp.newFolder())
		val (vm, _) = vm(d)
		vm.settle()
		vm.open(HidePage.CHECK); vm.settle()
		val app = vm.state.value.check.apps.single()
		vm.check(app); vm.settle()
		assertEquals(6, vm.state.value.check.findings!!.size)
		vm.back()
		assertNull(vm.state.value.check.selected)
		assertEquals(HidePage.CHECK, vm.state.value.page)
		vm.back()
		assertEquals(HidePage.OVERVIEW, vm.state.value.page)
	}
}
