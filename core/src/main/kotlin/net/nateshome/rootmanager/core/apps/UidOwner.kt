package net.nateshome.rootmanager.core.apps

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Who owns a uid, beyond the package names: digests of the packages' signing certificates. A uid
 * handed to a different package, or to the same name signed by someone else, changes the list.
 * The app module backs it with PackageManager.
 */
fun interface AppSigners {
    fun digests(packages: List<String>): List<String>
}

/**
 * The app (or the apps sharing one uid) behind a numeric [uid] at one moment: the Android user,
 * every package on the uid, and their signer digests. Root is granted to a uid, so a grant
 * written for an identity that no longer matches this one would reach somebody else.
 */
data class UidOwner(
    val uid: Int,
    val packages: List<String>,
    val labels: List<String>,
    val signers: List<String> = emptyList(),
) {
    /** Android user the uid belongs to (0 is the owner). */
    val userId: Int get() = uid / USER_RANGE
    val isShared: Boolean get() = packages.size > 1
    val packageText: String get() = packages.joinToString(", ")

    /** Same uid, packages and signing certificates. */
    fun sameAs(other: UidOwner?): Boolean =
        other != null && uid == other.uid && packages.toSet() == other.packages.toSet() &&
            signers.toSet() == other.signers.toSet()

    companion object {
        private const val USER_RANGE = 100_000

        /**
         * The owner of [uid] among [apps]; null when no normal installed app has it. The ADB shell
         * (uid 2000, platform-signed `com.android.shell`) is not a normal app but always has an owner.
         */
        fun of(uid: Int, apps: List<AppInfo>, signers: AppSigners): UidOwner? {
            if (AdbShell.isShell(uid)) {
                val packages = AdbShell.packagesOf(uid, apps)
                return UidOwner(uid, packages, listOf(AdbShell.LABEL), signers.digests(packages))
            }
            val own = apps.filter { it.uid == uid && !it.isCore }
            if (own.isEmpty()) return null
            val packages = own.map { it.packageName }
            return UidOwner(uid, packages, own.map { it.label }, signers.digests(packages))
        }

        /** Reads the installed apps and signers again, right now. */
        suspend fun resolve(uid: Int, apps: InstalledApps, signers: AppSigners): UidOwner? {
            val all = apps.load()
            return withContext(Dispatchers.Default) { of(uid, all, signers) }
        }
    }
}
