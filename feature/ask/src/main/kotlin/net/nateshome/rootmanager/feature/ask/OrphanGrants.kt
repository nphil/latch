package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.engine.Grant

/** Finds grant rows left behind by uninstalled apps (the helper's `sweep_orphans` makes the same decision). */
object OrphanGrants {
	/** Uids from `pm list packages -U --user all` lines (`package:<name> uid:<n>`). */
	fun installedUids(pmOutput: String): Set<Int> =
		Regex("""\buid:(\d{1,9})\b""").findAll(pmOutput).mapNotNull { it.groupValues[1].toIntOrNull() }.toSet()

	/** Package name per uid from the same lines, for the audit text. */
	fun packagesByUid(pmOutput: String): Map<Int, String> =
		Regex("""package:(\S+)\s+uid:(\d{1,9})\b""").findAll(pmOutput)
			.associate { it.groupValues[2].toInt() to it.groupValues[1] }

	/**
	 * Uids of app rows with no installed package. An empty [installed] set means the list read failed
	 * or is useless: nothing is orphaned then. A row keyed by an app id (below one user range, owner-managed
	 * mode) stays while any user has that app id.
	 */
	fun orphans(grants: List<Grant>, installed: Set<Int>): List<Int> {
		if (installed.isEmpty()) return emptyList()
		val appIds = installed.mapTo(HashSet()) { it % AskRules.USER_RANGE }
		return grants.map { it.uid }.distinct().filter { uid ->
			SkipRules.isAppUid(uid) && uid !in installed &&
				!(uid < AskRules.USER_RANGE && uid in appIds)
		}
	}
}
