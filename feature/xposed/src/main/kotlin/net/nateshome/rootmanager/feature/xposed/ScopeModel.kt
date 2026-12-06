package net.nateshome.rootmanager.feature.xposed

import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.xposed.ScopeEntry

/** The five orders of the scope list; each can be reversed. */
enum class ScopeSort { RELEVANCE, NAME, PACKAGE, INSTALLED, UPDATED }

data class ScopeFilters(
	val query: String = "",
	val hideSystem: Boolean = true,
	val hideGames: Boolean = true,
	val hideModules: Boolean = true,
	val recommendedOnly: Boolean = false,
	val sort: ScopeSort = ScopeSort.RELEVANCE,
	val reverse: Boolean = false,
)

/** One row of the picker. The framework row has [entry] = [ScopeEntry.FRAMEWORK]. */
data class ScopeRow(
	val entry: ScopeEntry,
	val label: String,
	val selected: Boolean,
	val recommended: Boolean,
	val isSystemApp: Boolean,
) {
	val packageName: String get() = entry.packageName
	val isFramework: Boolean get() = entry.isFramework
}

/** Everything the picker knows about the module besides the apps. */
data class ScopeContext(
	val recommended: Set<String> = emptySet(),
	val staticScope: Boolean = false,
	val modulePackages: Set<String> = emptySet(),
	val isGame: (String) -> Boolean = { false },
	val systemTarget: Boolean = true,
) {
	/** A static scope with nothing named would leave an empty list, so it locks nothing. */
	val locked: Boolean get() = staticScope && recommended.isNotEmpty()
}

private class Candidate(val entry: ScopeEntry, val label: String, val app: AppInfo?)

private const val USER_RANGE = 100_000

/**
 * The rows to show, in order: the framework first, then what is ticked, then the rest, each group
 * in the chosen sort (reversed when asked). A row in [saved], [draft] or [touched] is never
 * filtered out, so an app cannot vanish the moment it is unticked. Static and recommended-only
 * views list what the module asks for (plus rows in play) and ignore the three hide filters.
 */
fun scopeRows(
	apps: List<AppInfo>,
	saved: Set<ScopeEntry>,
	draft: Set<ScopeEntry>,
	touched: Set<ScopeEntry>,
	filters: ScopeFilters,
	context: ScopeContext,
	systemLabel: String = "System framework",
): List<ScopeRow> {
	val candidates = LinkedHashMap<ScopeEntry, Candidate>()
	for (app in apps) {
		if (app.isCore || isManagerPackage(app.packageName)) continue
		val e = ScopeEntry(app.packageName, app.uid / USER_RANGE)
		candidates.putIfAbsent(e, Candidate(e, app.label, app))
	}
	if (context.systemTarget) candidates[ScopeEntry.FRAMEWORK] = Candidate(ScopeEntry.FRAMEWORK, systemLabel, null)
	// Scoped targets whose app is gone stay visible so they can be removed.
	for (e in saved + draft) candidates.putIfAbsent(e, Candidate(e, e.packageName, null))

	val query = filters.query.trim()
	val matching = candidates.values.filter { c ->
		val e = c.entry
		val inPlay = e in draft || e in saved || e in touched
		val recommended = e.packageName in context.recommended
		val matchesQuery = query.isEmpty() || c.label.contains(query, true) || e.packageName.contains(query, true)
		matchesQuery && when {
			context.locked -> inPlay || recommended
			filters.recommendedOnly -> inPlay || recommended
			else -> inPlay || (
				(!filters.hideSystem || !(c.app?.isSystem ?: e.isFramework)) &&
					(!filters.hideGames || !context.isGame(e.packageName)) &&
					(!filters.hideModules || e.packageName !in context.modulePackages)
				)
		}
	}

	val byName = compareBy<Candidate>({ it.label.lowercase() }, { it.entry.packageName }, { it.entry.userId })
	val order: Comparator<Candidate> = when (filters.sort) {
		ScopeSort.RELEVANCE -> compareBy<Candidate> { it.entry.packageName !in context.recommended }.then(byName)
		ScopeSort.NAME -> byName
		ScopeSort.PACKAGE -> compareBy<Candidate>({ it.entry.packageName }, { it.entry.userId })
		ScopeSort.INSTALLED -> compareByDescending<Candidate> { it.app?.installTime ?: 0L }.then(byName)
		ScopeSort.UPDATED -> compareByDescending<Candidate> { it.app?.updateTime ?: 0L }.then(byName)
	}
	val sorted = matching.sortedWith(order).let { if (filters.reverse) it.reversed() else it }
	val (framework, others) = sorted.partition { it.entry.isFramework }
	val (chosen, rest) = others.partition { it.entry in draft }
	return (framework + chosen + rest).map {
		ScopeRow(
			entry = it.entry,
			label = it.label,
			selected = it.entry in draft,
			recommended = it.entry.packageName in context.recommended,
			isSystemApp = it.app?.isSystem ?: it.entry.isFramework,
		)
	}
}
