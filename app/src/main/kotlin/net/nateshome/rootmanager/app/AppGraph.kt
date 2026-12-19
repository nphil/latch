package net.nateshome.rootmanager.app

import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import net.nateshome.rootmanager.ui.components.PaneSizeStore
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Stable
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.nateshome.rootmanager.adapter.magisk.MagiskEngine
import net.nateshome.rootmanager.adapter.magisk.MagiskScripts
import net.nateshome.rootmanager.adapter.magisk.SuLogDrop
import net.nateshome.rootmanager.adapter.vector.VectorFramework
import net.nateshome.rootmanager.app.home.HomeRepository
import net.nateshome.rootmanager.app.home.HomeSnapshotStore
import net.nateshome.rootmanager.app.home.LatestRelease
import net.nateshome.rootmanager.app.setup.AndroidDeviceFacts
import net.nateshome.rootmanager.app.setup.SetupChecker
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.data.RootUseNotice
import net.nateshome.rootmanager.core.data.Settings
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.core.fake.FakeInstalledApps
import net.nateshome.rootmanager.core.registry.PluginRegistry
import net.nateshome.rootmanager.core.shell.FakeShell
import net.nateshome.rootmanager.core.shell.LibsuShell
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.xposed.XposedFramework
import net.nateshome.rootmanager.feature.discover.PackageManagerApkInspector
import net.nateshome.rootmanager.feature.ask.AskHost
import net.nateshome.rootmanager.feature.ask.HelperModule
import net.nateshome.rootmanager.feature.ask.PackageSigners
import net.nateshome.rootmanager.feature.ask.HelperState
import net.nateshome.rootmanager.feature.ask.HelperStatus
import net.nateshome.rootmanager.feature.discover.DiscoverEnvironment
import net.nateshome.rootmanager.feature.discover.DiscoverHttp
import net.nateshome.rootmanager.feature.discover.DiscoverStore
import net.nateshome.rootmanager.feature.discover.RepoService
import net.nateshome.rootmanager.feature.discover.UpdateFeed
import net.nateshome.rootmanager.feature.engines.EnginesEnvironment
import net.nateshome.rootmanager.feature.engines.PackageManagerApkSigners
import net.nateshome.rootmanager.feature.engines.PendingInstalls
import net.nateshome.rootmanager.core.data.UpdateChannel
import net.nateshome.rootmanager.feature.engines.ReleaseService
import net.nateshome.rootmanager.feature.engines.UpdateChannel as EnginesChannel
import net.nateshome.rootmanager.feature.engines.ShellHealthProbe
import net.nateshome.rootmanager.feature.engines.latest
import net.nateshome.rootmanager.feature.xposed.findManagerScopes
import net.nateshome.rootmanager.feature.bridge.BridgeCommands
import net.nateshome.rootmanager.feature.bridge.BridgeConfig
import net.nateshome.rootmanager.feature.bridge.BridgeEnvironment
import net.nateshome.rootmanager.feature.bridge.BridgeFiles
import net.nateshome.rootmanager.feature.bridge.BridgeSettings
import net.nateshome.rootmanager.feature.bridge.BridgeSnapshot
import net.nateshome.rootmanager.feature.hide.HideEnvironment
import net.nateshome.rootmanager.feature.hide.HideReleaseFeed
import net.nateshome.rootmanager.feature.hide.HideUpdates
import net.nateshome.rootmanager.feature.modules.ModulesCallbacks
import net.nateshome.rootmanager.feature.modules.ModulesSnapshot
import net.nateshome.rootmanager.feature.modules.ModulesViewModel
import net.nateshome.rootmanager.feature.root.RootSnapshot
import net.nateshome.rootmanager.feature.modules.ZipFetcher
import net.nateshome.rootmanager.feature.modules.ZipSource
import net.nateshome.rootmanager.feature.root.RootEnvironment
import net.nateshome.rootmanager.feature.webui.WebUi
import net.nateshome.rootmanager.feature.xposed.XposedCallbacks
import net.nateshome.rootmanager.feature.xposed.XposedEnvironment
import okhttp3.OkHttpClient
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * The app's parts, built once per process by hand (no injection framework). The Application holds
 * it; screens and the Ask activity ([AskHost]) reach everything through it. With [demo] on (debug
 * builds only) the engine, framework, shell and app list are fakes and state is kept apart.
 */
