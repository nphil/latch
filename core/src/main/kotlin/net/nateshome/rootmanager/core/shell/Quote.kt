package net.nateshome.rootmanager.core.shell

/**
 * Shared quoting and validation for every command built in core and adapters.
 * Input that cannot be quoted safely is rejected, never silently altered.
 */
object Quote {
    private val moduleIdRegex = Regex("[a-zA-Z][a-zA-Z0-9._-]+")

    // Android package: dot-separated segments, each starting with a letter.
    private val packageRegex = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")

    // Process names add an optional ":suffix" or are a bare package/"isolated"-style token.
    private val processRegex = Regex("[a-zA-Z][a-zA-Z0-9_.:-]*")

    private val settingKeyRegex = Regex("[a-z][a-z0-9_]*")

    fun isValidSettingKey(key: String): Boolean = settingKeyRegex.matches(key)
    fun isValidModuleId(id: String): Boolean = moduleIdRegex.matches(id)
    fun isValidPackageName(name: String): Boolean = packageRegex.matches(name)
    fun isValidProcessName(name: String): Boolean = processRegex.matches(name)

    /** Android user id: 0..999999. */
    fun isValidUserId(id: Int): Boolean = id in 0..999_999

    fun moduleId(id: String): String {
        require(isValidModuleId(id)) { "Invalid module id" }
        return id
    }

    fun packageName(name: String): String {
        require(isValidPackageName(name)) { "Invalid package name" }
        return name
    }

    fun processName(name: String): String {
        require(isValidProcessName(name)) { "Invalid process name" }
        return name
    }

    /** POSIX single-quote escaping. Newlines are fine inside quotes; NUL cannot be passed at all. */
    fun arg(value: String): String {
        require('\u0000' !in value) { "Argument contains NUL" }
        return "'" + value.replace("'", "'\\''") + "'"
    }

    /** Joins a program name (must be plain) and quoted arguments. */
    fun command(program: String, vararg args: String): String {
        require(program.isNotEmpty() && program.all { it.isLetterOrDigit() || it in "._-/" }) {
            "Invalid program name"
        }
        return if (args.isEmpty()) program else program + " " + args.joinToString(" ") { arg(it) }
    }

    /** Absolute path with no `..` segment and no NUL, quoted. */
    fun path(path: String): String {
        require(path.startsWith("/")) { "Path must be absolute" }
        require(path.split('/').none { it == ".." }) { "Path must not contain .." }
        return arg(path)
    }

    /** Text for an SQL string literal (single quotes doubled); caller adds the surrounding quotes. */
    fun sqlText(value: String): String {
        require('\u0000' !in value) { "Value contains NUL" }
        return value.replace("'", "''")
    }
}
