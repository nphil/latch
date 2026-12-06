package net.nateshome.rootmanager.core.apps

/**
 * The ADB shell: what a USB-connected computer gets when it runs `adb shell` (uid 2000, package
 * `com.android.shell`). It asks for root through the same flow as an app, but it is not an app, so
 * it is named here instead of by the package list.
 */
object AdbShell {
    const val APP_ID = 2000
    const val PACKAGE = "com.android.shell"
    const val LABEL = "ADB shell (USB computer)"

    private const val USER_RANGE = 100_000

    /** The shell of any Android user (app id 2000). */
    fun isShell(uid: Int): Boolean = uid >= 0 && uid % USER_RANGE == APP_ID

    /** [LABEL] for the shell's uid, null for any other uid. */
    fun labelOf(uid: Int): String? = if (isShell(uid)) LABEL else null

    /** Packages on the shell's [uid] in [apps]; the shell package itself when the list has none. */
    fun packagesOf(uid: Int, apps: List<AppInfo>): List<String> =
        apps.filter { it.uid == uid }.map { it.packageName }.ifEmpty { listOf(PACKAGE) }
}
