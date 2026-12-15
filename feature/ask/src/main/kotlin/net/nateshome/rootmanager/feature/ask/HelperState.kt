package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.MultiuserMode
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

	/** One digit: the engine's multiuser mode, which the helper needs to find the policy key of a uid. */
	const val MODE_FILE = "$BASE/multiuser"

	/**
	 * Makes `deny/` hold exactly one file per remembered deny, so the helper can skip those requests
	 * before any window. [denies] maps the policy key to the epoch second the deny ends (0: never); the
	 * file holds that number, so a deny that ran out is ignored by the helper. One command; all numbers.
	 * With [mode] the command also writes the helper's `multiuser` file.
	 */
	fun syncDeny(denies: Map<Int, Long>, mode: MultiuserMode? = null): String {
		require(denies.all { it.key >= 0 && it.value >= 0 }) { "Invalid uid" }
		val write = denies.toSortedMap().entries.joinToString("") { " && printf '%s\\n' ${it.value} > $DENY_DIR/${it.key}" }
		val modeFile = if (mode == null) "" else " && printf '%s\\n' ${mode.raw} > $MODE_FILE"
		return "mkdir -p $DENY_DIR && chmod 700 $BASE && rm -f $DENY_DIR/*$write$modeFile"
	}

	fun syncDeny(grants: List<Grant>, nowSeconds: Long, mode: MultiuserMode? = null): String =
		syncDeny(SkipRules.rememberedDenies(grants, nowSeconds), mode)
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
	/** False when root-use notices are off: the helper then does not watch the recorder at all. */
	val rootUse: Boolean = true,
) {
	init {
		require(logPath.startsWith("/") && !logPath.contains('\n') && !logPath.contains('\r')) { "Invalid log path" }
		require(pattern.contains(UID_MARK) && !pattern.contains('\n') && !pattern.contains('\r')) { "Invalid pattern" }
		require(Quote.isValidPackageName(appPackage)) { "Invalid application id" }
	}

	fun render(): String = "log=$logPath\npattern=$pattern\napp=$appPackage\nrootuse=${if (rootUse) 1 else 0}\n"

	/** One command that writes the file in place of the old one. */
	fun writeCommand(): String {
		val tmp = "${HelperState.CONF}.tmp"
		return "mkdir -p ${HelperState.BASE} && chmod 700 ${HelperState.BASE} && " +
			"printf '%s\\n' ${Quote.arg("log=$logPath")} ${Quote.arg("pattern=$pattern")} ${Quote.arg("app=$appPackage")} ${Quote.arg("rootuse=${if (rootUse) 1 else 0}")} > ${Quote.path(tmp)} && " +
			"mv -f ${Quote.path(tmp)} ${Quote.path(HelperState.CONF)}"
	}

	companion object {
		const val UID_MARK = "<uid>"
	}
}
