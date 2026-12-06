package net.nateshome.rootmanager.feature.engines

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.shell.FakeShell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameworkHealthTest {
	private fun parse(vararg lines: String) = ShellHealthProbe.parse(lines.toList())

	@Test fun `healthy device`() {
		val h = parse("selinux=Enforcing", "flags=", "wrapper=mounted")!!
		assertEquals(SelinuxMode.ENFORCING, h.selinux)
		assertTrue(h.wrapperMounted)
		assertFalse(h.wrapperBroken)
		assertTrue(h.issues().isEmpty())
	}

	@Test fun `no wrapper is only a problem when the inlining flag is not carrying the job`() {
		val flagged = parse("selinux=Enforcing", "flags=--inline-max-code-units=0", "wrapper=none")!!
		assertFalse(flagged.wrapperBroken)
		assertTrue(flagged.issues().isEmpty())
		val broken = parse("selinux=Enforcing", "flags=", "wrapper=none")!!
		assertTrue(broken.wrapperBroken)
		assertEquals(listOf(true), broken.issues().map { it.severe })
	}

	@Test fun `permissive and disabled SELinux are reported`() {
		assertEquals(listOf(false), parse("selinux=Permissive", "flags=", "wrapper=mounted")!!.issues().map { it.severe })
		assertEquals(listOf(true), parse("selinux=Disabled", "flags=", "wrapper=mounted")!!.issues().map { it.severe })
		assertEquals(SelinuxMode.UNKNOWN, parse("selinux=", "flags=", "wrapper=mounted")!!.selinux)
	}

	@Test fun `output without the wrapper line is not a reading`() {
		assertNull(parse("selinux=Enforcing", "flags="))
		assertNull(parse("sh: not found"))
	}

	@Test fun `the probe runs one read-only command and needs root`() = runBlocking {
		val shell = FakeShell()
		shell.reply(ShellHealthProbe.COMMAND, "selinux=Enforcing\nflags=\nwrapper=mounted\n")
		assertEquals(SelinuxMode.ENFORCING, ShellHealthProbe(shell).read()!!.selinux)
		assertEquals(listOf(ShellHealthProbe.COMMAND), shell.commands)
		val failing = FakeShell()
		failing.reply(ShellHealthProbe.COMMAND, "", exitCode = 1)
		assertNull(ShellHealthProbe(failing).read())
		assertNull(ShellHealthProbe(FakeShell()).read())
	}

	@Test fun `the command only reads`() {
		val c = ShellHealthProbe.COMMAND
		assertTrue(listOf("getenforce", "getprop", "/proc/1/mountinfo").all { it in c })
		assertTrue(listOf("setenforce", "setprop", "mount ", "rm ", "chmod").none { it in c })
	}
}
