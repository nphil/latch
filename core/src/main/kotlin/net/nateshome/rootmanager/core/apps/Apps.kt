package net.nateshome.rootmanager.core.apps

/**
 * One installed app. [uid] includes the user (user 10 of uid 10402 is 1010402); apps sharing a uid
 * list the same value. [processes] are the process names the app can run, main process first.
 * [isCore] marks OS processes that are not normal apps.
 */
data class AppInfo(
    val packageName: String,
    val label: String,
    val uid: Int,
    val isSystem: Boolean = false,
    val isCore: Boolean = false,
    val installTime: Long = 0,
    val updateTime: Long = 0,
    val processes: List<String> = listOf(packageName),
)

/** Where the app list comes from (the app module backs it with PackageManager). */
fun interface InstalledApps {
    suspend fun load(): List<AppInfo>
}
