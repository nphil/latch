package net.nateshome.rootmanager.app

import net.nateshome.rootmanager.core.engine.RefusedLogSpec
import net.nateshome.rootmanager.feature.ask.AskConf

private const val UID_GROUP = "(\\d+)"

/**
 * The helper module's `ask.conf` for an engine's refused-attempt line. The engine describes the
 * line as a regex with one `(\d+)` group; the helper wants the text with `<uid>` in its place.
 * Null when the regex is more than literal text around that one group.
 */
fun RefusedLogSpec.toAskConf(appPackage: String): AskConf? {
	val at = uidRegex.indexOf(UID_GROUP)
	if (at < 0 || uidRegex.indexOf(UID_GROUP, at + 1) >= 0) return null
	val before = literal(uidRegex.substring(0, at)) ?: return null
	val after = literal(uidRegex.substring(at + UID_GROUP.length)) ?: return null
	return runCatching { AskConf(path, "$before<uid>$after", appPackage) }.getOrNull()
}

/** Regex text that matches only itself ("\(" is "("), or null if it uses any regex feature. */
private fun literal(regex: String): String? {
	val out = StringBuilder()
	var i = 0
	while (i < regex.length) {
		val c = regex[i]
		when {
			c == '\\' -> {
				val next = regex.getOrNull(i + 1) ?: return null
				if (next.isLetterOrDigit()) return null
				out.append(next)
				i += 2
			}
			c in "()[]{}.*+?^$|" -> return null
			else -> {
				out.append(c)
				i++
			}
		}
	}
	return out.toString()
}
