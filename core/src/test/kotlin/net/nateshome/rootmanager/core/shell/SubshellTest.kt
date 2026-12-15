package net.nateshome.rootmanager.core.shell

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter

/**
 * The shared root shell is one long-lived process fed command after command, as libsu does: each
 * command is followed by a line that prints an end marker and the exit code. A bare `exit` in a
 * command ends that process. These tests use a real `sh` so they pin what [Subshell] really does.
 */
class SubshellTest {
    /** A long-lived `sh` that is fed commands the way libsu feeds its shell. Stderr is merged into stdout. */
    private class ProcessSession : ShellSession {
        private val process = ProcessBuilder("sh").redirectErrorStream(true).start()
        private val input = PrintWriter(process.outputStream, true)
        private val output = BufferedReader(InputStreamReader(process.inputStream))
        override val isRoot = true
        override val isAlive get() = process.isAlive

        override fun execute(command: String, onLine: (String, Boolean) -> Unit): Int {
            if (!process.isAlive) return ShellSession.NOT_RUN
            input.println(command)
            input.println("__RET=\$?;echo $END;echo \$__RET;unset __RET")
            input.flush()
            while (true) {
                val line = output.readLine() ?: return 1 // the shell ended under the command
                if (line == END) return output.readLine()?.trim()?.toIntOrNull() ?: 1
                onLine(line, false)
            }
        }

        override fun close() { process.destroy() }
    }

    private fun shell(sessions: () -> ShellSession) = SessionShell(shared = sessions, open = { ProcessSession() }, guard = { it })

    @Test fun anExitInACommandEndsOnlyThatCommand() = runBlocking {
        val session = ProcessSession()
        try {
            val shell = shell { session }
            val first = shell.run("echo before; exit 7")
            assertEquals(7, first.exitCode)
            assertEquals(listOf("before"), first.stdout)
            val second = shell.run("echo ok")
            assertEquals(0, second.exitCode)
            assertEquals(listOf("ok"), second.stdout)
            assertTrue(session.isAlive)
        } finally { session.close() }
    }

    @Test fun anExitOfZeroDoesNotLookLikeAFailure() = runBlocking {
        val session = ProcessSession()
        try {
            val shell = shell { session }
            assertEquals(0, shell.run("echo done\nexit 0").exitCode)
            assertEquals(listOf("still here"), shell.run("echo still here").stdout)
        } finally { session.close() }
    }

    @Test fun setEMustNotStickAndCdAndVariablesStayInside() = runBlocking {
        val session = ProcessSession()
        try {
            val shell = shell { session }
            shell.run("set -e; cd /; X=1; trap 'echo trapped' EXIT; false; echo not reached")
            val after = shell.run("echo \"[\$X]\"; false; echo continued; [ \"\$PWD\" = / ] && echo in-root || echo not-in-root")
            assertEquals(listOf("[]", "continued", "not-in-root"), after.stdout)
            assertFalse("the trap of an earlier command must not fire later", after.stdout.contains("trapped"))
        } finally { session.close() }
    }

    @Test fun theLastCommandsExitCodeComesThroughAndALoneCommentCannotSwallowTheEnd() = runBlocking {
        val session = ProcessSession()
        try {
            val shell = shell { session }
            assertEquals(3, shell.run("(exit 3) # a trailing comment").exitCode)
            assertEquals(0, shell.run("true").exitCode)
            assertEquals(5, shell.run("cat; exit 5").exitCode) // a command that reads input gets none, instead of eating the marker
        } finally { session.close() }
    }

    @Test fun aShellThatDiedIsReplacedAndTheCommandStillRuns() = runBlocking {
        val dead = ProcessSession().also { it.close(); Thread.sleep(200) }
        val fresh = ProcessSession()
        var asked = 0
        try {
            val shell = shell { if (asked++ == 0) dead else fresh }
            val r = shell.run("echo hello")
            assertEquals(0, r.exitCode)
            assertEquals(listOf("hello"), r.stdout)
        } finally { fresh.close() }
    }

    private companion object { const val END = "__END_OF_COMMAND__" }
}
