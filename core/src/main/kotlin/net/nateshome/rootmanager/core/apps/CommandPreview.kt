package net.nateshome.rootmanager.core.apps

/**
 * One-line command text safe to show: control and invisible formatting characters become spaces and
 * secret-looking values are hidden. A command can carry credentials, so callers keep only a short
 * preview in memory and never store it.
 */
object CommandPreview {
    private val SECRET_KEY = Regex("(?i)(pass|pwd|token|secret|key|auth|cookie|cred|bearer)")
    private val SECRET_FLAG = Regex("(?i)^--?(p|pw|pass\\w*|pwd|token|secret|key|auth\\w*|cookie|bearer)$")
    private val WHITESPACE = Regex("\\s+")

    /**
     * [command] on one line: `key=value` where the key names a secret keeps the key and hides the
     * value, the word after a flag like `--password` and the word after `Bearer` are hidden.
     */
    fun redact(command: String): String {
        val clean = command.map { if (Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt()) ' ' else it }
            .joinToString("")
        val words = clean.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        val out = ArrayList<String>(words.size)
        var hideNext = false
        for (w in words) {
            val eq = w.indexOf('=')
            out += when {
                hideNext -> "***"
                eq > 0 && SECRET_KEY.containsMatchIn(w.substring(0, eq)) -> w.substring(0, eq + 1) + "***"
                else -> w
            }
            hideNext = !hideNext && (SECRET_FLAG.matches(w) || w.equals("Bearer", ignoreCase = true))
        }
        return out.joinToString(" ")
    }
}
