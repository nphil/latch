package net.nateshome.rootmanager.adapter.vector

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.flatMap
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.core.xposed.XposedFramework

/**
 * App-side backups and scope helpers the CLI has no command for.
 * Text in, text out: the caller owns files, compression and pickers.
 * The whole-set format matches Vector's manager (`version`, `modules[packageName, enabled, scope]`).
 */
class VectorBackup(private val framework: XposedFramework) {
    @Serializable
    private data class Target(val packageName: String, val userId: Int = 0)

    @Serializable
    private data class ScopeFile(val version: Int = VERSION, val module: String, val scope: List<Target>)

    @Serializable
    private data class SetModule(val packageName: String, val enabled: Boolean, val scope: List<Target> = emptyList())

    @Serializable
    private data class SetFile(val version: Int = VERSION, val createdAt: Long, val modules: List<SetModule>)

    /** Result of [restoreAll]: modules applied, and ones the framework refused (package name and why). */
    data class RestoreReport(val restored: Int, val skipped: List<Pair<String, OpError>>)

    /** VX-19. */
    suspend fun backupScope(module: String): Outcome<String> = framework.scope(module).flatMap { s ->
        Outcome.ok(json.encodeToString(ScopeFile(module = module, scope = s.map { Target(it.packageName, it.userId) })))
    }

    /** VX-20. Replaces [module]'s scope with the backup's. A backup of another module is refused. */
    suspend fun restoreScope(module: String, text: String): Outcome<Unit> {
        val file = decode<ScopeFile>(text) ?: return bad()
        if (file.module != module) return Outcome.err(OpError.InvalidInput("Backup is for ${file.module}, not $module"))
        return framework.setScope(module, file.scope.map { ScopeEntry(it.packageName, it.userId) })
    }

    /** VX-09: enabled state and scope of every module the framework knows. */
    suspend fun backupAll(nowSeconds: Long = System.currentTimeMillis() / 1000): Outcome<String> =
        framework.modules().flatMap { mods ->
            val out = ArrayList<SetModule>()
            for (m in mods) {
                val scope = when (val s = framework.scope(m.packageName)) {
                    is Outcome.Ok -> s.value
                    is Outcome.Err -> return s
                }
                out += SetModule(m.packageName, m.enabled, scope.map { Target(it.packageName, it.userId) })
            }
            Outcome.ok(json.encodeToString(SetFile(createdAt = nowSeconds, modules = out)))
        }

    /** VX-10. One module the framework refuses is skipped, not fatal. */
    suspend fun restoreAll(text: String): Outcome<RestoreReport> {
        val file = decode<SetFile>(text) ?: return bad()
        var restored = 0
        val skipped = ArrayList<Pair<String, OpError>>()
        for (m in file.modules) {
            val enabled = framework.setModulesEnabled(listOf(m.packageName), m.enabled)
            if (enabled is Outcome.Err) {
                // A dead daemon or missing CLI will fail every module: stop at once.
                if (enabled.error is OpError.NotInstalled || enabled.error is OpError.NotRunning || enabled.error is OpError.NoRoot) return enabled
                skipped += m.packageName to enabled.error
                continue
            }
            if (m.scope.isNotEmpty()) {
                val s = framework.setScope(m.packageName, m.scope.map { ScopeEntry(it.packageName, it.userId) })
                if (s is Outcome.Err) {
                    if (s.error is OpError.NotInstalled || s.error is OpError.NotRunning || s.error is OpError.NoRoot) return s
                    skipped += m.packageName to s.error
                    continue
                }
            }
            restored++
        }
        return Outcome.ok(RestoreReport(restored, skipped))
    }

    private inline fun <reified T> decode(text: String): T? =
        try { json.decodeFromString<T>(text) } catch (e: SerializationException) { null } catch (e: IllegalArgumentException) { null }

    private fun bad() = Outcome.err(OpError.BadOutput("Not a valid backup file")) as Outcome.Err

    private companion object {
        const val VERSION = 1
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** One row of the scope picker. */
data class ScopeRow(val entry: ScopeEntry, val selected: Boolean, val recommended: Boolean)

/** VX-13/14: the picker's rows with the `system` framework row first. */
object ScopePicker {
    /**
     * [installed] are package names of apps the user may pick; [current] is the stored scope.
     * With a [RecommendedScope.staticScope] the list narrows to what the module names.
     */
    fun rows(
        installed: Collection<String>,
        current: List<ScopeEntry>,
        recommended: RecommendedScope,
        userId: Int = 0,
    ): List<ScopeRow> {
        val rec = recommended.packages.toSet()
        val selected = current.filter { it.userId == userId || it.isFramework }.map { it.packageName }.toSet()
        val pkgs = (installed.filter { it != ScopeEntry.FRAMEWORK_PACKAGE } + selected.filter { it != ScopeEntry.FRAMEWORK_PACKAGE })
            .distinct()
            .filter { !recommended.staticScope || it in rec }
            .sorted()
        val framework = ScopeRow(ScopeEntry.FRAMEWORK, ScopeEntry.FRAMEWORK_PACKAGE in selected, ScopeEntry.FRAMEWORK_PACKAGE in rec)
        return listOf(framework) + pkgs.map { ScopeRow(ScopeEntry(it, userId), it in selected, it in rec) }
    }
}
