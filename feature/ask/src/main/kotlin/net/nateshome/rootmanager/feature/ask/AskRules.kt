package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Policy

/** The fixed numbers of the root prompt (PLAN D3). */
object AskRules {
	/** The window waits this long, then counts as deny with nothing stored. */
	const val TIMEOUT_SECONDS = AppSettings.ASK_TIMEOUT_SECONDS

	/** "Allow for 10 min". */
	const val GRANT_SECONDS = 600L

	/** A uid that already had a window is not asked again for this long. */
	const val REPEAT_WINDOW_SECONDS = 60L

	/** Android gives each user this many uids. */
	const val USER_RANGE = 100_000
	const val FIRST_APP_ID = 10_000
	const val LAST_APP_ID = 19_999
}

/** Why a refused attempt does not open a window. */
enum class SkipReason {
	/** System, shell, isolated or otherwise not a normal app uid. */
	NOT_AN_APP,

	/** A remembered deny (a policy row that has not expired). */
	REMEMBERED_DENY,

	/** A window for this uid opened less than [AskRules.REPEAT_WINDOW_SECONDS] ago. */
	ASKED_RECENTLY,

	/** An allow row already exists: the app only has to try again. */
	ALREADY_ALLOWED,
}

/**
 * The skip rules. The helper script applies the first three before any window exists
 * (`src/helper/service.sh`); the Ask activity applies all of them again to what reaches it.
 */
object SkipRules {
	/** App ids 10000..19999 in any Android user. */
	fun isAppUid(uid: Int): Boolean = uid >= 0 && uid % AskRules.USER_RANGE in AskRules.FIRST_APP_ID..AskRules.LAST_APP_ID

	/** The Android user a uid belongs to (`am start --user`). */
	fun userOf(uid: Int): Int = uid / AskRules.USER_RANGE

	/**
	 * First rule that applies, in the order the helper applies them, or null when a window should
	 * open. [askedAt] maps uid to epoch seconds of its last window; [grants] are the engine's rows.
	 */
	fun check(uid: Int, nowSeconds: Long, grants: List<Grant>, askedAt: Map<Int, Long>): SkipReason? {
		if (!isAppUid(uid)) return SkipReason.NOT_AN_APP
		val row = grants.firstOrNull { it.uid == uid && !it.isExpired(nowSeconds) }
		if (row?.policy == Policy.DENY) return SkipReason.REMEMBERED_DENY
		val last = askedAt[uid]
		if (last != null && nowSeconds - last in 0 until AskRules.REPEAT_WINDOW_SECONDS) return SkipReason.ASKED_RECENTLY
		if (row != null && row.isAllowed) return SkipReason.ALREADY_ALLOWED
		return null
	}

	/** Uids with a remembered deny: what the helper mirrors into `deny/<uid>` marker files. */
	fun rememberedDenies(grants: List<Grant>, nowSeconds: Long): Set<Int> =
		grants.filter { it.policy == Policy.DENY && !it.isExpired(nowSeconds) && it.uid >= 0 }.mapTo(sortedSetOf()) { it.uid }
}

/** What the person (or the clock) decided about one request. */
enum class Decision(val allows: Boolean, val audit: String) {
	ALLOWED_10_MIN(true, "allow 10 min"),
	ALLOWED_ALWAYS(true, "allow always"),
	DENIED(false, "deny"),
	DENIED_ALWAYS(false, "deny always"),
	DENIED_DISMISSED(false, "deny (dismissed)"),
	DENIED_TIMEOUT(false, "deny (timeout)");

	/** The policy row this decision stores, or null when it stores nothing. */
	fun grant(uid: Int, nowSeconds: Long): Grant? = when (this) {
		ALLOWED_10_MIN -> Grant(uid, policy = Policy.ALLOW, until = nowSeconds + AskRules.GRANT_SECONDS)
		ALLOWED_ALWAYS -> Grant(uid, policy = Policy.ALLOW, until = 0)
		DENIED_ALWAYS -> Grant(uid, policy = Policy.DENY, until = 0)
		DENIED, DENIED_DISMISSED, DENIED_TIMEOUT -> null
	}
}
