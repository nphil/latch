package net.nateshome.rootmanager.feature.discover

import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.xposed.XposedFramework
import okhttp3.OkHttpClient
import java.io.File

/**
 * What the Discover destination needs from the app.
 *
 * [onInstallZip] hands a downloaded module zip to the Modules console (the app wires it to the
 * Modules feature's install-zip entry); [name] is a short label for the console tab and [moduleId]
 * the module it installs, which the console reports back to [UpdateFeed.installFinished].
 * [openUrl] opens a link outside the app (https only is ever passed).
 * [onOpenConsole] shows the Modules console (the "View" of the "Installing" note); [onXposedInstalled]
 * is told the package of an Xposed module that was just installed so the app can lead to its Apps screen.
 * [framework] is null when no Xposed framework is registered; the Xposed catalogue still lists.
 * Downloads go to `cacheDir/discover`; old files there are removed.
 */
class DiscoverEnvironment(
	val engine: RootEngine,
	val shell: RootShell,
	val audit: AuditLog,
	val store: DiscoverStore,
	val repos: RepoService,
	val feed: UpdateFeed,
	val client: OkHttpClient,
	val cacheDir: File,
	val onInstallZip: (zip: File, name: String, moduleId: String?) -> Unit,
	val framework: XposedFramework? = null,
	val openUrl: (String) -> Unit = {},
	val onOpenConsole: () -> Unit = {},
	val onXposedInstalled: (packageName: String) -> Unit = {},
	val device: DeviceInfo = DeviceInfo.current(),
	val policy: UrlPolicy = UrlPolicy.HTTPS_ONLY,
	val clockMillis: () -> Long = System::currentTimeMillis,
	val downloader: ZipDownloader = ZipDownloader(client, ZipDownloader.DEFAULT_MAX_BYTES, policy),
	/** Every module zip comes through here: a verified earlier download is reused, never fetched twice. */
	val artifacts: ArtifactStore = ArtifactStore(downloader, File(cacheDir, "discover"), audit, clockMillis, feed::digestFor),
	val apkDownloader: ZipDownloader = ZipDownloader(client, APK_MAX_BYTES, policy),
	val xposedRepo: XposedRepoClient = XposedRepoClient(client),
	val xposedInstaller: XposedApkInstaller = XposedApkInstaller(shell),
	/** Reads a downloaded Xposed APK's package, version and signer; without one no catalogue APK is installed. */
	val apkInspector: ApkInspector = ApkInspector.Unavailable
) {
	val downloadDir: File get() = File(cacheDir, "discover")

	companion object {
		const val APK_MAX_BYTES = 256L * 1024 * 1024
	}
}

/** A short note with an optional one-tap next step, shown as a snackbar. */
class Notice(val text: String, val actionLabel: String? = null, val onAction: () -> Unit = {})

enum class DiscoverTab { BROWSE, REPOS, UPDATES, XPOSED }

sealed interface CatalogueUi {
	data object Closed : CatalogueUi
	data object Loading : CatalogueUi
	data class Failed(val message: String) : CatalogueUi
	data class Ready(val repos: List<CatalogueRepo>) : CatalogueUi
}

data class ReposUi(
	val repos: List<RepoState> = emptyList(),
	val suggestions: List<SuggestedRepo> = emptyList(),
	val catalogue: CatalogueUi = CatalogueUi.Closed,
	val adding: Boolean = false,
	val refreshing: Boolean = false,
	val blacklistAlerts: Boolean = true,
	val nowMillis: Long = 0,
	/** Address of the repository shown in the detail pane. */
	val selectedUrl: String? = null
) {
	val selected: RepoState? get() = repos.firstOrNull { it.repo.url == selectedUrl }
}

data class BrowseUi(
	val entries: List<CatalogEntry> = emptyList(),
	/** Modules before the search text was applied. */
	val total: Int = 0,
	val query: String = "",
	/** Repository address the list is limited to; null is every repository. */
	val repoFilter: String? = null,
	val repoChoices: List<Repo> = emptyList(),
	val prefs: ViewPrefs = ViewPrefs(),
	val refreshing: Boolean = false,
	/** Words for when the data is old ("2 h ago"); null when fresh. */
	val staleAge: String? = null,
	val failedRepos: Int = 0,
	val selectedId: String? = null
) {
	val hasRepos: Boolean get() = repoChoices.isNotEmpty()
}

sealed interface DocState {
	data object None : DocState
	data object Loading : DocState
	data class Ready(val blocks: List<MdBlock>) : DocState
	data class Failed(val message: String) : DocState
}

