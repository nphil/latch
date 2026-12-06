package net.nateshome.rootmanager.adapter.vector

import kotlinx.coroutines.flow.Flow
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.flatMap
import net.nateshome.rootmanager.core.map
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.shell.ShellResult
import net.nateshome.rootmanager.core.xposed.ConfigKey
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.FrameworkStatus
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.core.xposed.VectorJson
import net.nateshome.rootmanager.core.xposed.XModule
import net.nateshome.rootmanager.core.xposed.XposedFramework

/**
 * Vector 2.x through its own root CLI (`daemon/Cli.kt`), always via [RootShell].
 *
 * Errors: a missing CLI or a daemon that is not running both come back as
 * [OpError.NotInstalled] (`Vector` / `Vector daemon`); a CLI run without root is [OpError.NoRoot].
 */
class VectorFramework(
    private val shell: RootShell,
    private val cli: String = DEFAULT_CLI,
) : XposedFramework {
    override val id: String = "vector"
    override val displayName: String = "Vector"
    override val capabilities: Set<FrameworkCapability> = FrameworkCapability.entries.toSet()

    override suspend fun status(): Outcome<FrameworkStatus> =
        json("status") { VectorJson.status(it) }

    override suspend fun modules(): Outcome<List<XModule>> =
        json("modules", "ls") { VectorJson.modules(it) }

    override suspend fun setModulesEnabled(packages: List<String>, enabled: Boolean): Outcome<Unit> {
        if (packages.isEmpty()) return Outcome.unit
        val pkgs = packages.map { validPackage(it) ?: return invalid("package name") }
        return unitJson("modules", if (enabled) "enable" else "disable", *pkgs.toTypedArray())
    }

    override suspend fun scope(module: String): Outcome<List<ScopeEntry>> {
        val m = validPackage(module) ?: return invalid("module package name")
        return json("scope", "ls", m) { VectorJson.scope(it) }
    }

    override suspend fun addScope(module: String, entries: List<ScopeEntry>): Outcome<Unit> =
        scopeWrite("add", module, entries, emptyOk = true)

    override suspend fun setScope(module: String, entries: List<ScopeEntry>): Outcome<Unit> =
        scopeWrite("set", module, entries, emptyOk = false)

    override suspend fun removeScope(module: String, entries: List<ScopeEntry>): Outcome<Unit> =
        scopeWrite("rm", module, entries, emptyOk = true)

    override suspend fun config(key: ConfigKey): Outcome<Boolean> =
        json("config", "get", key.key) { VectorJson.config(it, key) }

    override suspend fun setConfig(key: ConfigKey, value: Boolean): Outcome<Unit> =
        unitJson("config", "set", key.key, value.toString())

    override suspend fun readLog(kind: LogKind): Outcome<List<String>> {
        val r = exec(false, "log", "cat", *logFlag(kind))
        return when (r) {
            is Outcome.Err -> r
            is Outcome.Ok -> if (r.value.isSuccess) Outcome.ok(r.value.stdout) else failed(r.value)
        }
    }

    /** Raw lines as the CLI prints them; ends with [ShellEvent.Exit]. Not JSON. */
    override fun followLog(kind: LogKind): Flow<ShellEvent> =
        shell.stream(Quote.command(cli, "log", "tail", *logFlag(kind)))

    override suspend fun rotateLog(kind: LogKind): Outcome<Unit> =
        unitJson("log", "clear", *logFlag(kind))

    override suspend fun backupDatabase(path: String): Outcome<Unit> {
        val p = validPath(path) ?: return invalid("backup path")
        return unitJson("db", "backup", p)
    }

    override suspend fun restoreDatabase(path: String): Outcome<Unit> {
        val p = validPath(path) ?: return invalid("backup path")
        return unitJson("db", "restore", p)
    }

    /** `db reset -f`: the confirm prompt is the caller's job. */
    override suspend fun resetDatabase(): Outcome<Unit> = unitJson("db", "reset", "-f")

    // ---- plumbing ----

    private suspend fun scopeWrite(
        action: String,
        module: String,
        entries: List<ScopeEntry>,
        emptyOk: Boolean,
    ): Outcome<Unit> {
        val m = validPackage(module) ?: return invalid("module package name")
        // The single scope-write boundary: nothing may be hooked inside the root manager. Removal is always allowed.
        if (action != "rm" && entries.any { isManagerPackage(it.packageName) }) {
            return Outcome.err(OpError.InvalidInput("The root manager cannot be an Xposed scope target")) as Outcome.Err
        }
        if (entries.isEmpty() && emptyOk) return Outcome.unit
        val targets = entries.map { e ->
            if (!isValidScopePackage(e.packageName) || !Quote.isValidUserId(e.userId)) {
                return invalid("scope target")
            }
            e.target
        }
        return unitJson("scope", action, m, *targets.toTypedArray())
    }

    private fun logFlag(kind: LogKind): Array<String> =
        if (kind == LogKind.VERBOSE) arrayOf("-v") else emptyArray()

    private suspend fun <T> json(
        vararg args: String,
        parse: (String) -> Outcome<T>,
    ): Outcome<T> = when (val r = exec(true, *args)) {
        is Outcome.Err -> r
        is Outcome.Ok -> classify(parse(r.value.out), r.value)
    }

    private suspend fun unitJson(vararg args: String): Outcome<Unit> =
        json(*args) { VectorJson.envelope(it).map { } }

    /** Runs the CLI; maps "no CLI", "no root" and "daemon down" before anyone looks at JSON. */
    private suspend fun exec(json: Boolean, vararg args: String): Outcome<ShellResult> {
        val all = if (json) arrayOf("--json", *args) else args
        val r = shell.run(Quote.command(cli, *all))
        val text = (r.stdout + r.stderr).joinToString("\n")
        return when {
            text.contains("must run as root") -> Outcome.err(OpError.NoRoot())
            text.contains("Socket Failure") || text.contains("Socket file not found") ->
                Outcome.err(OpError.NotRunning("Vector"))
            r.exitCode == 126 || r.exitCode == 127 -> Outcome.err(OpError.NotInstalled("Vector"))
            else -> Outcome.ok(r)
        }
    }

    /** A non-zero exit whose output is not the JSON envelope is a failed command, not bad JSON. */
    private fun <T> classify(o: Outcome<T>, r: ShellResult): Outcome<T> = when {
        o is Outcome.Err && o.error is OpError.BadOutput && !r.isSuccess -> failed(r)
        else -> o
    }

    private fun failed(r: ShellResult): Outcome.Err =
        Outcome.err(OpError.CommandFailed(r.exitCode, r.err.ifBlank { r.out })) as Outcome.Err

    private fun invalid(what: String): Outcome.Err =
        Outcome.err(OpError.InvalidInput("Invalid $what")) as Outcome.Err

    private fun validPackage(name: String): String? = name.takeIf { isValidScopePackage(it) }

    private fun validPath(path: String): String? =
        path.takeIf { it.startsWith("/") && '\u0000' !in it && it.split('/').none { s -> s == ".." } }

    private fun isValidScopePackage(name: String): Boolean =
        Quote.isValidPackageName(name) || name == ScopeEntry.FRAMEWORK_PACKAGE || name == "android"

    companion object {
        /** The manager's own app id (`net.nateshome.rootmanager`, plus any variant suffix). */
        const val MANAGER_PACKAGE = "net.nateshome.rootmanager"

        fun isManagerPackage(name: String): Boolean = name.startsWith(MANAGER_PACKAGE)

        const val DEFAULT_CLI = "/data/adb/modules/zygisk_vector/cli"
    }
}