@Stable
class AppGraph(private val app: Application, val demo: Boolean = false) : AskHost {
	/** Work that outlives screens: Main for state, IO for storage. */
	val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	val navigator = Navigator()

	/** Set by the running activity; null while there is none. */
	@Volatile
	var pickers: Pickers? = null

	private val stateDir = if (demo) File(app.filesDir, "demo").apply { mkdirs() } else app.filesDir

	val shell: RootShell = if (demo) FakeShell() else LibsuShell()
	val settings = Settings.create(File(stateDir, "settings.preferences_pb"), ioScope)
	val audit = AuditLog(File(stateDir, "audit.log"))

	/** Settings as they were at start-up, for the few things fixed when an object is built. */
	val startup: AppSettings = runBlocking(Dispatchers.IO) { settings.flow.first() }

	@Volatile
	private var randomizeNames = startup.randomizeOutputNames

	@Volatile
	private var downloadDir = startup.downloadDir

	@Volatile
	private var updateChannel = startup.updateChannel

	@Volatile
	private var rootUseOn = startup.rootUseNotice != RootUseNotice.OFF

	private val dns = DohDns().also { it.enabled = startup.dnsOverHttps }
	private val plainClient: OkHttpClient = OkHttpClient.Builder()
		.dns(dns)
		.connectTimeout(15, TimeUnit.SECONDS)
		.readTimeout(60, TimeUnit.SECONDS)
		.build()
	val discoverClient: OkHttpClient = DiscoverHttp.newClient(File(app.cacheDir, "http"), base = OkHttpClient.Builder().dns(dns).build())

	override val askShell: RootShell get() = shell
	override val askAuditLog: AuditLog get() = audit
	override val askSettings: Settings get() = settings
	override val askApps: InstalledApps get() = apps
	override val askEngine: RootEngine get() = engine

	val apps: InstalledApps = if (demo) FakeInstalledApps() else PackageInstalledApps(app, shell)

	private val rawEngine: RootEngine = if (demo) FakeEngine() else MagiskEngine(
		shell,
		scripts = MagiskScripts(
			shell,
			File(app.filesDir, "magisk"),
			Build.SUPPORTED_ABIS.toList()
		),
		suLogDir = File(app.cacheDir, "sulog").also { it.deleteRecursively(); it.mkdirs() }
	)
	private val denySync = DenySyncEngine(rawEngine, shell, onGrantsChanged = { ioScope.launch { hideEnv.syncGrants() } })
	private val rawFramework: XposedFramework = if (demo) FakeFramework() else VectorFramework(shell)

	val registry = PluginRegistry().also {
		it.register(denySync)
		it.register(rawFramework)
	}

	/** The engine in use: the one named in settings, else the first registered. Only Magisk exists today. */
	val engine: RootEngine = registry.engines.firstOrNull { it.id == startup.activeEngineId } ?: registry.engines.first()
	val framework: XposedFramework = registry.frameworks.first()

	val orphanSweeper = OrphanSweeper(engine, shell, audit)
	/** The helper's copy of the recorder's history, in this app's device-protected cache: no root needed to read it. */
	val rootUse = RootUseHandler(
		SuLogDrop(File(app.createDeviceProtectedStorageContext().cacheDir, "sulog"), File(app.cacheDir, "sulog-read").apply { mkdirs() })::read,
		settings, RootUseNotices(app.applicationInfo.uid % 100_000), RootUseNotifier(app)::show
	)
	val helper = HelperModule(engine, shell, { app.assets.open(HelperState.ASSET_NAME) }, File(app.cacheDir, "helper"))

