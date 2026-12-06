package net.nateshome.rootmanager.core.fake

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flow
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.BootImage
import net.nateshome.rootmanager.core.engine.BootTarget
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.engine.GRANT_CHANGED
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.InstallOptions
import net.nateshome.rootmanager.core.engine.WriteKind
import net.nateshome.rootmanager.core.engine.WritePlan
import net.nateshome.rootmanager.core.engine.LogLine
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.RefusedAttempt
import net.nateshome.rootmanager.core.engine.RefusedLogSpec
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.engine.SuLogEntry
import net.nateshome.rootmanager.core.engine.guarded
import net.nateshome.rootmanager.core.engine.unsupported
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.ShellEvent

/**
 * In-memory [RootEngine] backed by [FakeData]. Used for previews, screenshots and tests.
 * Operations really change the state, so UI flows can be exercised.
 *
 * [capabilities] can be narrowed to show unsupported states. [lineDelayMs] slows consoles for
 * animated previews. [emitRefused] simulates a refused root request.
 */
class FakeEngine(
    override val capabilities: Set<Capability> = Capability.entries.toSet(),
    private val lineDelayMs: Long = 0,
    status: EngineStatus = FakeData.magiskStatus,
    modules: List<Module> = FakeData.modules,
    grants: List<Grant> = FakeData.grants,
    denyList: List<DenyEntry> = FakeData.denyList,
    settings: Map<String, Int> = FakeData.magiskSettings,
    suLog: List<SuLogEntry> = FakeData.suLog,
    engineLog: List<LogLine> = FakeData.engineLog,
    /** Partitions an uninstall restores besides the boot image (dtb, dtbo): shown on the confirm screen. */
    uninstallExtras: List<BootImage> = emptyList(),
) : RootEngine {
    override val id: String = "magisk"
    override val displayName: String = "Magisk"

    private val lock = Any()
    private var status = status
    private val modules = modules.toMutableList()
    private val grants = grants.toMutableList()
    private val denyList = denyList.toMutableList()
    private val settings = settings.toMutableMap()
    private var suLog = suLog
    private var engineLog = engineLog
    private val refused = MutableSharedFlow<RefusedAttempt>(extraBufferCapacity = 16)
    private val log = ArrayList<String>()

    /** Partitions an uninstall restores besides the boot image; tests can change it between plan and write. */
    @Volatile var uninstallExtras: List<BootImage> = uninstallExtras

    /** When set, every [planWrite] fails with this message. */
    @Volatile var planError: String? = null

    /** The exit code of a successful-looking install to the other slot (4 = image written, slot not activated). */
    @Volatile var inactiveSlotExit: Int = 0

    /** Every [planWrite] call, oldest first (`DIRECT:recovery=false`). */
    val plans: List<String> get() = synchronized(lock) { planLog.toList() }
    private val planLog = ArrayList<String>()

    /** Operations performed, oldest first, for test assertions (for example `reboot:SOFT`). */
    val operations: List<String> get() = synchronized(lock) { log.toList() }

    fun emitRefused(uid: Int, timeMillis: Long = FakeData.NOW_MILLIS) {
        refused.tryEmit(RefusedAttempt(uid, timeMillis))
    }

    private fun note(op: String) = synchronized(lock) { log += op }

    override suspend fun status(): Outcome<EngineStatus> = synchronized(lock) { Outcome.ok(status) }

    override suspend fun grants(): Outcome<List<Grant>> = guarded(Capability.GRANTS) {
        synchronized(lock) { Outcome.ok(grants.toList()) }
    }

    override suspend fun setGrant(grant: Grant): Outcome<Unit> = guarded(Capability.GRANTS) {
        if (grant.until != 0L && Capability.GRANT_EXPIRY !in capabilities) return unsupported(Capability.GRANT_EXPIRY)
        if (grant.isRestricted && Capability.GRANT_RESTRICT !in capabilities) return unsupported(Capability.GRANT_RESTRICT)
        synchronized(lock) {
            grants.removeAll { it.uid == grant.uid }
            grants += grant
            note("setGrant:${grant.uid}:${grant.policy}")
        }
        Outcome.unit
    }

    override suspend fun updateGrant(expected: Grant, next: Grant): Outcome<Unit> = guarded(Capability.GRANTS) {
        if (next.uid != expected.uid || next.policy == Policy.QUERY) return Outcome.err(OpError.InvalidInput("Invalid grant change"))
        if (next.until != 0L && Capability.GRANT_EXPIRY !in capabilities) return unsupported(Capability.GRANT_EXPIRY)
        if (next.isRestricted && Capability.GRANT_RESTRICT !in capabilities) return unsupported(Capability.GRANT_RESTRICT)
        synchronized(lock) {
            val index = grants.indexOfFirst { it.uid == expected.uid }
            val row = grants.getOrNull(index)
            if (row == null || !row.sameRow(expected)) return Outcome.err(OpError.Failed(GRANT_CHANGED))
            grants[index] = next
            note("updateGrant:${next.uid}:${next.policy}")
        }
        Outcome.unit
    }

    private fun Grant.sameRow(o: Grant) = policy == o.policy && until == o.until && logging == o.logging && notify == o.notify

    override suspend fun revokeGrant(uid: Int): Outcome<Unit> = guarded(Capability.GRANTS) {
        synchronized(lock) {
            if (!grants.removeAll { it.uid == uid }) return Outcome.err(OpError.Failed("No grant for uid $uid"))
            note("revokeGrant:$uid")
        }
        Outcome.unit
    }

    override suspend fun settings(): Outcome<Map<String, Int>> =
        guarded(Capability.SU_SETTINGS) { synchronized(lock) { Outcome.ok(settings.toMap()) } }

    override suspend fun setSetting(key: String, value: Int): Outcome<Unit> {
        val needed = if (key == SettingKey.ZYGISK) Capability.ZYGISK else Capability.SU_SETTINGS
        return guarded(needed) {
            if (!Quote.isValidSettingKey(key)) return Outcome.err(OpError.InvalidInput("Invalid setting key"))
            synchronized(lock) {
                settings[key] = value
                if (key == SettingKey.ZYGISK) status = status.copy(zygisk = value != 0)
                note("setSetting:$key=$value")
            }
            Outcome.unit
        }
    }

    override suspend fun denyList(): Outcome<List<DenyEntry>> =
        guarded(Capability.DENYLIST) { synchronized(lock) { Outcome.ok(denyList.toList()) } }

    override suspend fun addDeny(entry: DenyEntry): Outcome<Unit> = guarded(Capability.DENYLIST) {
        validate(entry)?.let { return it }
        synchronized(lock) {
            if (entry !in denyList) denyList += entry
            note("addDeny:${entry.process}")
        }
        Outcome.unit
    }

    override suspend fun removeDeny(entry: DenyEntry): Outcome<Unit> = guarded(Capability.DENYLIST) {
        synchronized(lock) {
            denyList.remove(entry)
            note("removeDeny:${entry.process}")
        }
        Outcome.unit
    }

    override suspend fun setDenylistEnforced(enforced: Boolean): Outcome<Unit> = guarded(Capability.DENYLIST) {
        synchronized(lock) {
            status = status.copy(denylistEnforced = enforced)
            note("denylistEnforced:$enforced")
        }
        Outcome.unit
    }

    override suspend fun modules(): Outcome<List<Module>> =
        guarded(Capability.MODULES) { synchronized(lock) { Outcome.ok(modules.toList()) } }

    override suspend fun setModuleEnabled(id: String, enabled: Boolean): Outcome<Unit> = guarded(Capability.MODULES) {
        if (!Quote.isValidModuleId(id)) return Outcome.err(OpError.InvalidInput("Invalid module id"))
        update(id) { it.copy(enabled = enabled) }.also { if (it.isOk) note("moduleEnabled:$id=$enabled") }
    }

    override suspend fun setModuleRemoved(id: String, removed: Boolean): Outcome<Unit> = guarded(Capability.MODULES) {
        if (!Quote.isValidModuleId(id)) return Outcome.err(OpError.InvalidInput("Invalid module id"))
        update(id) { it.copy(pendingRemove = removed) }.also { if (it.isOk) note("moduleRemoved:$id=$removed") }
    }

    private fun update(id: String, change: (Module) -> Module): Outcome<Unit> = synchronized(lock) {
        val i = modules.indexOfFirst { it.id == id }
        if (i < 0) return Outcome.err(OpError.Failed("No module $id"))
        modules[i] = change(modules[i])
        Outcome.unit
    }

    override fun runAction(id: String): Flow<ShellEvent> = console(Capability.MODULE_ACTION, "action:$id") {
        val m = synchronized(lock) { modules.firstOrNull { it.id == id } }
        when {
            !Quote.isValidModuleId(id) -> failure("Invalid module id")
            m == null || !m.hasAction -> failure("Module has no action")
            else -> FakeData.consoleLines("Action: ${m.name}") to 0
        }
    }

    override fun installModule(zipPath: String): Flow<ShellEvent> = console(Capability.MODULE_INSTALL, "installModule:$zipPath") {
        if (!zipPath.startsWith("/")) failure("Path must be absolute")
        else FakeData.consoleLines("Installing module") to 0
    }

    override suspend fun createSystemlessHosts(): Outcome<Unit> = guarded(Capability.SYSTEMLESS_HOSTS) {
        synchronized(lock) {
            if (modules.none { it.id == "hosts" }) {
                modules += Module("hosts", "Systemless Hosts", "1.0", 1, "engine", "Systemless hosts file")
            }
            note("systemlessHosts")
        }
        Outcome.unit
    }

    /** When set, [suLog] reports that no usage history is recorded (the official app's database is absent). */
    @Volatile var suLogUnavailable: Boolean = false

    /** When set, [suLog] fails as if the recorder's history could not be read. */
    @Volatile var suLogUnreadable: Boolean = false

    override suspend fun suLog(): Outcome<List<SuLogEntry>> = guarded(Capability.SU_LOG) {
        if (suLogUnavailable) Outcome.err(OpError.Unavailable("Recorder"))
        else if (suLogUnreadable) Outcome.err(OpError.CommandFailed(1, "History could not be read")) else synchronized(lock) { Outcome.ok(suLog) }
    }

    override suspend fun clearSuLog(): Outcome<Unit> = guarded(Capability.SU_LOG) {
        synchronized(lock) { suLog = emptyList(); note("clearSuLog") }
        Outcome.unit
    }

    override suspend fun engineLog(): Outcome<List<LogLine>> =
        guarded(Capability.ENGINE_LOG) { synchronized(lock) { Outcome.ok(engineLog) } }

    override suspend fun clearEngineLog(): Outcome<Unit> = guarded(Capability.ENGINE_LOG) {
        synchronized(lock) { engineLog = emptyList(); note("clearEngineLog") }
        Outcome.unit
    }

    override fun refusedAttempts(): Flow<RefusedAttempt> = refused.asSharedFlow()

    override val refusedLogSpec: RefusedLogSpec? =
        if (Capability.REFUSED_ATTEMPTS in capabilities) RefusedLogSpec("/cache/magisk.log", """su: request rejected \((\d+)\)""") else null

    override fun install(options: InstallOptions): Flow<ShellEvent> {
        val cap = when (options.method) {
            net.nateshome.rootmanager.core.engine.InstallMethod.PATCH_FILE -> Capability.INSTALL_PATCH
            net.nateshome.rootmanager.core.engine.InstallMethod.DIRECT -> Capability.INSTALL_DIRECT
            net.nateshome.rootmanager.core.engine.InstallMethod.INACTIVE_SLOT -> Capability.INSTALL_INACTIVE_SLOT
        }
        return console(cap, "install:${options.method}") {
            val kind = when (options.method) {
                net.nateshome.rootmanager.core.engine.InstallMethod.DIRECT -> WriteKind.DIRECT
                net.nateshome.rootmanager.core.engine.InstallMethod.INACTIVE_SLOT -> WriteKind.INACTIVE_SLOT
                else -> null
            }
            when {
                kind != null && options.expected?.let { e -> plan(kind)?.let(e::sameWrites) } != true ->
                    listOf("! The boot partition is not what was confirmed; nothing was written") to 1
                kind == null && options.outputPath != null -> {
                    val out = java.io.File(options.outputPath!!)
                    if (out.exists()) {
                        listOf("! The output file already exists") to 1
                    } else {
                        out.writeBytes(ByteArray(16) { it.toByte() })
                        FakeData.consoleLines("Install ${options.method}") to 0
                    }
                }
                kind == WriteKind.INACTIVE_SLOT && inactiveSlotExit != 0 ->
                    (FakeData.consoleLines("Install ${options.method}") + "! Image written, slot not activated") to inactiveSlotExit
                else -> FakeData.consoleLines("Install ${options.method}") to 0
            }
        }
    }

    private fun plan(kind: WriteKind): WritePlan? {
        val t = bootTargetValue
        val images = when (kind) {
            WriteKind.INACTIVE_SLOT -> listOf(t.inactive ?: return null)
            WriteKind.UNINSTALL -> listOf(t.active) + uninstallExtras
            else -> listOf(t.active)
        }
        return WritePlan(kind, images, t.backup)
    }

    /** What [bootTarget] returns; tests and previews can replace it. */
    var bootTargetValue: BootTarget = FakeData.bootTarget

    override suspend fun bootTarget(): Outcome<BootTarget> {
        if (ENGINE_WRITES.none { it in capabilities }) return unsupported(Capability.INSTALL_DIRECT)
        return Outcome.ok(bootTargetValue)
    }

    override suspend fun planWrite(kind: WriteKind, engineZip: String, recoveryMode: Boolean): Outcome<WritePlan> {
        val cap = when (kind) {
            WriteKind.DIRECT -> Capability.INSTALL_DIRECT
            WriteKind.INACTIVE_SLOT -> Capability.INSTALL_INACTIVE_SLOT
            WriteKind.RESTORE -> Capability.RESTORE_STOCK
            WriteKind.UNINSTALL -> Capability.UNINSTALL
        }
        if (cap !in capabilities) return unsupported(cap)
        synchronized(lock) { planLog += "$kind:recovery=$recoveryMode" }
        planError?.let { return Outcome.err(OpError.Failed(it)) }
        return plan(kind)?.let { Outcome.ok(it) } ?: Outcome.err(OpError.Failed("This device has no second slot"))
    }

    override fun restoreStock(engineZip: String, expected: WritePlan): Flow<ShellEvent> =
        console(Capability.RESTORE_STOCK, "restoreStock") {
            if (expected.sameWrites(plan(WriteKind.RESTORE)!!)) FakeData.consoleLines("Restore stock images") to 0
            else listOf("! The boot partition is not what was confirmed; nothing was written") to 1
        }

    override fun uninstall(engineZip: String, expected: WritePlan): Flow<ShellEvent> =
        console(Capability.UNINSTALL, "uninstall") {
            if (expected.sameWrites(plan(WriteKind.UNINSTALL)!!)) FakeData.consoleLines("Uninstall") to 0
            else listOf("! The boot partition is not what was confirmed; nothing was written") to 1
        }

    override fun fixEnvironment(engineZip: String): Flow<ShellEvent> =
        console(Capability.FIX_ENVIRONMENT, "fixEnvironment") { FakeData.consoleLines("Fix environment") to 0 }

    override suspend fun reboot(target: RebootTarget): Outcome<Unit> {
        val needed = when (target) {
            RebootTarget.SOFT -> Capability.REBOOT_SOFT
            RebootTarget.SAFE_MODE -> Capability.REBOOT_SAFE_MODE
            else -> null
        }
        if (needed != null && needed !in capabilities) return unsupported(needed)
        note("reboot:$target")
        return Outcome.unit
    }

    private fun validate(entry: DenyEntry): Outcome<Unit>? =
        if (Quote.isValidPackageName(entry.packageName) && Quote.isValidProcessName(entry.process)) null
        else Outcome.err(OpError.InvalidInput("Invalid package or process"))

    private fun failure(message: String): Pair<List<String>, Int> = listOf(message) to 1

    private fun console(
        capability: Capability,
        op: String,
        body: () -> Pair<List<String>, Int>,
    ): Flow<ShellEvent> = flow {
        if (capability !in capabilities) {
            emit(ShellEvent.Line("Not supported: ${capability.name.lowercase().replace('_', ' ')}", isError = true))
            emit(ShellEvent.Exit(1))
            return@flow
        }
        val (lines, code) = body()
        if (code == 0 || code == WritePlan.EXIT_SLOT_NOT_ACTIVATED) note(op)
        for (line in lines) {
            if (lineDelayMs > 0) delay(lineDelayMs)
            emit(ShellEvent.Line(line, isError = code != 0))
        }
        emit(ShellEvent.Exit(code))
    }

    private companion object {
        val ENGINE_WRITES = listOf(
            Capability.INSTALL_PATCH, Capability.INSTALL_DIRECT, Capability.INSTALL_INACTIVE_SLOT,
            Capability.RESTORE_STOCK, Capability.UNINSTALL, Capability.FIX_ENVIRONMENT,
        )
    }
}
