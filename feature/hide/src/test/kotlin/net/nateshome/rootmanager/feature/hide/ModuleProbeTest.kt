package net.nateshome.rootmanager.feature.hide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModuleProbeTest {
	@get:Rule val tmp = TemporaryFolder()
	private val catalog = HideCatalog.bundled()
	private fun device() = DeviceDir(tmp.newFolder())
	private fun probe(d: DeviceDir) = blocking { ModuleProbe(LocalSh(), d.root.path).probe(catalog) }
	private fun Probe.of(key: String) = modules.first { it.entry.key == key }

	@Test fun `nothing installed`() {
		val p = probe(device())
		assertEquals(listOf(ModuleStatus.NOT_INSTALLED, ModuleStatus.NOT_INSTALLED), p.modules.map { it.status })
		assertNull(p.hma)
	}

	@Test fun `HMA-OSS is active only when its service says it works`() {
		val d = device(); d.module("hma_oss_zygisk", "oss-177"); d.hma("{}", 1)
		val s = probe(d).of("hma")
		assertEquals(ModuleStatus.ACTIVE, s.status)
		assertEquals("oss-177", s.version)
		assertEquals("hma_oss_zygisk", s.moduleId)
	}

	@Test fun `a status file alone is enough, a fresh install has no config file yet`() {
		val d = device(); d.module("hma_oss_zygisk", "oss-177"); d.hma(null, 1)
		val p = probe(d)
		assertEquals(ModuleStatus.ACTIVE, p.of("hma").status)
		assertNotNull(p.hma)
		assertFalse(p.hma!!.hasConfig)
	}

	@Test fun `a config file is reported as such`() {
		val d = device(); d.module("hma_oss_zygisk", "oss-177"); d.hma("{}", 1)
		assertTrue(probe(d).hma!!.hasConfig)
	}

	@Test fun `no status and no config means installed with status not reported yet, never a reboot`() {
		val d = device(); d.module("hma_oss_zygisk", "oss-177")
		val s = probe(d).of("hma")
		assertEquals(ModuleStatus.INSTALLED, s.status)
		assertEquals("Status not reported yet", s.note)
		d.hma("{}", null)
		assertEquals(ModuleStatus.INSTALLED, probe(d).of("hma").status)
	}

	@Test fun `a pending install still needs a reboot even when an older status file says active`() {
		val d = device(); d.module("hma_oss_zygisk", "oss-175", pending = "oss-179"); d.hma(null, 1)
		assertEquals(ModuleStatus.NEEDS_REBOOT, probe(d).of("hma").status)
	}

	@Test fun `HMA-OSS problem modes are reported`() {
		val d = device(); d.module("hma_oss_zygisk", "oss-177"); d.hma("{}", 4)
		assertEquals(ModuleStatus.PROBLEM, probe(d).of("hma").status)
	}

	@Test fun `a pending install needs a reboot and its version counts as installed`() {
		val d = device(); d.module("hma_oss_zygisk", "oss-175", pending = "oss-179"); d.hma("{}", 1)
		val s = probe(d).of("hma")
		assertEquals(ModuleStatus.NEEDS_REBOOT, s.status)
		assertEquals("oss-179", s.version)
		val fresh = device(); fresh.pendingOnly("hma_oss_zygisk", "oss-179")
		val f = probe(fresh).of("hma")
		assertEquals(ModuleStatus.NEEDS_REBOOT, f.status)
		assertEquals("oss-179", f.version)
	}

	@Test fun `a disabled module is installed but not active, a module marked for removal needs a reboot`() {
		val d = device(); d.module("hma_oss_zygisk", "oss-177", "disable"); d.module("playintegrityfork", "v19", "remove")
		val p = probe(d)
		assertEquals(ModuleStatus.INSTALLED, p.of("hma").status)
		assertEquals(ModuleStatus.NEEDS_REBOOT, p.of("pif").status)
	}

	@Test fun `Play Integrity Fork is found under either id it has shipped with`() {
		val a = device(); a.module("playintegrityfix", "v19")
		assertEquals("playintegrityfix", probe(a).of("pif").moduleId)
		assertEquals(ModuleStatus.ACTIVE, probe(a).of("pif").status)
		val b = device(); b.module("playintegrityfork", "v19.1")
		assertEquals("playintegrityfork", probe(b).of("pif").moduleId)
	}

	@Test fun `two HMA-OSS data folders leave the config untrusted`() {
		val d = device(); d.module("hma_oss_zygisk", "oss-177"); d.hma("{}", 1, "hide_my_applist_aaaa"); d.hma("{}", 1, "hide_my_applist_bbbb")
		val p = probe(d)
		assertNull(p.hma)
		assertEquals(ModuleStatus.INSTALLED, p.of("hma").status)
	}

	@Test fun `the data folder is found by its random name`() {
		val d = device(); d.module("hma_oss_zygisk", "oss-177"); val dir = d.hma("{}", 1)
		assertNotNull(probe(d).hma)
		assertEquals(dir.path, probe(d).hma!!.dir)
	}
}
