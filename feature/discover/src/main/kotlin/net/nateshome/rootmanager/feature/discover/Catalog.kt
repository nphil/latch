package net.nateshome.rootmanager.feature.discover

import net.nateshome.rootmanager.core.engine.Module

/**
 * A module in a list: what a repository offers, joined with what is installed.
 * [repoUrl] and [repoName] say which repository this copy came from.
 */
data class CatalogEntry(
	val module: OnlineModule,
	val repoUrl: String,
	val repoName: String,
	val installed: Module? = null,
	val blacklisted: BlacklistEntry? = null
) {
	val id: String get() = module.id

	/** Highest version code on offer. */
	val latestCode: Long get() = module.latestVersion?.versionCode ?: module.versionCode

	val isInstalled: Boolean get() = installed != null

	/** Installed, with an older version code than the repository offers. */
	val hasUpdate: Boolean get() = installed != null && installed.versionCode >= 0 && latestCode > installed.versionCode

	/** Declares a root requirement (MMRL's "has root" pin). */
	val hasRootRequirement: Boolean
		get() = module.root != null || module.manager?.let { m -> listOf(m.magisk, m.kernelsu, m.ksunext, m.apatch).any { it?.min != null } } == true
}

object Catalog {
	/**
	 * Entries of [states]. With [repoUrl] only that repository; otherwise every enabled one, with a
	 * module offered by several repositories shown once, from the repository with the higher
	 * version code (the earlier one on a tie).
	 */
	fun entries(
		states: List<RepoState>,
		installed: List<Module>,
		blacklist: Map<String, BlacklistEntry>,
		repoUrl: String? = null
	): List<CatalogEntry> {
		val byId = installed.associateBy { it.id }
		val picked = LinkedHashMap<String, CatalogEntry>()
		for (s in states) {
			if (repoUrl != null) {
				if (s.repo.url != repoUrl) continue
			} else if (!s.repo.enabled) continue
			for (m in s.index?.modules.orEmpty()) {
				val e = CatalogEntry(m, s.repo.url, s.repo.title, byId[m.id], blacklist[m.id])
				val have = picked[m.id]
				if (have == null || e.latestCode > have.latestCode) picked[m.id] = e
			}
		}
		return picked.values.toList()
	}

	/**
	 * Search text as MMRL reads it: `id:`, `name:`, `author:` or `category:` limit the field;
	 * otherwise id, name, author, description and categories are all searched. Case is ignored.
	 */
	fun matches(entry: CatalogEntry, query: String): Boolean {
		val raw = query.trim()
		if (raw.isEmpty()) return true
		val prefix = listOf("id", "name", "author", "category").firstOrNull { raw.startsWith("$it:", ignoreCase = true) }
		val text = (if (prefix == null) raw else raw.substringAfter(':')).trim()
		if (text.isEmpty()) return true
		val m = entry.module
		fun has(s: String?) = s != null && s.contains(text, ignoreCase = true)
		return when (prefix) {
			"id" -> has(m.id)
			"name" -> has(m.name)
			"author" -> has(m.author)
			"category" -> m.categories.orEmpty().any { it.equals(text, ignoreCase = true) }
			else -> has(m.name) || has(m.id) || has(m.author) || has(m.description) || m.categories.orEmpty().any { has(it) }
		}
	}

	/** Filters by [query], then orders pinned kinds first and the rest by [prefs]. */
	fun view(entries: List<CatalogEntry>, query: String, prefs: ViewPrefs): List<CatalogEntry> {
		val kept = entries.filter { matches(it, query) }
		val natural: Comparator<CatalogEntry> = when (prefs.sort) {
			SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.module.name }
			SortBy.UPDATED -> compareByDescending { it.module.updatedSeconds }
			SortBy.SIZE -> compareByDescending { it.module.sizeBytes ?: 0L }
		}
		val order = if (prefs.reverse) natural.reversed() else natural
		val pinned: (CatalogEntry) -> Boolean = { e ->
			(Pin.INSTALLED in prefs.pins && e.isInstalled) ||
				(Pin.UPDATABLE in prefs.pins && e.hasUpdate) ||
				(Pin.HAS_ROOT in prefs.pins && e.hasRootRequirement)
		}
		// Stable: pinned first, then the chosen order, then name for a steady list.
		return kept.sortedWith(
			compareBy<CatalogEntry> { if (pinned(it)) 0 else 1 }
				.then(order)
				.thenBy(String.CASE_INSENSITIVE_ORDER) { it.module.name }
		)
	}

	/** Category names across [entries], most common first. */
	fun categories(entries: List<CatalogEntry>): List<String> =
		entries.flatMap { it.module.categories.orEmpty() }.groupingBy { it }.eachCount()
			.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
}
