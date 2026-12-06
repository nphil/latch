package net.nateshome.rootmanager.feature.xposed

import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.core.xposed.supports

/**
 * The root manager must never be an Xposed scope target: a module hooked into it would run with the
 * manager's identity and could use its root. Matches the app id and any variant suffix. The
 * framework adapter enforces the same rule at the write boundary; this side hides, drops and flags.
 */
private const val MANAGER_PACKAGE = "net.nateshome.rootmanager"

internal fun isManagerPackage(name: String): Boolean = name.startsWith(MANAGER_PACKAGE)

internal val ScopeEntry.isManager: Boolean get() = isManagerPackage(packageName)

/** One module whose saved scope targets the manager. */
data class ManagerScopeFinding(val module: String, val entries: List<ScopeEntry>)

/** Every module that already hooks the manager, for the Modules list and an app-start check. */
suspend fun XposedEnvironment.findManagerScopes(): Outcome<List<ManagerScopeFinding>> {
	if (!framework.supports(FrameworkCapability.SCOPE)) return Outcome.ok(emptyList())
	val modules = when (val r = framework.modules()) {
		is Outcome.Ok -> r.value
		is Outcome.Err -> return r
	}
	val found = ArrayList<ManagerScopeFinding>()
	for (m in modules) {
		val entries = when (val r = framework.scope(m.packageName)) {
			is Outcome.Ok -> r.value.filter { it.isManager }
			is Outcome.Err -> return r
		}
		if (entries.isNotEmpty()) found += ManagerScopeFinding(m.packageName, entries)
	}
	return Outcome.ok(found)
}

/** The one-tap remove: takes the manager out of [module]'s scope and records it. */
suspend fun XposedEnvironment.removeManagerScope(module: String): Outcome<Unit> {
	val entries = when (val r = framework.scope(module)) {
		is Outcome.Ok -> r.value.filter { it.isManager }
		is Outcome.Err -> return r
	}
	if (entries.isEmpty()) return Outcome.unit
	val r = framework.removeScope(module, entries)
	record("remove manager from scope", module, r)
	if (r is Outcome.Ok) markChanged()
	return r
}
