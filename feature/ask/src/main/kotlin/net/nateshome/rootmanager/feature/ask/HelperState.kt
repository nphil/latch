package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.shell.Quote

/**
 * What the helper script reads from `/data/adb/rootmanager/` (see `src/helper/service.sh`).
 * The app writes it; the helper only reads, except for its own `asked/` and `helper.log`.
 */
object HelperState {
	const val MODULE_ID = "rootmanager_helper"
	const val ASSET_NAME = "rootmanager_helper.zip"
	const val BASE = "/data/adb/rootmanager"
	const val CONF = "$BASE/ask.conf"
	const val DENY_DIR = "$BASE/deny"

	/** Component the helper starts with `am start`. The activity is not exported; only root can start it. */
	const val ACTIVITY = "net.nateshome.rootmanager.feature.ask.AskActivity"

	/**
	 * Makes `deny/` hold exactly one empty file per remembered deny, so the helper can skip those
	 * uids before any window. One command; uids are plain ints.
	 */
	fun syncDeny(uids: Set<Int>): String {
		require(uids.all { it >= 0 }) { "Invalid uid" }
		val touch = uids.sorted().joinToString("") { " && : > $DENY_DIR/$it" }
		return "mkdir -p $DENY_DIR && chmod 700 $BASE && rm -f $DENY_DIR/*$touch"
	}

	fun syncDeny(grants: List<Grant>, nowSeconds: Long): String = syncDeny(SkipRules.rememberedDenies(grants, nowSeconds))
}

/**
 * The helper's `ask.conf`: where the active engine logs a refused request. The defaults are
 * Magisk's (`su: request rejected (<uid>)` in `/cache/magisk.log`).
 * [pattern] holds the text of a refused line with `<uid>` where the uid's digits are.
 * [appPackage] is the application id that owns the Ask activity (debug builds differ).
 */
data class AskConf(
	val logPath: String = "/cache/magisk.log",
	val pattern: String = "su: request rejected (<uid>)",
	val appPackage: String = "net.nateshome.rootmanager",
) {
	init {
		require(logPath.startsWith("/") && !logPath.contains('\n') && !logPath.contains('\r')) { "Invalid log path" }
		require(pattern.contains(UID_MARK) && !pattern.contains('\n') && !pattern.contains('\r')) { "Invalid pattern" }
		require(Quote.isValidPackageName(appPackage)) { "Invalid application id" }
	}

	fun render(): String = "log=$logPath\npattern=$pattern\napp=$appPackage\n"

	/** One command that writes the file in place of the old one. */
	fun writeCommand(): String {
		val tmp = "${HelperState.CONF}.tmp"
		return "mkdir -p ${HelperState.BASE} && chmod 700 ${HelperState.BASE} && " +
			"printf '%s\\n' ${Quote.arg("log=$logPath")} ${Quote.arg("pattern=$pattern")} ${Quote.arg("app=$appPackage")} > ${Quote.path(tmp)} && " +
			"mv -f ${Quote.path(tmp)} ${Quote.path(HelperState.CONF)}"
	}

	companion object {
		const val UID_MARK = "<uid>"
	}
}