	val setup = SetupChecker(shell, AndroidDeviceFacts(app), helper::status, askForRoot = ::retryRoot)

	private val discoverStore = DiscoverStore(PreferenceDataStoreFactory.create(scope = ioScope) { File(stateDir, "discover.preferences_pb") })
	val repos = RepoService(discoverClient, discoverStore, scope)
	/** Release lists for the Hide root modules (HMA-OSS, Play Integrity Fork), and which of them have an update. */
	val hideUpdates = HideUpdates(shell, HideReleaseFeed(plainClient, File(app.cacheDir, "hide")))
	val feed = UpdateFeed(engine, repos, discoverStore, discoverClient, scope).also {
		it.addSource("Hide root", hideUpdates.updates, expectedSha256 = { url -> hideUpdates.assetFor(url)?.sha256 })
	}
	val releases = ReleaseService(
		plainClient, File(app.cacheDir, "engines"), PackageManagerApkSigners(app),
		channel = { if (updateChannel == UpdateChannel.BETA) EnginesChannel.BETA else EnginesChannel.STABLE }
	)

	/** Engine and framework releases that are installed and wait for a reboot; the Engines cards and Home read it. */
	val pendingInstalls = PendingInstalls(File(stateDir, "pending-installs.txt"))

	/** Set once the saved update lists are loaded; Home trusts the module-update count from then on. */
	private val feedLoaded = CompletableDeferred<Unit>()

	/** Opens once Home's own root-shell reads are done: start-up work that uses the shell waits for it ([awaitHomeData]). */
	private val homeDataIn = CompletableDeferred<Unit>()

	/**
	 * Home's data, for the life of the process. Built on first use; [warmUp] (from the activity) starts its first read
	 * before any screen exists. It starts from the last saved snapshot, in [stateDir].
	 */
	private val homeStore = HomeSnapshotStore(File(stateDir, "home-snapshot.json"))

	val home: HomeRepository by lazy {
		HomeRepository(
			engine, framework, shell,
			checks = { setup.run() },
			managerHooks = { xposedEnv.findManagerScopes().getOrNull()?.map { it.module } },
			latestRelease = ::latestEngineRelease,
			pendingVersion = { pendingInstalls.versionFor(engine.id) },
			moduleUpdates = feed.updates.map { it.size }.distinctUntilChanged(),
			moduleUpdatesReady = feedLoaded,
			appVersion = BuildConfig.VERSION_NAME,
			store = homeStore,
			scope = scope,
			onVisibleData = { homeDataIn.complete(Unit) },
			trace = StartupTrace::mark
		)
	}

	init {
		ioScope.launch {
			settings.flow.collect {
				dns.enabled = it.dnsOverHttps
				randomizeNames = it.randomizeOutputNames
				updateChannel = it.updateChannel
				downloadDir = it.downloadDir
				val on = it.rootUseNotice != RootUseNotice.OFF
				if (on != rootUseOn) {
					rootUseOn = on
					launch { syncHelper() }
				}
			}
		}
		WebUi.shellProvider = { shell }
	}

	// ---- Feature environments ----

	/** The list pane width, kept in Settings. Seeded from the settings read at start, so the first frame is already right. */
	val paneSizes: PaneSizeStore = object : PaneSizeStore {
		override val fraction: StateFlow<Float?> = settings.flow.map { it.listPaneFraction }.stateIn(ioScope, SharingStarted.Eagerly, startup.listPaneFraction)
		override suspend fun save(fraction: Float?) { settings.update { it.copy(listPaneFraction = fraction) } }
	}

