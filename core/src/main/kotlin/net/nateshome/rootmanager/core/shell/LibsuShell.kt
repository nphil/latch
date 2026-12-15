package net.nateshome.rootmanager.core.shell

import android.os.Process
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.NoShellException
import com.topjohnwu.superuser.Shell
import java.io.IOException
import java.util.concurrent.Executor

/**
 * [RootShell] on libsu. Commands from [run] share libsu's one root shell, which runs them one
 * after another; each [stream] gets a root shell of its own (see [SessionShell]) and ends with this app's process.
 */
class LibsuShell : RootShell by SessionShell(
    shared = { LibsuSession(Shell.getShell()) },
    open = ::openOwnShell,
    guard = { StreamWatchdog.wrap(it, Process.myPid()) },
)

/** Not libsu's main shell. No fallback to `sh`: a refused root grant fails instead of running unprivileged. */
private fun openOwnShell(): ShellSession {
    val shell = try {
        Shell.Builder.create().setCommands("su").build()
    } catch (e: NoShellException) {
        throw IOException("Root access is not available", e)
    }
    if (!shell.isRoot) {
        shell.close()
        throw IOException("Root access was refused")
    }
    return LibsuSession(shell)
}

/** A libsu [Shell] as a [ShellSession]. */
internal class LibsuSession(private val shell: Shell) : ShellSession {
    override val isRoot: Boolean get() = shell.isRoot

    override val isAlive: Boolean get() = shell.isAlive

    override fun execute(command: String, onLine: (text: String, isError: Boolean) -> Unit): Int {
        // Lines are handed over on libsu's reader threads (the default callback thread is the UI one).
        val direct = Executor { it.run() }
        val out = lines(direct) { onLine(it, false) }
        val err = lines(direct) { onLine(it, true) }
        // Without a stderr list libsu throws stderr away.
        return shell.newJob().add(command).to(out, err).exec().code
    }

    override fun close() = shell.close()

    private fun lines(executor: Executor, onLine: (String) -> Unit) = object : CallbackList<String>(executor) {
        override fun onAddElement(e: String) = onLine(e)
    }
}
