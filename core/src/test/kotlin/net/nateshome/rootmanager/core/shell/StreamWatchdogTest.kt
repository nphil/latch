package net.nateshome.rootmanager.core.shell

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs the wrapped command in a real POSIX shell: the wrapper must keep the command's output and
 * exit code, and must take the command down with the app that started it. Without that, every app
 * start left a `tail -F` running on the device for good.
 */
class StreamWatchdogTest {
    private val started = ArrayList<Process>()

    @After
    fun stopEverything() {
        started.forEach { it.destroyForcibly() }
    }

    private fun onPath(tool: String) = System.getenv("PATH").orEmpty().split(File.pathSeparator).any { File(it, tool).canExecute() }

    /** Starts `sh -c [script]` and returns it with the pid its first line reports. */
    private fun startReportingPid(script: String): Pair<Process, Int> {
        val p = ProcessBuilder("sh", "-c", "echo \$\$; $script").start().also(started::add)
        return p to p.inputStream.bufferedReader().readLine().trim().toInt()
    }

    @Test
    fun theOwnerPidMustBeARealProcess() {
        // The wrapper embeds the pid in a `kill -0` check: 0 and 1 mean "everything" or init.
        for (bad in listOf(1, 0, -1)) assertThrows(IllegalArgumentException::class.java) { StreamWatchdog.wrap("tail -F x", bad) }
        assertTrue("kill -0 4242 " in StreamWatchdog.wrap("tail -F x", 4242))
    }

    @Test(timeout = 30_000)
    fun outputAndExitCodeComeThroughWhileTheOwnerLives() {
        assumeTrue(onPath("sh"))
        val (_, owner) = startReportingPid("exec sleep 25")
        // The first line ends in a comment: it must not swallow the closing parenthesis.
        val script = StreamWatchdog.wrap("echo hi # note\nexit 3", owner) + "\necho rc=\$?"
        val p = ProcessBuilder("sh", "-c", script).redirectErrorStream(true).start().also(started::add)
        // The check loop must not hold the pipe open after the command ended, or this read waits for it.
        assertEquals(listOf("hi", "rc=3"), p.inputStream.bufferedReader().readLines())
        assertTrue(p.waitFor(10, TimeUnit.SECONDS))
    }

    @Test(timeout = 30_000)
    fun theCommandEndsWithItsShellWhenTheOwnerIsGone() {
        assumeTrue(onPath("sh") && onPath("setsid"))
        val (gone, owner) = startReportingPid("exit 0")
        assertTrue(gone.waitFor(10, TimeUnit.SECONDS))
        // `su` makes the shell a process group leader; setsid does the same here.
        val script = StreamWatchdog.wrap("echo started\nsleep 25\necho finished", owner)
        val p = ProcessBuilder("setsid", "sh", "-c", script).redirectErrorStream(true).start().also(started::add)
        // EOF on the pipe needs every holder of it gone, `sleep` included.
        val out = p.inputStream.bufferedReader().readText()
        assertTrue("the command outlived its owner", p.waitFor(10, TimeUnit.SECONDS))
        assertFalse(out, "finished" in out)
    }
}
