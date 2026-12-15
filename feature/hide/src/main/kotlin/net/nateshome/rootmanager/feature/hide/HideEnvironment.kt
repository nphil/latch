package net.nateshome.rootmanager.feature.hide

import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.shell.RootShell

/**
 * What the Hide root screens need from the app.
 *
 * [onInstallModule] must go through the verified download path: the app shows the sha256 of
 * `updates.assetFor(url)` and refuses an asset without one unless the user confirms. The screen
 * has already asked the user once before it calls. [onOpenDenyList] opens the existing DenyList
 * screen. [ownPackage] is this app's package, always hidden along with the other root tools.
 */
class HideEnvironment(
	val engine: RootEngine,
	val shell: RootShell,
	val installedApps: InstalledApps,
	val audit: AuditLog,
	val updates: HideUpdates,
	val ownPackage: String,
	val onInstallModule: (url: String, name: String) -> Unit,
	val onOpenDenyList: () -> Unit,
	/** Opens Engines, where Zygisk is switched. Null when the host has no such screen. */
	val onOpenEngines: (() -> Unit)? = null,
	val openUrl: (String) -> Unit,
	val catalog: HideCatalog = HideCatalog.bundled(),
	val dataRoot: String = "/data",
	val clockMillis: () -> Long = System::currentTimeMillis,
	/** The wait before a changed HMA-OSS file is read and written again. */
	val hmaRetryDelayMillis: Long = 150
) {
	internal val rules: HideRules by lazy { HideRules(engine, shell, installedApps, audit, ownPackage, catalog, dataRoot, clockMillis, hmaRetryDelayMillis) }

	/**
	 * Brings HMA-OSS's list of root tools back in line with the apps that hold root. Call it when grants
	 * change (the screen also calls it when it opens). Does nothing until an app has been hidden once.
	 * Ok(true) when the settings were rewritten.
	 */
	suspend fun syncGrants(): Outcome<Boolean> = rules.syncGrants()
}
