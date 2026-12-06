package net.nateshome.rootmanager.feature.engines

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.engine.BootImage
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.core.engine.BootTarget
import net.nateshome.rootmanager.core.engine.WritePlan
import net.nateshome.rootmanager.ui.components.Loadable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EnginesViewModelTest {
	@get:Rule val tmp = TemporaryFolder()

	private val newerMagisk = fresh(releaseOf(magiskEntry, "31.2"), releaseOf(magiskEntry, "31.1"))
	private val updates = FakeUpdates(feeds = mapOf("magisk" to newerMagisk, "vector" to fresh(releaseOf(vectorEntry, "2.2"))))

	private fun vm(
		engine: FakeEngine = FakeEngine(),
		updates: UpdateSource = this.updates,
		framework: FakeFramework? = FakeFramework(),
		pickImage: suspend () -> String? = { null },
		authenticate: suspend () -> Boolean = { true },
		health: suspend () -> FrameworkHealth? = { null },
		exporter: ImageExporter? = null
	): EnginesViewModel {
		val v = EnginesViewModel(environment(tmp.root, engine, framework, updates, pickImage, authenticate, health, exporter), Inline)
		runBlocking { v.settle() }
		return v
	}

	private fun EnginesViewModel.sync() = runBlocking { settle() }
	private fun EnginesViewModel.page() = state.value.page
	private fun EnginesViewModel.card(id: String) = (state.value.cards as Loadable.Ready).value.first { it.id == id }
	private fun audit() = runBlocking { newAudit(tmp.root).entries() }

	/** Magisk package page for the newest release, download ready, target read. */
	private fun EnginesViewModel.openMagisk(update: Boolean = true): Page.Package {
		openPackage("magisk", update)
		sync()
		return page() as Page.Package
	}

	// ---- overview ----

	@Test fun `overview shows the engine and the framework with versions and the newest release`() {
		val v = vm()
		val magisk = v.card("magisk")
		assertEquals("31.1", magisk.version)
		assertEquals("31.2", magisk.latest?.version)
		assertTrue(magisk.updateAvailable)
		assertTrue(magisk.canUpdate && magisk.canManage)
		assertEquals(TestedState.WITHIN, magisk.installedTested)
		val vector = v.card("vector")
		assertEquals("2.2", vector.version)
		assertFalse(vector.updateAvailable)
		assertTrue(vector.facts.any { it.text == "6 modules" })
	}

	@Test fun `a release beyond the tested range is flagged on the card`() {
		val magisk = vm().card("magisk")
		assertEquals(TestedState.NEWER, magisk.latestTested)
		assertNotNull(TestedRange.warning("Release", "31.2", magisk.tested))
	}

	@Test fun `an engine that is not installed offers nothing`() {
		val v = vm(engine = FakeEngine(status = FakeData.magiskStatus.copy(installed = false, version = "")))
		val magisk = v.card("magisk")
		assertFalse(magisk.installed || magisk.updateAvailable || magisk.canUpdate)
	}

	@Test fun `offline feed leaves versions and no update`() {
		val v = vm(updates = FakeUpdates(feeds = emptyMap()))
		val magisk = v.card("magisk")
		assertTrue(magisk.feed is Feed.Offline)
		assertNull(magisk.latest)
		assertFalse(magisk.updateAvailable)
		assertEquals("31.1", magisk.version)
	}

	@Test fun `a stale feed still offers the old newest release`() {
		val v = vm(updates = FakeUpdates(feeds = mapOf("magisk" to Feed.Stale(newerMagisk.releases, NOW - 7_200_000, "No connection"))))
		assertTrue(v.card("magisk").updateAvailable)
		assertTrue(v.card("magisk").feed is Feed.Stale)
	}

	@Test fun `without an engine capability its entries are not offered`() {
		val v = vm(engine = FakeEngine(capabilities = setOf(Capability.MODULE_INSTALL)))
		assertFalse(v.card("magisk").canManage)
		assertFalse(v.card("magisk").canUpdate)
		assertTrue(v.card("vector").canUpdate)
		assertTrue(v.card("vector").canManage)
	}

	@Test fun `vector offers install and repair, with no boot tools, whenever the engine installs modules`() {
		val v = vm(engine = FakeEngine(capabilities = setOf(Capability.MODULE_INSTALL)))
		v.openPackage("vector", update = false)
		v.sync()
		val p = v.page() as Page.Package
		assertEquals("2.2", p.release?.version)
		assertEquals(null, p.target)
		val none = vm(engine = FakeEngine(capabilities = emptySet()))
		assertFalse(none.card("vector").canManage)
	}

	// ---- package page ----

	@Test fun `opening an update downloads the newest release and shows its SHA-256`() {
		val v = vm()
		val p = v.openMagisk()
		assertEquals("31.2", p.release?.version)
		assertEquals(listOf("magisk:31.2"), updates.downloads)
		val ready = p.download as DownloadState.Ready
		assertEquals("ab".repeat(32), ready.verification.sha256)
		assertTrue(ready.verification.signerPinned)
	}

	@Test fun `repair tools default to the installed version, the other versions stay selectable`() {
		val v = vm()
		val p = v.openMagisk(update = false)
		assertEquals("31.1", p.release?.version)
		assertEquals(listOf("31.2", "31.1"), p.candidates.map { it.version })
		v.chooseRelease(p.candidates[0])
		v.sync()
		assertEquals("31.2", (v.page() as Page.Package).release?.version)
	}

	@Test fun `install options start from what the device suggests`() {
		val target = FakeData.bootTarget.copy(defaults = FakeData.bootTarget.defaults.copy(keepVerity = true, keepForceEncrypt = true))
		val engine = FakeEngine().apply { bootTargetValue = target }
		val p = vm(engine = engine).openMagisk()
		assertTrue(p.choices.keepVerity && p.choices.keepForceEncrypt)
		assertFalse(p.choices.recoveryMode)
	}

	@Test fun `a failed download blocks everything and can be retried`() {
		val failing = FakeUpdates(feeds = updates.feeds, failure = "The package is signed by a different certificate than expected")
		val engine = FakeEngine()
		val v = vm(engine, failing)
		val p = v.openMagisk()
		assertTrue(p.download is DownloadState.Failed)
		v.requestWrite(WriteOp.DIRECT)
		v.fixEnvironment()
		v.patchImage()
		assertTrue(v.page() is Page.Package)
		assertTrue(engine.operations.isEmpty())
		failing.failure = null
		v.retryDownload()
		v.sync()
		assertTrue((v.page() as Page.Package).download is DownloadState.Ready)
	}

	// ---- D4 ----

	@Test fun `no boot image write happens before the confirm hold`() {
		val engine = FakeEngine()
		val v = vm(engine)
		v.openMagisk()
		for (op in WriteOp.entries) {
			v.requestWrite(op)
			v.sync()
			assertTrue("$op opens the confirm screen", v.page() is Page.ConfirmWrite)
			v.cancelWrite()
			assertTrue(v.page() is Page.Package)
		}
		assertTrue(engine.operations.isEmpty())
		assertTrue(audit().isEmpty())
	}

	@Test fun `confirm does nothing unless the confirm screen is open`() {
		val engine = FakeEngine()
		val v = vm(engine)
		v.confirmWrite()
		v.openMagisk()
		v.confirmWrite()
		v.sync()
		assertTrue(v.page() is Page.Package)
		assertTrue(engine.operations.isEmpty())
	}

	@Test fun `the confirm screen names the partition, the slot and the backup state`() {
		val v = vm()
		v.openMagisk()
		v.requestWrite(WriteOp.DIRECT)
		val c = v.page() as Page.ConfirmWrite
		assertEquals("init_boot_b", c.write.image.partition)
		assertEquals("_b", c.write.image.slot)
		assertTrue(c.write.plan.backup.present)
		v.cancelWrite()
		v.requestWrite(WriteOp.INACTIVE_SLOT)
		assertEquals("init_boot_a", (v.page() as Page.ConfirmWrite).write.image.partition)
	}

	@Test fun `confirming writes once, reports the result and records an audit trail`() {
		val engine = FakeEngine()
		val v = vm(engine)
		v.openMagisk()
		v.requestWrite(WriteOp.DIRECT)
		v.confirmWrite()
		v.confirmWrite()
		v.sync()
		assertEquals(listOf("install:DIRECT"), engine.operations)
		val console = v.page() as Page.Console
		assertFalse(console.running)
		assertEquals(0, console.exitCode)
		assertTrue(console.lines.isNotEmpty())
		assertTrue(console.canReboot && console.canSoftReboot)
		val trail = audit()
		assertEquals(2, trail.size)
		assertTrue(trail[0].action.endsWith("started") && "init_boot_b" in trail[0].target && "ab".repeat(32) in trail[0].detail)
		assertTrue(trail[1].ok)
	}

	@Test fun `each operation runs its own flow`() {
		val engine = FakeEngine()
		val v = vm(engine)
		for (op in WriteOp.entries) {
			v.openMagisk()
			v.requestWrite(op)
			v.confirmWrite()
			v.sync()
			v.back()
		}
		assertEquals(listOf("install:DIRECT", "install:INACTIVE_SLOT", "restoreStock", "uninstall"), engine.operations)
	}

	@Test fun `a failed lock check writes nothing`() {
		val engine = FakeEngine()
		val v = vm(engine, authenticate = { false })
		v.openMagisk()
		v.requestWrite(WriteOp.DIRECT)
		v.confirmWrite()
		v.sync()
		val c = v.page() as Page.ConfirmWrite
		assertFalse(c.busy)
		assertTrue(engine.operations.isEmpty())
		assertTrue(audit().isEmpty())
	}

	@Test fun `if the boot partition changed since it was shown nothing is written`() {
		val engine = FakeEngine()
		val v = vm(engine)
		v.openMagisk()
		v.requestWrite(WriteOp.DIRECT)
		val other = BootImage("init_boot_a", "/dev/block/by-name/init_boot_a", "_a")
		engine.bootTargetValue = BootTarget(other, BootImage("init_boot_b", "/dev/block/by-name/init_boot_b", "_b"), FakeData.bootTarget.backup)
		v.confirmWrite()
		v.sync()
		val c = v.page() as Page.ConfirmWrite
		assertEquals("init_boot_a", c.write.image.partition)
		assertNotNull(v.state.value.message)
		assertTrue(engine.operations.isEmpty())
		// The user has now seen the new target and can confirm it.
		v.confirmWrite()
		v.sync()
		assertEquals(listOf("install:DIRECT"), engine.operations)
	}

	@Test fun `the recovery switch is part of what is planned and confirmed`() {
		val engine = FakeEngine()
		val v = vm(engine)
		val p = v.openMagisk()
		v.setChoices(p.choices.copy(recoveryMode = true))
		v.requestWrite(WriteOp.DIRECT)
		v.sync()
		val c = v.page() as Page.ConfirmWrite
		assertTrue(c.write.choices.recoveryMode)
		assertEquals(listOf("DIRECT:recovery=true"), engine.plans)
		assertTrue(engine.operations.isEmpty())
		v.confirmWrite()
		v.sync()
		assertEquals(listOf("DIRECT:recovery=true", "DIRECT:recovery=true"), engine.plans)
		assertEquals(listOf("install:DIRECT"), engine.operations)
	}

	@Test fun `a write whose partitions cannot be established never reaches the confirm screen`() {
		val engine = FakeEngine().apply { planError = "The uninstall scope could not be read" }
		val v = vm(engine)
		v.openMagisk()
		v.requestWrite(WriteOp.UNINSTALL)
		v.sync()
		assertTrue(v.page() is Page.Package)
		assertTrue(v.state.value.message!!.contains("The uninstall scope could not be read"))
		assertTrue(engine.operations.none { it == "uninstall" })
	}

	@Test fun `an uninstall shows every partition it may write and confirms exactly those`() {
		val dtbo = BootImage("dtbo_b", "/dev/block/by-name/dtbo_b", "_b")
		val engine = FakeEngine(uninstallExtras = listOf(dtbo))
		val v = vm(engine)
		v.openMagisk()
		v.requestWrite(WriteOp.UNINSTALL)
		v.sync()
		val w = (v.page() as Page.ConfirmWrite).write
		assertEquals(listOf("init_boot_b", "dtbo_b"), w.plan.images.map { it.partition })
		assertEquals(listOf(dtbo), w.alsoWritten)
		v.confirmWrite()
		v.sync()
		assertEquals("uninstall", engine.operations.last())
		assertTrue("dtbo_b" in audit().first().target)
	}

	@Test fun `a write set that grew between confirmation and the write is shown again, not written`() {
		val engine = FakeEngine()
		val v = vm(engine)
		v.openMagisk()
		v.requestWrite(WriteOp.UNINSTALL)
		v.sync()
		engine.uninstallExtras = listOf(BootImage("dtbo_b", "/dev/block/by-name/dtbo_b", "_b"))
		v.confirmWrite()
		v.sync()
		val c = v.page() as Page.ConfirmWrite
		assertEquals(listOf("dtbo_b"), c.write.alsoWritten.map { it.partition })
		assertTrue(engine.operations.none { it == "uninstall" })
		assertNotNull(v.state.value.message)
		assertFalse(c.busy)
	}

	@Test fun `an install to the other slot says whether the slot was activated and never offers a retry`() {
		val engine = FakeEngine().apply { inactiveSlotExit = WritePlan.EXIT_SLOT_NOT_ACTIVATED }
		val v = vm(engine)
		v.openMagisk()
		v.requestWrite(WriteOp.INACTIVE_SLOT)
		v.confirmWrite()
		v.sync()
		val c = v.page() as Page.Console
		assertEquals(WritePlan.EXIT_SLOT_NOT_ACTIVATED, c.exitCode)
		assertEquals("Image written, slot not activated", c.result)
		assertFalse(c.canReboot || c.canSoftReboot)
		assertEquals(1, engine.operations.count { it == "install:INACTIVE_SLOT" })
		v.back()
		v.openMagisk()
		v.requestWrite(WriteOp.INACTIVE_SLOT)
		engine.inactiveSlotExit = 0
		v.confirmWrite()
		v.sync()
		assertEquals("Image written and slot activated", (v.page() as Page.Console).result)
	}

	@Test fun `the downloaded file is discarded when its page is left, not while a run uses it`() {
		val engine = FakeEngine(lineDelayMs = 100)
		val v = vm(engine)
		v.openMagisk()
		v.requestWrite(WriteOp.DIRECT)
		v.confirmWrite()
		val deadline = System.currentTimeMillis() + 5_000
		while (v.page() !is Page.Console && System.currentTimeMillis() < deadline) Thread.sleep(5)
		v.back()
		assertTrue(updates.discarded.isEmpty())
		v.sync()
		v.back()
		v.sync()
		assertEquals(listOf("/cache/${releaseOf(magiskEntry, "31.2").asset.name}"), updates.discarded)
	}

	@Test fun `choosing another release discards the one it replaces`() {
		val v = vm()
		val p = v.openMagisk()
		v.chooseRelease(p.candidates[1])
		v.sync()
		assertEquals(1, updates.discarded.size)
		assertTrue(updates.discarded[0].endsWith(releaseOf(magiskEntry, "31.2").asset.name))
	}

	@Test fun `an operation the engine lacks cannot reach the confirm screen`() {
		val engine = FakeEngine(capabilities = Capability.entries.toSet() - Capability.INSTALL_DIRECT - Capability.UNINSTALL)
		val v = vm(engine)
		v.openMagisk()
		v.requestWrite(WriteOp.DIRECT)
		v.requestWrite(WriteOp.UNINSTALL)
		assertTrue(v.page() is Page.Package)
		v.requestWrite(WriteOp.RESTORE)
		assertTrue(v.page() is Page.ConfirmWrite)
	}

	@Test fun `a device without a second slot has no other-slot install`() {
		val engine = FakeEngine().apply { bootTargetValue = FakeData.bootTarget.copy(inactive = null) }
		val v = vm(engine)
		v.openMagisk()
		v.requestWrite(WriteOp.INACTIVE_SLOT)
		assertTrue(v.page() is Page.Package)
	}

	@Test fun `back is ignored while a flow runs`() {
		val engine = FakeEngine(lineDelayMs = 150)
		val v = vm(engine)
		v.openMagisk()
		v.requestWrite(WriteOp.DIRECT)
		v.confirmWrite()
		val deadline = System.currentTimeMillis() + 5_000
		while (v.page() !is Page.Console && System.currentTimeMillis() < deadline) Thread.sleep(5)
		assertTrue((v.page() as Page.Console).running)
		v.back()
		assertTrue(v.page() is Page.Console)
		v.confirmWrite()
		v.sync()
		assertEquals(listOf("install:DIRECT"), engine.operations)
		v.back()
		assertEquals(Page.Overview, v.page())
	}

	// ---- flows that do not write a partition ----

	@Test fun `patching an image runs on the picked file and needs no confirm screen`() {
		val engine = FakeEngine()
		val exporter = FakeExporter(tmp.newFolder("staging"))
		val v = vm(engine, pickImage = { "/sdcard/Download/init_boot.img" }, exporter = exporter)
		v.openMagisk()
		v.patchImage()
		v.sync()
		assertEquals(listOf("install:PATCH_FILE"), engine.operations)
		assertFalse((v.page() as Page.Console).canSoftReboot)
	}

	@Test fun `a patched image goes to a new private file, is exported by the app and then removed`() {
		val exporter = FakeExporter(tmp.newFolder("staging"))
		val v = vm(pickImage = { "/sdcard/Download/init_boot.img" }, exporter = exporter)
		v.openMagisk()
		v.patchImage()
		v.sync()
		val export = exporter.exports.single()
		assertTrue(export.path.startsWith(exporter.stagingDir.path + "/"))
		assertEquals(16, export.bytes)
		assertTrue(export.name.startsWith("magisk_patched-31.2_") && export.name.endsWith(".img"))
		assertTrue("the private file is removed once handed over", exporter.stagingDir.listFiles()!!.isEmpty())
		val console = v.page() as Page.Console
		assertEquals(0, console.exitCode)
		assertTrue(console.lines.last().contains("Saved as ${export.name} in Downloads"))
	}

	@Test fun `a patched image that could not be saved is a failure and is still removed`() {
		val exporter = FakeExporter(tmp.newFolder("staging"), place = null)
		val v = vm(pickImage = { "/sdcard/Download/init_boot.img" }, exporter = exporter)
		v.openMagisk()
		v.patchImage()
		v.sync()
		assertEquals(1, (v.page() as Page.Console).exitCode)
		assertTrue(exporter.stagingDir.listFiles()!!.isEmpty())
		assertFalse(audit().last().ok)
	}

	@Test fun `without a way to save, patching is refused before anything is picked or run`() {
		val engine = FakeEngine()
		var picked = false
		val v = vm(engine, pickImage = { picked = true; "/x.img" })
		v.openMagisk()
		v.patchImage()
		v.sync()
		assertFalse(picked)
		assertTrue(engine.operations.isEmpty())
		assertNotNull(v.state.value.message)
	}

	@Test fun `cancelling the file picker does nothing`() {
		val engine = FakeEngine()
		val v = vm(engine, exporter = FakeExporter(tmp.newFolder("staging")))
		v.openMagisk()
		v.patchImage()
		v.sync()
		assertTrue(engine.operations.isEmpty())
		assertTrue(v.page() is Page.Package)
	}

	@Test fun `fix environment is a plain console`() {
		val engine = FakeEngine()
		val v = vm(engine)
		v.openMagisk()
		v.fixEnvironment()
		v.sync()
		assertEquals(listOf("fixEnvironment"), engine.operations)
		assertTrue(v.page() is Page.Console)
	}

	// ---- Vector ----

	@Test fun `a framework update downloads the zip, installs it through the engine and offers reboots`() {
		val feeds = mapOf("magisk" to newerMagisk, "vector" to fresh(releaseOf(vectorEntry, "2.3"), releaseOf(vectorEntry, "2.2")))
		val src = FakeUpdates(feeds = feeds, verification = Verification("cd".repeat(32), signerPinned = false, digestChecked = true))
		val engine = FakeEngine()
		val v = vm(engine, src)
		assertTrue(v.card("vector").updateAvailable)
		v.openPackage("vector", update = true)
		v.sync()
		val p = v.page() as Page.Package
		assertEquals("cd".repeat(32), (p.download as DownloadState.Ready).verification.sha256)
		v.installUpdate()
		v.sync()
		assertEquals(listOf("installModule:/cache/Vector-v2.3-Release.zip"), engine.operations)
		val console = v.page() as Page.Console
		assertTrue(console.canReboot && console.canSoftReboot)
		v.reboot(soft = true)
		v.sync()
		assertEquals("reboot:SOFT", engine.operations.last())
		assertTrue(audit().any { it.action == "reboot" })
	}

	@Test fun `an unverified framework file is not installed until the user accepts its SHA-256`() {
		val feeds = mapOf("magisk" to newerMagisk, "vector" to fresh(releaseOf(vectorEntry, "2.3")))
		val src = FakeUpdates(feeds = feeds, verification = Verification("cd".repeat(32), signerPinned = false, digestChecked = false))
		val engine = FakeEngine()
		val v = vm(engine, src)
		v.openPackage("vector", update = true)
		v.sync()
		v.installUpdate()
		v.sync()
		assertTrue(engine.operations.isEmpty())
		assertTrue(v.state.value.message!!.contains("SHA-256"))
		v.acceptUnverified()
		v.installUpdate()
		v.sync()
		assertEquals(listOf("installModule:/cache/Vector-v2.3-Release.zip"), engine.operations)
	}

	@Test fun `a framework update is not offered when the engine cannot install modules`() {
		val engine = FakeEngine(capabilities = Capability.entries.toSet() - Capability.MODULE_INSTALL)
		val src = FakeUpdates(feeds = mapOf("magisk" to newerMagisk, "vector" to fresh(releaseOf(vectorEntry, "2.3"))))
		val v = vm(engine, src)
		assertFalse(v.card("vector").canUpdate)
		v.openPackage("vector", update = true)
		v.sync()
		v.installUpdate()
		assertTrue(engine.operations.isEmpty())
	}

	@Test fun `framework health shows SELinux and the dex wrapper on the Vector card only`() {
		val v = vm(health = { FrameworkHealth(SelinuxMode.ENFORCING, wrapperMounted = true, inliningDisabled = false) })
		val texts = v.card("vector").facts.map { it.text }
		assertTrue("SELinux enforcing" in texts && "Dex wrapper on" in texts)
		assertTrue(v.card("vector").health!!.issues().isEmpty())
		assertNull(v.card("magisk").health)
		assertTrue(v.card("magisk").facts.none { "SELinux" in it.text })
	}

	@Test fun `a broken wrapper is a severe issue on the card and permissive SELinux a caution`() {
		val v = vm(health = { FrameworkHealth(SelinuxMode.PERMISSIVE, wrapperMounted = false, inliningDisabled = false) })
		val issues = v.card("vector").health!!.issues()
		assertEquals(listOf(true, false), issues.map { it.severe })
		assertTrue(v.card("vector").facts.any { it.text == "Dex wrapper off" && it.kind == net.nateshome.rootmanager.ui.components.StatusKind.Bad })
	}

	@Test fun `without a health reader the framework card has no health rows`() {
		val c = vm().card("vector")
		assertNull(c.health)
		assertTrue(c.facts.none { "SELinux" in it.text || "wrapper" in it.text })
	}

	@Test fun `there is no way to update everything at once`() {
		val names = EnginesViewModel::class.java.declaredMethods.map { it.name.lowercase() }
		assertTrue(names.none { Regex("(update|install|write)all").containsMatchIn(it) })
	}
}
