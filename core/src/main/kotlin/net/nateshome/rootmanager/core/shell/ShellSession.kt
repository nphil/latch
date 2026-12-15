package net.nateshome.rootmanager.core.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * One root shell process. It runs one command at a time, in order: a command that never ends
 * holds up every command queued behind it.
 */
internal interface ShellSession : AutoCloseable {
    val isRoot: Boolean

    /** False once the shell process has ended. A dead session runs nothing: [execute] returns [NOT_RUN]. */
    val isAlive: Boolean

    /**
     * Blocks until [command] has ended, handing each output line to [onLine] as it arrives
     * (from more than one thread). Returns the exit code, or [NOT_RUN] when the shell is gone.
     */
    fun execute(command: String, onLine: (text: String, isError: Boolean) -> Unit): Int

    /** Ends the shell process. An [execute] in progress returns at once. Safe to call twice. */
    override fun close()

    companion object {
        const val NOT_RUN = -1
    }
}

/**
 * [RootShell] over root shell sessions. [run] goes to the one [shared] session. [stream] gets a
 * session of its own from [open], closed when the command ends or the collector goes away, so
 * a long or endless command (a log tail) can never hold up [run].
 *
 * Closing a session does not stop what it is running: the shell and its children live on in
 * their own process group. A stream cancelled mid-command therefore also kills that group,
 * through the shared session, so no `tail -F` outlives its collector. [guard] turns the command
 * into one that also ends when the app process dies (see [StreamWatchdog]).
 */
internal class SessionShell(
    private val shared: () -> ShellSession,
    private val open: () -> ShellSession,
    private val guard: (command: String) -> String,
    /** How [run] keeps a command from changing the shared shell; see [Subshell]. */
    private val isolate: (command: String) -> String = Subshell::wrap,
) : RootShell {
    /** Cleanup after a cancelled stream runs here: the collector's thread may be the main one. */
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun isRootAvailable(): Boolean = withContext(Dispatchers.IO) { shared().isRoot }

    override suspend fun run(command: String): ShellResult = withContext(Dispatchers.IO) {
        val isolated = isolate(command)
        // A shared shell that died since its last use is replaced before the command goes to it; one
        // that turns out gone (not run at all, so nothing happened yet) is replaced once and asked again.
        val first = shared().let { if (it.isAlive) it else shared() }
        val r = execute(first, isolated)
        if (r.exitCode == ShellSession.NOT_RUN) execute(shared(), isolated) else r
    }

    private fun execute(session: ShellSession, command: String): ShellResult {
        val out = ArrayList<String>()
        val err = ArrayList<String>()
        // One list per stream: each is written by a single reader thread and read after execute returns.
        val code = session.execute(command) { text, isError -> (if (isError) err else out).add(text) }
        return ShellResult(code, out, err)
    }

    override fun stream(command: String): Flow<ShellEvent> = callbackFlow {
        val lease = Lease()
        launch(Dispatchers.IO) {
            val code = try {
                val session = open()
                // Known before the command starts, so a cancel at any moment can still find it.
                if (!lease.attach(session, session.processId())) return@launch
                session.execute(guard(command)) { text, isError -> trySend(ShellEvent.Line(text, isError)) }
            } catch (e: Exception) {
                trySend(ShellEvent.Line(e.message ?: "Could not open a root shell", isError = true))
                ShellSession.NOT_RUN
            } finally {
                lease.release()
            }
            trySend(ShellEvent.Exit(code))
            channel.close()
        }
        awaitClose {
            cleanup.launch {
                val group = lease.abandon()
                if (group != Lease.NONE) killGroup(group)
            }
        }
    }.buffer(Channel.UNLIMITED) // trySend on a full buffer would drop lines

    /** Best effort: a shell that cannot be reached leaves the process to die with its next write. */
    private fun killGroup(pid: Int) {
        try {
            shared().execute(killCommand(pid)) { _, _ -> }
        } catch (_: Exception) {
        }
    }

    /**
     * Root's `su` makes the shell a session leader, so its pid is also its process group: `-pid`
     * reaches the shell and everything it started. [pid] is above 1 ([processId]); `-1` would hit every process.
     */
    private fun killCommand(pid: Int) = "kill -s TERM -- -$pid $pid 2>/dev/null"
}

/** The shell's own pid, or [Lease.NONE] when the shell does not say. */
internal fun ShellSession.processId(): Int {
    val lines = ArrayList<String>()
    val code = execute("echo \$\$") { text, isError -> if (!isError) lines.add(text) }
    if (code == ShellSession.NOT_RUN) throw IOException("The root shell closed before it started")
    return lines.singleOrNull()?.trim()?.toIntOrNull()?.takeIf { it > 1 } ?: Lease.NONE
}

/**
 * Holds a stream's session so the collector's cancellation can close it, even before it exists,
 * and says which process group is still running when that happens.
 */
internal class Lease {
    private var session: ShellSession? = null
    private var pid = NONE
    private var closed = false

    /** False when the collector went away first: [s] is closed on the spot and never runs anything. */
    @Synchronized
    fun attach(s: ShellSession, pid: Int): Boolean {
        if (closed) {
            s.close()
            return false
        }
        session = s
        this.pid = pid
        return true
    }

    /** The command ended by itself: closes the shell. Nothing is left to kill. */
    @Synchronized
    fun release() {
        closed = true
        session?.close()
    }

    /** The collector went away: closes the shell. Returns the process group left running, or [NONE]. */
    @Synchronized
    fun abandon(): Int {
        val running = if (closed) NONE else pid
        closed = true
        session?.close()
        return running
    }

    companion object {
        const val NONE = 0
    }
}

/**
 * The root shell behind [SessionShell.run] is one process that lives as long as the app and gets
 * command after command. A command that runs in that shell itself can end it (`exit`), cripple it
 * (`set -e`, `exec`) or leave things behind (`cd`, variables, traps). Inside parentheses it runs
 * in a subshell instead: `exit` leaves only the subshell, the exit code of the last command comes
 * through as before, and the output goes to the same two streams. The command sits on its own
 * lines so a trailing `#` comment cannot swallow the closing parenthesis, and its input is empty so
 * a command that reads standard input cannot eat the shell's own end-of-command marker.
 */
internal object Subshell {
    fun wrap(command: String): String = "(\n$command\n) </dev/null"
}