	private val modulesSnapshot = SnapshotFile(File(stateDir, "modules-snapshot.json"), ModulesSnapshot.serializer(), ioScope)
	private val rootSnapshot = SnapshotFile(File(stateDir, "root-snapshot.json"), RootSnapshot.serializer(), ioScope)
	private val bridgeSnapshot = SnapshotFile(File(stateDir, "bridge-snapshot.json"), BridgeSnapshot.serializer(), ioScope)
	private val bridgeSettingsFile = SnapshotFile(File(stateDir, "bridge-settings.json"), BridgeSettings.serializer(), ioScope)

	/** What the user chose in Hardware bridge; the helper and the system hooks read a copy of it on the device. */
	@Volatile private var bridgeSettings: BridgeSettings = (bridgeSettingsFile.cached ?: BridgeSettings()).withNewKinds()

	val modules: ModulesViewModel by lazy {
		ModulesViewModel(
			engine, framework, audit, app.cacheDir, scope,
			callbacks = ModulesCallbacks(
				onOpenWebUi = { id -> WebUi.launch(app, id) },
				onOpenScope = { pkg -> navigator.open(Dest.SCOPE, pkg) },
				onInstallResult = ::onInstallResult,
				onInstallStarted = { id -> feed.installStarted(id) },
				onInstallFinished = { id, ok, reason ->
					scope.launch {
						feed.installFinished(id, ok, reason)
						if (ok) hideUpdates.refresh()
					}
				},
			),
			updates = feed.updates,
			fetcher = ZipFetcher { id, update, dest -> discover.artifacts.fetch(id, update, dest) },
			appLabel = { pkg -> runCatching { app.packageManager.getApplicationInfo(pkg, 0).loadLabel(app.packageManager).toString() }.getOrNull() },
			initial = modulesSnapshot.cached,
			onSnapshot = modulesSnapshot::save,
		)
	}

	val rootEnv: RootEnvironment by lazy {
		RootEnvironment(
			engine, audit, apps, PackageSigners(app.packageManager),
			saveText = { name, text -> scope.launch { pickers?.save(name, text) } },
			authenticate = {
				!settings.flow.first().requireAuthForGrants || pickers?.authenticate("Confirm root access change") == true
			},
			initial = rootSnapshot.cached,
			onSnapshot = rootSnapshot::save,
			noticeOff = settings.flow.map { it.rootUseNoticeOffUids }.distinctUntilChanged(),
			setNotice = { uid, on ->
				settings.update { s -> s.copy(rootUseNoticeOffUids = if (on) s.rootUseNoticeOffUids - uid else s.rootUseNoticeOffUids + uid) }
			},
			onOpenHide = { navigator.open(Dest.HIDE) },
			onOpenBridge = { navigator.open(Dest.BRIDGE) },
			icon = { pkg -> xposedEnv.hints.icon(pkg) }
		)
	}

	val xposedEnv: XposedEnvironment by lazy {
		XposedEnvironment(
			framework, apps, audit,
			callbacks = XposedCallbacks(
				onSoftReboot = if (engine.capabilities.contains(Capability.REBOOT_SOFT)) {
					{ scope.launch { reboot(RebootTarget.SOFT, "xposed") } }
				} else null
			),
			hints = PackageXposedHints(app.packageManager)
		)
	}

	val discover: DiscoverEnvironment by lazy {
		DiscoverEnvironment(
			engine, shell, audit, discoverStore, repos, feed, discoverClient, app.cacheDir,
			onInstallZip = { zip, name, moduleId ->
				modules.enqueueInstall(listOf(ZipSource(name, moduleId = moduleId) { dest ->
					withContext(Dispatchers.IO) {
						runCatching { zip.copyTo(dest, overwrite = true); Outcome.unit }
							.getOrElse { Outcome.Err(OpError.Failed(it.message ?: "Could not copy the zip")) }
					}
				}))
			},
			framework = framework,
			apkInspector = PackageManagerApkInspector(app),
			openUrl = ::openUrl,
			onOpenConsole = { navigator.selectTab(Dest.MODULES) },
			onXposedInstalled = { pkg -> navigator.open(Dest.SCOPE, pkg) }
		)
	}

