package net.nateshome.rootmanager.core.shell

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeShellTest {
    private val shell = FakeShell(mapOf("magisk -v" to Fixtures.text("magisk_version.txt")))

    @Test fun replaysExactCommandAndRecordsIt() = runBlocking {
        val r = shell.run("magisk -v")
        assertTrue(r.isSuccess)
        assertEquals("magisk -v: 31.1:MAGISK:R", r.stdout.first())
        assertEquals(4, r.stdout.size)
        assertEquals(listOf("magisk -v"), shell.commands)
    }

    @Test fun unknownCommandFailsWith127AndIsListedAsUnmatched() = runBlocking {
        val r = shell.run("magisk -V ")  // trailing space: not an exact match
        assertEquals(127, r.exitCode)
        assertTrue(r.err.contains("magisk -V "))
        assertEquals(listOf("magisk -V "), shell.unmatched)
    }

    @Test fun replyCanCarryExitCodeAndStderr() = runBlocking {
        shell.reply("bad", "", exitCode = 3, stderr = "boom")
        val r = shell.run("bad")
        assertEquals(3, r.exitCode)
        assertFalse(r.isSuccess)
        assertEquals("boom", r.err)
    }

    @Test fun commandsKeepOrder() = runBlocking {
        shell.run("b"); shell.run("magisk -v"); shell.run("a")
        assertEquals(listOf("b", "magisk -v", "a"), shell.commands)
        shell.clearCommands()
        assertTrue(shell.commands.isEmpty())
    }

    @Test fun streamEmitsLinesThenExactlyOneExit() = runBlocking {
        shell.reply("x", "one\ntwo\n", exitCode = 2, stderr = "e1")
        val events = shell.stream("x").toList()
        assertEquals(
            listOf(ShellEvent.Line("one"), ShellEvent.Line("two"), ShellEvent.Line("e1", true), ShellEvent.Exit(2)),
            events,
        )
        assertEquals(1, shell.commands.count { it == "x" })
    }

    @Test fun rootAvailabilityIsConfigurable() = runBlocking {
        assertTrue(shell.isRootAvailable())
        shell.rootAvailable = false
        assertFalse(shell.isRootAvailable())
    }
}
