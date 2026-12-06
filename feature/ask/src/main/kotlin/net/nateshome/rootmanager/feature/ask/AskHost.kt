package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.apps.AdbShell
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.data.Settings
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.shell.RootShell

/**
 * What the Ask activity needs from the app. The `Application` class implements it, because the
 * activity is started cold (as root, through `am start`) and finds its parts there.
 * An application that does not implement it makes the activity close at once: nothing is stored.
 */
interface AskHost {
	/** The active root engine, or null when no adapter is working. */
	val askEngine: RootEngine?
	val askShell: RootShell
	val askAuditLog: AuditLog
	val askSettings: Settings

	/** Installed apps of every Android user; the window names the asking app from this. */
	val askApps: InstalledApps
}

/**
 * The app that asked. Several [packages] means they share the uid. [signers] are the digests of the
 * packages' signing certificates (see [AppSigners]); together with [packages] they say who owns the uid.
 */
data class AppIdentity(
	val uid: Int,
	val packages: List<String>,
	val labels: List<String>,
	val signers: List<String> = emptyList(),
) {
	val label: String get() = labels.joinToString(", ")
	val packageText: String get() = packages.joinToString(", ")
	val isShared: Boolean get() = packages.size > 1
	val isAdbShell: Boolean get() = AdbShell.isShell(uid)

	/** What history entries name: the shell by its label, an app by its package names. */
	val auditTarget: String get() = if (isAdbShell) label else packageText

	companion object {
		/**
		 * The apps sharing [uid] among [apps]; null when none is a normal installed app. The ADB shell
		 * (a USB computer's `adb shell`, uid 2000) is named [AdbShell.LABEL] and always has an identity.
		 */
		fun of(uid: Int, apps: List<AppInfo>): AppIdentity? {
			if (AdbShell.isShell(uid)) return AppIdentity(uid, AdbShell.packagesOf(uid, apps), listOf(AdbShell.LABEL))
			val own = apps.filter { it.uid == uid && !it.isCore }
			return if (own.isEmpty()) null else AppIdentity(uid, own.map { it.packageName }, own.map { it.label })
		}
	}
}
