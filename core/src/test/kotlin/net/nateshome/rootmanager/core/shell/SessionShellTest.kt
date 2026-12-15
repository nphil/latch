package net.nateshome.rootmanager.core.shell

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock

/**
 * Pins how the real shell behaves where it differs from [FakeShell]: libsu's root shell runs one
 * command at a time, so a command that never ends (`tail -F`) starves everything queued behind
 * it. Every screen sat on "Loading" because the refused-attempts tail was run on that shell.
 */
class SessionShellTest {
    /**
     * A shell process like libsu's: commands run strictly one after another. It answers `echo $$`
     * with [pidText] and keeps every command it was given, as the shared shell gets the kills.
     */
    private class FakeSession(val pidText: String = nextPid()) : ShellSession {
        private val serial = ReentrantLock()
        private val shut = CountDownLatch(1)
        val commands = CopyOnWriteArrayList<String>()

        @Volatile
        var closed = false
        override val isRoot = true
        override val isAlive get() = !closed

        override fun execute(command: String, onLine: (String, Boolean) -> Unit): Int {
            serial.lockInterruptibly() // waits while an earlier command is still running
            try {
                if (closed) return ShellSession.NOT_RUN
                commands += command
                return when (command) {
                    PID_PROBE -> {
                        onLine(pidText, false)
                        0
                    }
                    ENDLESS -> {
                        onLine("first", false)
                        shut.await() // ends only when the shell is closed
                        ShellSession.NOT_RUN
                    }
                    FAIL -> {
                        onLine("boom", true)
                        3
                    }
                    FLOOD -> {
                        repeat(FLOOD_LINES) { onLine("line $it", false) }
                        0
                    }
                    else -> {
                        if (!command.startsWith("kill ")) onLine(command.removePrefix("echo "), false)
                        0
                    }
                }
            } finally {
                serial.unlock()
            }
        }

        override fun close() {
            closed = true
            shut.countDown()
        }
    }

    private val shared = FakeSession()
    private val opened = CopyOnWriteArrayList<FakeSession>()
    private val shell = SessionShell(shared = { shared }, open = { FakeSession().also(opened::add) }, guard = { it }, isolate = { it })

    private fun closeAll() {
        shared.close()
        opened.forEach { it.close() }
    }

    private suspend fun eventually(check: () -> Boolean) {
        withTimeout(5_000) { while (!check()) delay(10) }
    }

    private fun kills() = shared.commands.filter { it.startsWith("kill ") }

    @Test(timeout = 30_000)
    fun endlessStreamDoesNotHoldUpRun() {
        runBlocking {
            val first = CompletableDeferred<ShellEvent>()
            val collector = launch(Dispatchers.Default) { shell.stream(ENDLESS).collect { first.complete(it) } }
            try {
                assertEquals(ShellEvent.Line("first"), withTimeout(5_000) { first.await() })
                val run = async { shell.run("echo hi") }
                val result = withTimeoutOrNull(5_000) { run.await() }
                assertEquals("run was held up behind the endless stream", listOf("hi"), result?.stdout)
            } finally {
                closeAll()
                collector.cancelAndJoin()
            }
        }
    }

    @Test(timeout = 30_000)
    fun cancellingTheCollectorClosesTheStreamsShell() {
        runBlocking {
            val first = CompletableDeferred<ShellEvent>()
            val collector = launch(Dispatchers.Default) { shell.stream(ENDLESS).collect { first.complete(it) } }
            try {
                withTimeout(5_000) { first.await() }
                collector.cancelAndJoin()
                eventually { opened.single().closed }
                assertFalse("the shared shell must stay open", shared.closed)
            } finally {
                closeAll()
            }
        }
    }

    @Test(timeout = 30_000)
    fun cancellingTheCollectorKillsTheProcessGroupItLeftRunning() {
        runBlocking {
            val first = CompletableDeferred<ShellEvent>()
            val collector = launch(Dispatchers.Default) { shell.stream(ENDLESS).collect { first.complete(it) } }
            try {
                withTimeout(5_000) { first.await() }
                val pid = opened.single().pidText
                collector.cancelAndJoin()
                eventually { kills().isNotEmpty() }
                // `-pid` is the whole group of the stream's shell; its own pid comes second.
                assertEquals(listOf("kill -s TERM -- -$pid $pid 2>/dev/null"), kills())
            } finally {
                closeAll()
            }
        }
    }

