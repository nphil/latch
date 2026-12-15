package net.nateshome.rootmanager.feature.engines

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.ui.components.Loadable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** One tap means: download once, install once, a clear result, and the update leaves the offer. */
class UpdateFlowTest {
	@get:Rule val tmp = TemporaryFolder()

	/** An engine whose module installs fail [failures] times first. */
	private class FlakyInstall(private val base: RootEngine, var failures: Int) : RootEngine by base {
		var installs = 0

		override fun installModule(zipPath: String): Flow<ShellEvent> {
			installs++
			return if (failures-- > 0) flowOf(ShellEvent.Line("No space left on device", isError = true), ShellEvent.Exit(1)) else base.installModule(zipPath)
		}
	}

	private val newerVector = FakeUpdates(
		feeds = mapOf("magisk" to fresh(releaseOf(magiskEntry, "31.1")), "vector" to fresh(releaseOf(vectorEntry, "2.3"), releaseOf(vectorEntry, "2.2")))
	)

	private fun vm(engine: RootEngine, updates: UpdateSource, pending: PendingInstalls): EnginesViewModel {
		val env = EnginesEnvironment(engine, FakeFramework(), catalog, updates, newAudit(tmp.root), pending = pending) { NOW }
		return EnginesViewModel(env, Inline).also { runBlocking { it.settle() } }
	}

	private fun EnginesViewModel.sync() = runBlocking { settle() }
	private fun EnginesViewModel.card(id: String) = (state.value.cards as Loadable.Ready).value.first { it.id == id }

	@Test fun `a failed install can be tried again without downloading again, and the file is kept until it works`() {
		val engine = FlakyInstall(FakeEngine(), failures = 1)
		val pending = PendingInstalls(null) { "boot-1" }
		val v = vm(engine, newerVector, pending)
		v.openPackage("vector", update = true)
		v.sync()
		v.installUpdate()
		v.sync()
		val failed = v.state.value.page as Page.Console
		assertEquals(1, failed.exitCode)
		assertTrue(failed.canRetry)
		assertNull(pending.versionFor("vector"))

		v.retry()
		v.sync()
		val done = v.state.value.page as Page.Console
		assertEquals(0, done.exitCode)
		assertFalse(done.canRetry)
		assertEquals(1, newerVector.downloads.size)
		assertEquals(2, engine.installs)
		assertTrue(newerVector.discarded.isEmpty())
		assertEquals("2.3", pending.versionFor("vector"))

		v.back()
		v.sync()
		assertEquals(1, newerVector.discarded.size)
		val card = v.card("vector")
		assertFalse(card.updateAvailable)
		assertEquals("2.3", card.pendingReboot)
		assertEquals("Reboot to apply", statusOf(card)?.second)
	}

	@Test fun `leaving a failed run keeps the downloaded file for the next try`() {
		val v = vm(FlakyInstall(FakeEngine(), failures = 1), newerVector, PendingInstalls(null) { "boot-1" })
		v.openPackage("vector", update = true)
		v.sync()
		v.installUpdate()
		v.sync()
		v.back()
		v.sync()
		assertTrue(newerVector.discarded.isEmpty())
	}

	@Test fun `an update that waits for a reboot is not offered again, a newer one is`() {
		val pending = PendingInstalls(null) { "boot-1" }
		pending.record("magisk", "31.2")
		val same = FakeUpdates(feeds = mapOf("magisk" to fresh(releaseOf(magiskEntry, "31.2"), releaseOf(magiskEntry, "31.1"))))
		val v = vm(FakeEngine(), same, pending)
		assertFalse(v.card("magisk").updateAvailable)
		assertEquals("31.2", v.card("magisk").pendingReboot)

		val newer = FakeUpdates(feeds = mapOf("magisk" to fresh(releaseOf(magiskEntry, "31.3"), releaseOf(magiskEntry, "31.2"))))
		assertTrue(vm(FakeEngine(), newer, pending).card("magisk").updateAvailable)
	}

	@Test fun `a recorded install is forgotten after a reboot and survives an app restart`() {
		val file = tmp.newFile("pending.txt")
		var boot = "boot-1"
		PendingInstalls(file) { boot }.record("vector", "2.3")
		assertEquals("2.3", PendingInstalls(file) { boot }.versionFor("vector"))
		boot = "boot-2"
		assertNull(PendingInstalls(file) { boot }.versionFor("vector"))
		assertEquals("", file.readText())
	}

	@Test fun `without a readable boot id nothing is recorded`() {
		val p = PendingInstalls(null) { "" }
		p.record("vector", "2.3")
		assertNull(p.versionFor("vector"))
	}
}
