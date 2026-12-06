/*
 * Shell commands behind `ksu.io().File(path)`.
 *
 * The KernelSU manager's FileInterface.kt (https://github.com/tiann/KernelSU, Copyright (C)
 * KernelSU contributors, GPL-3.0) calls libsu's SuFile; this app builds the same operations as
 * quoted shell commands for [net.nateshome.rootmanager.core.shell.RootShell]. Paths must be absolute.
 */
package net.nateshome.rootmanager.feature.webui

import net.nateshome.rootmanager.core.shell.Quote

object FsCommands {
    private val testFlags = setOf('e', 'f', 'd', 'r', 'w', 'x', 'b', 'c', 'L')

    private fun q(path: String) = Quote.arg(BlobCommands.requireAbsolute(path))

    /** `[ -<flag> path ]`; exit 0 when true. */
    fun test(flag: Char, path: String): String {
        require(flag in testFlags) { "Invalid test" }
        return "[ -$flag ${q(path)} ]"
    }

    fun createNewFile(path: String): String = q(path).let { "[ ! -e $it ] && [ ! -L $it ] && : > $it" }

    /** Removes a file, symlink or empty directory, like `File.delete`. Exit 1 when there is nothing to delete. */
    fun delete(path: String): String = q(path).let {
        "if [ -d $it ] && [ ! -L $it ]; then rmdir $it; elif [ -e $it ] || [ -L $it ]; then rm -f $it; else exit 1; fi"
    }

    fun deleteRecursive(path: String): String {
        require(path.trimEnd('/').isNotEmpty()) { "Refusing to delete the root" }
        return q(path).let { "{ [ -e $it ] || [ -L $it ]; } && rm -rf $it" }
    }

    fun mkdir(path: String) = "mkdir ${q(path)}"
    fun mkdirs(path: String) = "mkdir -p ${q(path)}"
    fun renameTo(from: String, to: String) = "mv ${q(from)} ${q(to)}"

    /** Names inside a directory, one per line. */
    fun list(path: String) = "ls -A -1 ${q(path)}"

    /** Size in bytes. */
    fun length(path: String) = "stat -c %s ${q(path)}"

    /** Modification time in seconds. */
    fun lastModified(path: String) = "stat -c %Y ${q(path)}"

    fun setLastModified(path: String, millis: Long): String {
        require(millis >= 0) { "Negative time" }
        return "touch -m -d @${millis / 1000} ${q(path)}"
    }

    fun canonical(path: String) = "readlink -f -- ${q(path)}"

    /** `ln -s target path`: the new link is [path]. */
    fun createNewSymlink(path: String, target: String): String {
        require('\u0000' !in target) { "Target contains NUL" }
        return "ln -s ${Quote.arg(target)} ${q(path)}"
    }

    /** Hard link: the new name is [path]. */
    fun createNewLink(path: String, existing: String) = "ln ${q(existing)} ${q(path)}"

    /** Empties a file, or removes everything inside a directory. */
    fun clear(path: String): String = q(path).let {
        "if [ -d $it ]; then find $it -mindepth 1 -maxdepth 1 -exec rm -rf {} +; else : > $it; fi"
    }

    fun setReadOnly(path: String) = "chmod a-w ${q(path)}"

    /** [permission] is `r`, `w` or `x`. */
    fun setPermission(path: String, permission: Char, enabled: Boolean, ownerOnly: Boolean): String {
        require(permission == 'r' || permission == 'w' || permission == 'x') { "Invalid permission" }
        return "chmod ${if (ownerOnly) "u" else "a"}${if (enabled) "+" else "-"}$permission ${q(path)}"
    }

    /** `blocks block-size` of the file system holding [path]; [which] is `f` (free), `b` (total) or `a` (usable). */
    fun space(path: String, which: Char): String {
        require(which == 'f' || which == 'b' || which == 'a') { "Invalid space kind" }
        return "stat -f -c '%$which %S' ${q(path)}"
    }

    fun parseSpace(output: String): Long {
        val parts = output.trim().split(' ')
        if (parts.size != 2) return -1
        val blocks = parts[0].toLongOrNull() ?: return -1
        val size = parts[1].toLongOrNull() ?: return -1
        return blocks * size
    }

    fun parentOf(path: String): String? {
        val trimmed = path.trimEnd('/')
        val slash = trimmed.lastIndexOf('/')
        return when {
            slash < 0 -> null
            slash == 0 -> if (trimmed.length > 1) "/" else null
            else -> trimmed.substring(0, slash)
        }
    }

    fun nameOf(path: String): String = path.trimEnd('/').substringAfterLast('/')
}