    @Test
    fun aStreamThatEndedByItselfLeavesNothingToKill() {
        val lease = Lease()
        val session = FakeSession()
        assertTrue(lease.attach(session, 4242))
        lease.release()
        assertEquals(Lease.NONE, lease.abandon())
        assertTrue(session.closed)
    }

    @Test
    fun aCancelledStreamHandsBackTheGroupToKillOnce() {
        val lease = Lease()
        val session = FakeSession()
        assertTrue(lease.attach(session, 4242))
        assertEquals(4242, lease.abandon())
        assertTrue(session.closed)
        assertEquals(Lease.NONE, lease.abandon())
    }

    @Test
    fun aShellThatOpensAfterTheCollectorWentAwayIsClosedAtOnce() {
        val lease = Lease()
        assertEquals(Lease.NONE, lease.abandon())
        val late = FakeSession()
        assertFalse(lease.attach(late, 4242))
        assertTrue(late.closed)
        assertTrue("nothing may run in it", late.commands.isEmpty())
    }

    @Test
    fun onlyARealProcessIdIsEverKilled() {
        // `kill -- -1` would signal every process on the device; 0 and junk mean the shell did not say.
        for (text in listOf("1", "0", "-1", "-4242", "abc", "", "12 34")) {
            assertEquals(text, Lease.NONE, FakeSession(text).processId())
        }
        assertEquals(4242, FakeSession("4242").processId())
        assertEquals(4242, FakeSession(" 4242 ").processId())
    }

    @Test(timeout = 30_000)
    fun aStreamThatEndsByItselfIsNotKilled() = runBlocking<Unit> {
        assertEquals(listOf(ShellEvent.Line("a b"), ShellEvent.Exit(0)), shell.stream("echo a b").toList())
        delay(200) // the cleanup after the flow ends runs on its own thread
        assertEquals(emptyList<String>(), kills())
    }

    @Test(timeout = 30_000)
    fun streamEmitsLinesThenOneExitAndClosesItsShell() = runBlocking<Unit> {
        assertEquals(listOf(ShellEvent.Line("a b"), ShellEvent.Exit(0)), shell.stream("echo a b").toList())
        assertEquals(listOf(ShellEvent.Line("boom", isError = true), ShellEvent.Exit(3)), shell.stream(FAIL).toList())
        assertEquals(2, opened.size)
        assertTrue(opened.all { it.closed })
    }

    @Test(timeout = 30_000)
    fun streamKeepsEveryLineForASlowCollector() = runBlocking<Unit> {
        var slow = true
        val events = ArrayList<ShellEvent>()
        shell.stream(FLOOD).collect {
            if (slow) {
                slow = false
                delay(200)
            }
            events += it
        }
        assertEquals(FLOOD_LINES + 1, events.size)
        assertEquals(ShellEvent.Line("line ${FLOOD_LINES - 1}"), events[FLOOD_LINES - 1])
        assertEquals(ShellEvent.Exit(0), events.last())
    }

    @Test(timeout = 30_000)
    fun streamWhenRootIsRefusedReportsItAndExits() = runBlocking<Unit> {
        val refused = SessionShell(shared = { shared }, open = { throw IOException("Root access was refused") }, guard = { it }, isolate = { it })
        assertEquals(
            listOf(ShellEvent.Line("Root access was refused", isError = true), ShellEvent.Exit(ShellSession.NOT_RUN)),
            refused.stream("echo hi").toList(),
        )
    }

    @Test(timeout = 30_000)
    fun runKeepsStderrApartFromStdout() = runBlocking<Unit> {
        val r = shell.run(FAIL)
        assertEquals(ShellResult(3, emptyList(), listOf("boom")), r)
    }

    private companion object {
        const val PID_PROBE = "echo \$\$"
        const val ENDLESS = "tail -n 0 -F /cache/magisk.log"
        const val FAIL = "fail"
        const val FLOOD = "flood"
        const val FLOOD_LINES = 5_000
        private val pids = AtomicInteger(4000)

        fun nextPid() = pids.incrementAndGet().toString()
    }
}
