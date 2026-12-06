package net.nateshome.rootmanager.core.engine

import kotlinx.coroutines.flow.Flow
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.shell.ShellEvent

/** Why [RootEngine.updateGrant] wrote nothing: the stored row is not the one the caller read. */
const val GRANT_CHANGED = "This grant changed or was removed. Reload the list and try again."

/**
 * A root tool the app can drive (Magisk today). Adapters implement this over [net.nateshome.rootmanager.core.shell.RootShell].
 *
 * Every operation is guarded by [capabilities]: when one is missing the call returns
 * `Outcome.Err(OpError.Unsupported)` (see [guarded]) and the UI hides the control.
 * Methods returning [Flow] are consoles: lines, then one [ShellEvent.Exit].
 */
interface RootEngine {
    /** Registry id, for example `magisk`. */
    val id: String
    val displayName: String
    val capabilities: Set<Capability>

    suspend fun status(): Outcome<EngineStatus>

    // Grants (GRANTS)
    suspend fun grants(): Outcome<List<Grant>>

    /** Insert or replace the row for [Grant.uid]. */
    suspend fun setGrant(grant: Grant): Outcome<Unit>

    /**
     * Change the stored row of [expected] to [next] only if it still holds exactly the values of
     * [expected] (policy, expiry, logging, notification). Fails, writing nothing, when the row was
     * changed or deleted since [expected] was read, so a stale screen cannot bring back a revoked
     * grant or undo someone else's edit. [next] must keep [Grant.uid] and must not be [Policy.QUERY].
     */
    suspend fun updateGrant(expected: Grant, next: Grant): Outcome<Unit>

    /** Delete the row so the app must ask again. */
    suspend fun revokeGrant(uid: Int): Outcome<Unit>

    // Settings (SU_SETTINGS, ZYGISK); keys in [SettingKey], values are the engine's ints
    suspend fun settings(): Outcome<Map<String, Int>>
    suspend fun setSetting(key: String, value: Int): Outcome<Unit>

    // DenyList (DENYLIST)
    suspend fun denyList(): Outcome<List<DenyEntry>>
    suspend fun addDeny(entry: DenyEntry): Outcome<Unit>
    suspend fun removeDeny(entry: DenyEntry): Outcome<Unit>
    suspend fun setDenylistEnforced(enforced: Boolean): Outcome<Unit>

    // Modules (MODULES)
    suspend fun modules(): Outcome<List<Module>>
    suspend fun setModuleEnabled(id: String, enabled: Boolean): Outcome<Unit>

    /** Mark for removal (true) or undo (false). Takes effect at next boot. */
    suspend fun setModuleRemoved(id: String, removed: Boolean): Outcome<Unit>

    /** MODULE_ACTION: run the module's action script. */
    fun runAction(id: String): Flow<ShellEvent>

    /** MODULE_INSTALL: install a module zip at [zipPath] with the engine's installer. */
    fun installModule(zipPath: String): Flow<ShellEvent>

    /** SYSTEMLESS_HOSTS */
    suspend fun createSystemlessHosts(): Outcome<Unit>

    // Logs
    /** SU_LOG, newest first. */
    suspend fun suLog(): Outcome<List<SuLogEntry>>
    suspend fun clearSuLog(): Outcome<Unit>

    /** ENGINE_LOG, oldest first. */
    suspend fun engineLog(): Outcome<List<LogLine>>
    suspend fun clearEngineLog(): Outcome<Unit>

    /** REFUSED_ATTEMPTS: hot stream, one item per refused request. */
    fun refusedAttempts(): Flow<RefusedAttempt>

    /** Where refused requests are logged, or null when the engine has no such log (no REFUSED_ATTEMPTS). */
    val refusedLogSpec: RefusedLogSpec?

    // Engine install, repair, removal (official scripts only; boot image writes need hold-to-confirm)
    /** INSTALL_PATCH, INSTALL_DIRECT or INSTALL_INACTIVE_SLOT by [InstallOptions.method]. */
    fun install(options: InstallOptions): Flow<ShellEvent>

    /**
     * What the boot image flows would write, read from the device: partition and slot, stock backup
     * state and the install defaults. Reads only; needs any of the install, restore, uninstall or fix capabilities.
     */
    suspend fun bootTarget(): Outcome<BootTarget>

    /**
     * What [kind] would write, resolved with the verified [engineZip] and [recoveryMode] (the install
     * flag; the other kinds use the device's own). This is what the confirm screen must show. Reads only.
     * An error means the set of partitions cannot be established, and nothing may be written.
     */
    suspend fun planWrite(kind: WriteKind, engineZip: String, recoveryMode: Boolean): Outcome<WritePlan>

    /**
     * RESTORE_STOCK. [engineZip] is the official engine package the script runs from. [expected] is the
     * confirmed plan: the flow plans again first and writes nothing when it differs.
     */
    fun restoreStock(engineZip: String, expected: WritePlan): Flow<ShellEvent>

    /** UNINSTALL. [expected] as for [restoreStock]; it includes every partition the uninstaller may restore. */
    fun uninstall(engineZip: String, expected: WritePlan): Flow<ShellEvent>

    /** FIX_ENVIRONMENT */
    fun fixEnvironment(engineZip: String): Flow<ShellEvent>

    // Reboot (SYSTEM always; REBOOT_SOFT, REBOOT_SAFE_MODE by capability; no EDL by decision)
    suspend fun reboot(target: RebootTarget): Outcome<Unit>
}
