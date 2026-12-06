package net.nateshome.rootmanager.core.shell

import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor

/** [RootShell] on libsu's shared root shell. */
class LibsuShell : RootShell {
    override suspend fun isRootAvailable(): Boolean = withContext(Dispatchers.IO) {
        Shell.getShell().isRoot
    }

    override suspend fun run(command: String): ShellResult = withContext(Dispatchers.IO) {
        val r = Shell.cmd(command).exec()
        ShellResult(r.code, r.out.toList(), r.err.toList())
    }

    override fun stream(command: String): Flow<ShellEvent> = callbackFlow {
        val direct = Executor { it.run() }
        val out = object : CallbackList<String>(direct) {
            override fun onAddElement(e: String) {
                trySend(ShellEvent.Line(e))
            }
        }
        val err = object : CallbackList<String>(direct) {
            override fun onAddElement(e: String) {
                trySend(ShellEvent.Line(e, isError = true))
            }
        }
        Shell.cmd(command).to(out, err).submit(direct) { result ->
            trySend(ShellEvent.Exit(result.code))
            close()
        }
        awaitClose()
    }
}
