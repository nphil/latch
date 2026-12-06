package net.nateshome.rootmanager.core.shell

/**
 * Makes a streamed command end with the app that started it. Closing a shell's session does not
 * stop what it runs, and a process that is killed (force-stop, update, crash) closes nothing, so
 * an endless `tail -F` would outlive every app start.
 *
 * The command runs in the background of its own shell while a second background loop checks, every
 * [POLL_SECONDS], that the app process and the command are both still there. Once the app is
 * gone the loop kills the shell's process group, which `su` makes the shell's own pid: the shell,
 * the command and the loop. Plain POSIX `sh` (Android's mksh and toybox are enough).
 */
internal object StreamWatchdog {
    const val POLL_SECONDS = 5

    /**
     * [command] wrapped for a root shell of [ownerPid], the app's process id. Its output and exit
     * code come through as before: `wait` returns the command's own status. The command sits on its
     * own lines so a trailing `#` comment cannot swallow the closing parenthesis, and reads
     * nothing from the shell's input (that would eat libsu's end marker).
     */
    fun wrap(command: String, ownerPid: Int): String {
        require(ownerPid > 1) { "Not a process id to watch: $ownerPid" }
        return listOf(
            "(",
            command,
            ") </dev/null & c=\$!",
            "( while kill -0 $ownerPid 2>/dev/null && kill -0 \$c 2>/dev/null; do sleep $POLL_SECONDS; done",
            "kill -0 \$c 2>/dev/null && kill -s TERM -- -\$\$ \$\$ ) >/dev/null 2>&1 &",
            "wait \$c",
        ).joinToString("\n")
    }
}
