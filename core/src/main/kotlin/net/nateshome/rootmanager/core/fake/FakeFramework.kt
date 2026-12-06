package net.nateshome.rootmanager.core.fake

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.xposed.ConfigKey
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.FrameworkStatus
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.core.xposed.XModule
import net.nateshome.rootmanager.core.xposed.XposedFramework
import net.nateshome.rootmanager.core.xposed.guarded

/** In-memory [XposedFramework] backed by [FakeData] (Vector 2.2, eight modules, some scopes). */
class FakeFramework(
    override val capabilities: Set<FrameworkCapability> = FrameworkCapability.entries.toSet(),
    private val lineDelayMs: Long = 0,
    status: FrameworkStatus = FakeData.vectorStatus,
    modules: List<XModule> = FakeData.xModules,
    scopes: Map<String, List<ScopeEntry>> = FakeData.xScopes,
) : XposedFramework {
    override val id: String = "vector"
    override val displayName: String = "Vector"

    private val lock = Any()
    private var status = status
    private val modules = modules.toMutableList()
    private val scopes = scopes.mapValues { it.value.toMutableList() }.toMutableMap()
    private val config = mutableMapOf(
        ConfigKey.STATUS_NOTIFICATION to status.statusNotification,
        ConfigKey.VERBOSE_LOG to true,
    )
    private val log = ArrayList<String>()
    private var logLines = FakeData.vectorLog

    /** Operations performed, oldest first, for test assertions. */
    val operations: List<String> get() = synchronized(lock) { log.toList() }

    override suspend fun status(): Outcome<FrameworkStatus> = synchronized(lock) {
        Outcome.ok(status.copy(enabledModules = modules.count { it.enabled }))
    }

    override suspend fun modules(): Outcome<List<XModule>> =
        guarded(FrameworkCapability.MODULES) { synchronized(lock) { Outcome.ok(modules.toList()) } }

    override suspend fun setModulesEnabled(packages: List<String>, enabled: Boolean): Outcome<Unit> =
        guarded(FrameworkCapability.MODULES) {
            if (packages.isEmpty() || !packages.all(Quote::isValidPackageName)) {
                return Outcome.err(OpError.InvalidInput("Invalid package name"))
            }
            synchronized(lock) {
                val missing = packages.firstOrNull { p -> modules.none { it.packageName == p } }
                if (missing != null) return Outcome.err(OpError.Failed("No module $missing"))
                for (p in packages) {
                    val i = modules.indexOfFirst { it.packageName == p }
                    modules[i] = modules[i].copy(enabled = enabled)
                }
                log += "modules:${if (enabled) "enable" else "disable"}:${packages.joinToString(",")}"
            }
            Outcome.unit
        }

    override suspend fun scope(module: String): Outcome<List<ScopeEntry>> = guarded(FrameworkCapability.SCOPE) {
        synchronized(lock) {
            if (modules.none { it.packageName == module }) return Outcome.err(OpError.Failed("No module $module"))
            Outcome.ok(scopes[module]?.toList().orEmpty())
        }
    }

    override suspend fun addScope(module: String, entries: List<ScopeEntry>): Outcome<Unit> =
        change(module, entries, "scope:add") { current -> (current + entries).distinct() }

    override suspend fun setScope(module: String, entries: List<ScopeEntry>): Outcome<Unit> =
        change(module, entries, "scope:set") { entries.distinct() }

    override suspend fun removeScope(module: String, entries: List<ScopeEntry>): Outcome<Unit> =
        change(module, entries, "scope:rm") { current -> current - entries.toSet() }

    private fun change(
        module: String,
        entries: List<ScopeEntry>,
        op: String,
        transform: (List<ScopeEntry>) -> List<ScopeEntry>,
    ): Outcome<Unit> = guarded(FrameworkCapability.SCOPE) {
        if (!Quote.isValidPackageName(module)) return Outcome.err(OpError.InvalidInput("Invalid module package"))
        if (entries.any { !validTarget(it) }) return Outcome.err(OpError.InvalidInput("Invalid scope target"))
        if (FrameworkCapability.SCOPE_SYSTEM_TARGET !in capabilities && entries.any { it.isFramework }) {
            return net.nateshome.rootmanager.core.xposed.unsupported(FrameworkCapability.SCOPE_SYSTEM_TARGET)
        }
        synchronized(lock) {
            if (modules.none { it.packageName == module }) return Outcome.err(OpError.Failed("No module $module"))
            scopes[module] = transform(scopes[module].orEmpty()).toMutableList()
            log += "$op:$module:${entries.joinToString(",") { it.target }}"
        }
        Outcome.unit
    }

    private fun validTarget(e: ScopeEntry) =
        (e.isFramework || Quote.isValidPackageName(e.packageName)) && Quote.isValidUserId(e.userId)

    override suspend fun config(key: ConfigKey): Outcome<Boolean> =
        guarded(capabilityFor(key)) { synchronized(lock) { Outcome.ok(config.getValue(key)) } }

    override suspend fun setConfig(key: ConfigKey, value: Boolean): Outcome<Unit> = guarded(capabilityFor(key)) {
        synchronized(lock) {
            config[key] = value
            log += "config:${key.key}=$value"
        }
        Outcome.unit
    }

    private fun capabilityFor(key: ConfigKey) = when (key) {
        ConfigKey.STATUS_NOTIFICATION -> FrameworkCapability.STATUS_NOTIFICATION
        ConfigKey.VERBOSE_LOG -> FrameworkCapability.VERBOSE_LOG
    }

    override suspend fun readLog(kind: LogKind): Outcome<List<String>> =
        guarded(FrameworkCapability.LOG_READ) { synchronized(lock) { Outcome.ok(logLines) } }

    override fun followLog(kind: LogKind): Flow<ShellEvent> = flow {
        if (FrameworkCapability.LOG_FOLLOW !in capabilities) {
            emit(ShellEvent.Line("Not supported: log follow", isError = true))
            emit(ShellEvent.Exit(1))
            return@flow
        }
        for (line in synchronized(lock) { logLines }) {
            if (lineDelayMs > 0) delay(lineDelayMs)
            emit(ShellEvent.Line(line))
        }
        emit(ShellEvent.Exit(0))
    }

    override suspend fun rotateLog(kind: LogKind): Outcome<Unit> = guarded(FrameworkCapability.LOG_ROTATE) {
        synchronized(lock) { logLines = emptyList(); log += "log:clear:$kind" }
        Outcome.unit
    }

    override suspend fun backupDatabase(path: String): Outcome<Unit> = guarded(FrameworkCapability.DB_BACKUP) {
        if (!path.startsWith("/")) return Outcome.err(OpError.InvalidInput("Path must be absolute"))
        synchronized(lock) { log += "db:backup:$path" }
        Outcome.unit
    }

    override suspend fun restoreDatabase(path: String): Outcome<Unit> = guarded(FrameworkCapability.DB_BACKUP) {
        if (!path.startsWith("/")) return Outcome.err(OpError.InvalidInput("Path must be absolute"))
        synchronized(lock) { log += "db:restore:$path" }
        Outcome.unit
    }

    override suspend fun resetDatabase(): Outcome<Unit> = guarded(FrameworkCapability.DB_RESET) {
        synchronized(lock) {
            modules.clear()
            scopes.clear()
            log += "db:reset"
        }
        Outcome.unit
    }
}
