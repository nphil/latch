package net.nateshome.rootmanager.core.xposed

import kotlinx.coroutines.flow.Flow
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.shell.ShellEvent

/**
 * An Xposed-compatible framework (Vector today). Calls return
 * `Outcome.Err(OpError.Unsupported)` for capabilities the adapter does not list.
 */
interface XposedFramework {
    /** Registry id, for example `vector`. */
    val id: String
    val displayName: String
    val capabilities: Set<FrameworkCapability>

    suspend fun status(): Outcome<FrameworkStatus>

    // MODULES
    suspend fun modules(): Outcome<List<XModule>>
    suspend fun setModulesEnabled(packages: List<String>, enabled: Boolean): Outcome<Unit>

    // SCOPE
    suspend fun scope(module: String): Outcome<List<ScopeEntry>>
    suspend fun addScope(module: String, entries: List<ScopeEntry>): Outcome<Unit>

    /** Replace the whole scope. */
    suspend fun setScope(module: String, entries: List<ScopeEntry>): Outcome<Unit>
    suspend fun removeScope(module: String, entries: List<ScopeEntry>): Outcome<Unit>

    // STATUS_NOTIFICATION, VERBOSE_LOG
    suspend fun config(key: ConfigKey): Outcome<Boolean>
    suspend fun setConfig(key: ConfigKey, value: Boolean): Outcome<Unit>

    // LOG_READ, LOG_FOLLOW, LOG_ROTATE (raw text lines, no JSON form)
    suspend fun readLog(kind: LogKind): Outcome<List<String>>
    fun followLog(kind: LogKind): Flow<ShellEvent>

    /** Starts a new log part. */
    suspend fun rotateLog(kind: LogKind): Outcome<Unit>

    // DB_BACKUP, DB_RESET: whole-database file copy
    suspend fun backupDatabase(path: String): Outcome<Unit>
    suspend fun restoreDatabase(path: String): Outcome<Unit>
    suspend fun resetDatabase(): Outcome<Unit>
}

fun XposedFramework.supports(capability: FrameworkCapability): Boolean = capability in capabilities

fun unsupported(capability: FrameworkCapability): Outcome.Err =
    Outcome.Err(OpError.Unsupported(capability.name.lowercase().replace('_', ' ')))

inline fun <T> XposedFramework.guarded(capability: FrameworkCapability, block: () -> Outcome<T>): Outcome<T> =
    if (capability in capabilities) block() else unsupported(capability)