/** Where a single install stands. */
sealed interface InstallUi {
	data object Idle : InstallUi

	/** Asking first: what will happen, what is missing, what is risky. */
	data class Confirm(val version: VersionItem, val report: CompatReport) : InstallUi
	data class Downloading(val version: VersionItem, val done: Long, val total: Long) : InstallUi

	/** The file is here and its fingerprint is shown; nothing is installed until the user says so. */
	data class Ready(val version: VersionItem, val bytes: Long, val sha256: String) : InstallUi
	/** The file was handed to the Modules console; the install runs there. */
	data class Started(val version: VersionItem) : InstallUi
	/** [retry] is the version to fetch again with "Try again"; null when trying again would give the same refusal. */
	data class Failed(val message: String, val retry: VersionItem? = null) : InstallUi
}

data class ChangelogUi(val version: VersionItem, val doc: DocState)

data class ModulePageUi(
	val entry: CatalogEntry,
	val report: CompatReport,
	val readme: DocState = DocState.None,
	/** The user muted update alerts for this module. */
	val ignored: Boolean = false,
	val queued: Boolean = false,
	val changelog: ChangelogUi? = null,
	val install: InstallUi = InstallUi.Idle,
	val nowMillis: Long = 0,
	/** The root tool's key in repository data (`magisk`, `kernelsu`...). */
	val root: String = "magisk"
)

enum class QueueKind { UPDATE, ADDED }

sealed interface ItemProgress {
	data object Waiting : ItemProgress
	data class Downloading(val done: Long, val total: Long) : ItemProgress

	/** [reused] means the file was already here with the right size. */
	data class Done(val sha256: String, val reused: Boolean = false) : ItemProgress
	/** The zip is with the Modules console, which installs it. */
	data object Installing : ItemProgress
	data class Failed(val message: String) : ItemProgress
	/** The source published no checksum for this zip: [sha256] of what arrived waits for the user to confirm it. */
	data class NeedsConfirm(val sha256: String) : ItemProgress
}

data class QueueRow(
	val id: String,
	val name: String,
	val installedVersion: String,
	val version: VersionItem,
	val kind: QueueKind,
	val sourceName: String = "",
	val blacklisted: Boolean = false,
	val progress: ItemProgress? = null,
	/** A repository the user has not trusted for this module offers it; approve the source first. */
	val needsApproval: Boolean = false
)

/** An installed module that is on the blacklist. */
data class Flagged(val id: String, val name: String, val reason: String)

data class QueueUi(
	/** Installed modules on the blacklist; empty when the user switched the alerts off. */
	val flagged: List<Flagged> = emptyList(),
	val updates: List<QueueRow> = emptyList(),
	/** Newer versions from a repository the module was not installed from; installable only after the user trusts that source. */
	val approvals: List<QueueRow> = emptyList(),
	/** Newer versions the user muted. */
	val muted: List<QueueRow> = emptyList(),
	val added: List<QueueRow> = emptyList(),
	/** Installed modules whose update was installed and only applies after a reboot: counted as installed, not offered again. */
	val rebootPending: List<String> = emptyList(),
	val running: Boolean = false,
	val checking: Boolean = false,
	val lastCheckedMillis: Long = 0,
	val failures: Int = 0,
	val nowMillis: Long = 0,
	/** Id of the row shown in the detail pane, and that version's changelog. */
	val selectedId: String? = null,
	val changelog: DocState = DocState.None
) {
	val selected: QueueRow? get() = (updates + approvals + added + muted).firstOrNull { it.id == selectedId }
	val isEmpty: Boolean get() = updates.isEmpty() && approvals.isEmpty() && muted.isEmpty() && added.isEmpty()
}

enum class XSort { UPDATED, NAME, STARS }

data class XRow(val entry: XModuleEntry, val installed: Boolean)

sealed interface XInstall {
	data class Downloading(val done: Long, val total: Long) : XInstall
	data object Installing : XInstall
	data object Done : XInstall
	data class Failed(val message: String) : XInstall
}

data class XposedStoreUi(
	val rows: List<XRow> = emptyList(),
	val query: String = "",
	val sort: XSort = XSort.UPDATED,
	val loading: Boolean = false,
	val error: String? = null,
	val loaded: Boolean = false,
	val selectedPackage: String? = null,
	val busy: Map<String, XInstall> = emptyMap(),
	val installedKnown: Boolean = false
) {
	val selected: XRow? get() = rows.firstOrNull { it.entry.name == selectedPackage }
}
