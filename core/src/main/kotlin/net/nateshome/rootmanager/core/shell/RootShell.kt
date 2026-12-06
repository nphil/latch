package net.nateshome.rootmanager.core.shell

import kotlinx.coroutines.flow.Flow

/** Finished command. */
data class ShellResult(
    val exitCode: Int,
    val stdout: List<String>,
    val stderr: List<String> = emptyList(),
) {
    val isSuccess: Boolean get() = exitCode == 0
    val out: String get() = stdout.joinToString("\n")
    val err: String get() = stderr.joinToString("\n")
}

/** One step of a streamed command: output lines as they arrive, then exactly one [Exit]. */
sealed interface ShellEvent {
    data class Line(val text: String, val isError: Boolean = false) : ShellEvent
    data class Exit(val code: Int) : ShellEvent
}

/**
 * The only way core and adapters run root commands. Build every command with
 * [Quote]; never splice raw input into a command string.
 */
interface RootShell {
    /** True when a root shell can be obtained (may prompt once). */
    suspend fun isRootAvailable(): Boolean

    /** Runs [command] to completion. */
    suspend fun run(command: String): ShellResult

    /** Runs [command] and emits its output live (consoles). Ends with [ShellEvent.Exit]. */
    fun stream(command: String): Flow<ShellEvent>
}