	val enginesEnv: EnginesEnvironment by lazy {
		EnginesEnvironment(
			engine, framework, registry.catalog, releases, audit,
			pickImage = { pickers?.pickImage() },
			authenticate = { pickers?.authenticate("Confirm boot image change") == true },
			health = ShellHealthProbe(shell)::read,
			exporter = AndroidImageExporter(app, folder = { downloadDir }, randomize = { randomizeNames }, token = ::randomToken),
			pending = pendingInstalls,
			onOpenSettings = { id -> navigator.open(if (id == framework.id) Dest.XPOSED_SETTINGS else Dest.ENGINE_SETTINGS) },
			onOpenLogs = { id -> navigator.open(if (id == framework.id) Dest.XPOSED_LOGS else Dest.ENGINE_LOGS) }
		)
	}

	val hideEnv: HideEnvironment by lazy {
		HideEnvironment(
			engine, shell, apps, audit, hideUpdates, app.packageName,
			onInstallModule = ::installHideModule,
			onOpenDenyList = { navigator.open(Dest.DENYLIST) },
			onOpenEngines = { navigator.open(Dest.ENGINES) },
			openUrl = ::openUrl
		)
	}

	val bridgeEnv: BridgeEnvironment by lazy {
		BridgeEnvironment(
			shell, framework, app.packageName,
			settings = bridgeSettings,
			saveSettings = { next -> bridgeSettings = next; bridgeSettingsFile.save(next) },
			installedPackages = { installedBridgePackages() },
			onOpenSetup = { navigator.open(Dest.SETUP) },
			initial = bridgeSnapshot.cached,
			onSnapshot = bridgeSnapshot::save
		)
	}

	private fun installedBridgePackages(): Set<String> = net.nateshome.rootmanager.feature.bridge.KNOWN_BROWSERS
		.map { it.packageName }.filter { pkg -> runCatching { app.packageManager.getPackageInfo(pkg, 0) }.isSuccess }.toSet()

	// ---- Actions shared by screens ----

	/**
	 * A zip the Hide root screen asked for, into [dest] through the shared download cache. The store already holds
	 * the published digest of every Hide update it offered (a mismatch is refused, a missing one waits for the
	 * user), but a release the screen installs fresh was never offered, so its published SHA-256 is checked here
	 * too: the check the screen showed the user. The screen is the step that showed the fingerprint.
	 */
	private suspend fun fetchZip(id: String, update: Update, dest: File): Outcome<Unit> {
		val fetched = discover.artifacts.fetch(id, update, dest, confirmHere = true)
		if (fetched !is Outcome.Ok) return fetched
		val want = hideUpdates.assetFor(update.url)?.sha256 ?: return fetched
		val got = withContext(Dispatchers.IO) { MessageDigest.getInstance("SHA-256").digest(dest.readBytes()).joinToString("") { "%02x".format(it) } }
		if (got.equals(want, ignoreCase = true)) return fetched
		dest.delete()
		return Outcome.Err(OpError.Failed("The download does not match the checksum published with the release"))
	}

	/** The user confirmed a Hide root module in its card: download, check the digest, and install it in the Modules console. */
	private fun installHideModule(url: String, name: String) {
		val release = hideUpdates.assetFor(url)
		val update = Update("", release?.version.orEmpty(), url)
		modules.enqueueInstall(listOf(ZipSource(name) { dest -> fetchZip("hide-${name.lowercase().replace(' ', '-')}", update, dest) }))
		navigator.selectTab(Dest.MODULES)
	}


	fun openUrl(url: String) {
		app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
	}

	/** Reboots and writes the audit entry. */
	suspend fun reboot(target: RebootTarget, source: String): Outcome<Unit> {
		val result = engine.reboot(target)
		audit.append(AuditEntry(System.currentTimeMillis(), source, "reboot", target.name.lowercase(), ok = result.isOk))
		return result
	}

