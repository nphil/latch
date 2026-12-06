package net.nateshome.rootmanager.core.shell

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Replays recorded output: an exact command string maps to its text. Every command issued is
 * recorded, including ones with no reply (those return exit 127, like a missing program).
 */
class FakeShell(
    replies: Map<String, String> = emptyMap(),
    var rootAvailable: Boolean = true,
) : RootShell {
    private val replies = HashMap(replies.mapValues { ShellResult(0, it.value.toLines()) })
    private val log = CopyOnWriteArrayList<String>()

    /** Commands in the order they were issued. */
    val commands: List<String> get() = log.toList()

    /** Commands that had no reply. */
    val unmatched: List<String> get() = log.filter { it !in replies }

    fun reply(command: String, stdout: String, exitCode: Int = 0, stderr: String = "") {
        replies[command] = ShellResult(exitCode, stdout.toLines(), stderr.toLines())
    }

    fun clearCommands() = log.clear()

    override suspend fun isRootAvailable(): Boolean = rootAvailable

    override suspend fun run(command: String): ShellResult {
        log += command
        return replies[command] ?: ShellResult(127, emptyList(), listOf("fake: no reply recorded for: $command"))
    }

    override fun stream(command: String): Flow<ShellEvent> = flow {
        val result = run(command)
        result.stdout.forEach { emit(ShellEvent.Line(it)) }
        result.stderr.forEach { emit(ShellEvent.Line(it, isError = true)) }
        emit(ShellEvent.Exit(result.exitCode))
    }

    private fun String.toLines(): List<String> =
        if (isEmpty()) emptyList() else removeSuffix("\n").split("\n")
}