	/**
	 * What the install console's one primary next step does ([kind] is "module", "xposed" or "engine"; [key] the
	 * module id, package name or engine id): an Xposed module opens its Apps (scope) picker to turn it on; a root
	 * module or an engine reboots to apply.
	 */
	fun onInstallResult(kind: String, key: String) {
		if (kind == "xposed") navigator.open(Dest.SCOPE, key) else scope.launch { reboot(RebootTarget.SYSTEM, "install") }
	}

	/** Gives the su prompt another chance after a refusal: libsu keeps the failed shell until it is closed. */
	private suspend fun retryRoot(): Boolean = withContext(Dispatchers.IO) {
		Shell.getCachedShell()?.takeIf { !it.isRoot }?.close()
		shell.isRootAvailable()
	}

	/**
	 * Keeps the helper module in step with the engine: writes `ask.conf` from the engine's refused
	 * log and rewrites the remembered-deny markers. Quiet without root or before the helper exists.
	 */
	suspend fun syncHelper() {
		if (!shell.isRootAvailable()) return
		// The bridge's list of devices and browsers: the helper and the system hooks read it from the device.
		shell.run(BridgeCommands.write(BridgeFiles.CONFIG, BridgeConfig.of(bridgeSettings).render()))
		if (helper.status().getOrNull() == HelperStatus.NOT_INSTALLED) return
		val conf = engine.refusedLogSpec?.toAskConf(app.packageName) ?: return
		helper.writeConf(conf.copy(rootUse = rootUseOn))
		denySync.sync()
		quietOwnGrant(engine, app.applicationInfo.uid)
	}

	/** The helper's settings for [HelperModule.install]; null when the engine has no refused-attempt log. */
	fun helperConf() = engine.refusedLogSpec?.toAskConf(app.packageName)?.copy(rootUse = rootUseOn)

	/** Starts reading Home now, so fresh values are on their way before the first screen is drawn. */
	fun warmUp() {
		StartupTrace.mark("warm-up")
		home.refresh()
	}

	/** Waits for Home's own reads (at most [HOME_WAIT_MILLIS]), so other start-up work does not queue ahead of them on the root shell. */
	suspend fun awaitHomeData() {
		withTimeoutOrNull(HOME_WAIT_MILLIS) { homeDataIn.await() }
	}

	/**
	 * Everything that can wait until Home has its data: the saved update lists, the helper's settings, the orphan
	 * sweep (each touches the root shell), then the update checks (network), every half hour while the app is open.
	 */
	suspend fun runDeferredStartup() {
		awaitHomeData()
		StartupTrace.mark("deferred start-up work begins")
		feed.loadSaved()
		feedLoaded.complete(Unit)
		syncHelper()
		orphanSweeper.sweep("app start")
		refreshUpdatesWhileOpen()
	}

	/** Update checks while the app is open: a refresh now, then every half hour. */
	private suspend fun refreshUpdatesWhileOpen() {
		while (true) {
			feed.refresh()
			hideUpdates.refresh()
			delay(REFRESH_MILLIS)
		}
	}

	/** A newer release of the engine than the installed one, from the release list (cached by HTTP; short wait). */
	private suspend fun latestEngineRelease(): LatestRelease? {
		val entry = registry.entry(engine.id) ?: return null
		val latest = withTimeoutOrNull(8_000) { releases.feed(entry).latest } ?: return null
		return LatestRelease(latest.version, latest.asset.url)
	}

	private fun randomToken(): String {
		val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
		return String(CharArray(8) { alphabet[Random.nextInt(alphabet.length)] })
	}

	private companion object {
		const val REFRESH_MILLIS = 30 * 60 * 1000L
		const val HOME_WAIT_MILLIS = 6_000L
	}
}
