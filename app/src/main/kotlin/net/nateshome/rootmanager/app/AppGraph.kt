package net.nateshome.rootmanager.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Stable
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.adapter.magisk.MagiskEngine
import net.nateshome.rootmanager.adapter.magisk.MagiskScripts
import net.nateshome.rootmanager.adapter.vector.VectorFramework
import net.nateshome.rootmanager.app.setup.AndroidDeviceFacts
import net.nateshome.rootmanager.app.setup.SetupChecker
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.data.Settings
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.RootEngine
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
import net.nateshome.rootmanager.core.data.UpdateChannel
import net.nateshome.rootmanager.feature.engines.ReleaseService
import net.nateshome.rootmanager.feature.engines.UpdateChannel as EnginesChannel
import net.nateshome.rootmanager.feature.engines.ShellHealthProbe
import net.nateshome.rootmanager.feature.modules.ModulesCallbacks
import net.nateshome.rootmanager.feature.modules.ModulesViewModel
import net.nateshome.rootmanager.feature.modules.ZipFetcher
import net.nateshome.rootmanager.feature.modules.ZipSource
import net.nateshome.rootmanager.feature.root.RootEnvironment
import net.nateshome.rootmanager.feature.webui.WebUi
import net.nateshome.rootmanager.feature.xposed.XposedCallbacks
import net.nateshome.rootmanager.feature.xposed.XposedEnvironment
import okhttp3.OkHttpClient
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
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
	private val startup: AppSettings = runBlocking(Dispatchers.IO) { settings.flow.first() }

	@Volatile
	private var randomizeNames = startup.randomizeOutputNames

	@Volatile
	private var downloadDir = startup.downloadDir

	@Volatile
	private var updateChannel = startup.updateChannel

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
	private val denySync = DenySyncEngine(rawEngine, shell)
	private val rawFramework: XposedFramework = if (demo) FakeFramework() else VectorFramework(shell)

	val registry = PluginRegistry().also {
		it.register(denySync)
		it.register(rawFramework)
	}

	/** The engine in use: the one named in settings, else the first registered. Only Magisk exists today. */
	val engine: RootEngine = registry.engines.firstOrNull { it.id == startup.activeEngineId } ?: registry.engines.first()
	val framework: XposedFramework = registry.frameworks.first()

	val orphanSweeper = OrphanSweeper(engine, shell, audit)
	val helper = HelperModule(engine, shell, { app.assets.open(HelperState.ASSET_NAME) }, File(app.cacheDir, "helper"))

	val setup = SetupChecker(shell, AndroidDeviceFacts(app), helper::status, askForRoot = ::retryRoot)

	private val discoverStore = DiscoverStore(PreferenceDataStoreFactory.create(scope = ioScope) { File(stateDir, "discover.preferences_pb") })
	val repos = RepoService(discoverClient, discoverStore, scope)
	val feed = UpdateFeed(engine, repos, discoverStore, discoverClient, scope)
	val releases = ReleaseService(
		plainClient, File(app.cacheDir, "engines"), PackageManagerApkSigners(app),
		channel = { if (updateChannel == UpdateChannel.BETA) EnginesChannel.BETA else EnginesChannel.STABLE }
	)

	init {
		ioScope.launch {
			settings.flow.collect {
				dns.enabled = it.dnsOverHttps
				randomizeNames = it.randomizeOutputNames
				updateChannel = it.updateChannel
				downloadDir = it.downloadDir
			}
		}
		WebUi.shellProvider = { shell }
	}

	// ---- Feature environments ----

	val modules: ModulesViewModel by lazy {
		ModulesViewModel(
			engine, framework, audit, app.cacheDir, scope,
			callbacks = ModulesCallbacks(
				onOpenWebUi = { id -> WebUi.launch(app, id) },
				onOpenScope = { pkg -> navigator.open(Dest.SCOPE, pkg) },
				onBrowse = { navigator.open(Dest.DISCOVER) },
				onInstallResult = ::onInstallResult,
			),
			updates = feed.updates,
			fetcher = ZipFetcher { url, dest -> discover.downloader.fetch(url, dest) },
			appLabel = { pkg -> runCatching { app.packageManager.getApplicationInfo(pkg, 0).loadLabel(app.packageManager).toString() }.getOrNull() },
		)
	}

	val rootEnv: RootEnvironment by lazy {
		RootEnvironment(
			engine, audit, apps, PackageSigners(app.packageManager),
			saveText = { name, text -> scope.launch { pickers?.save(name, text) } },
			authenticate = {
				!settings.flow.first().requireAuthForGrants || pickers?.authenticate("Confirm root access change") == true
			}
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
			onInstallZip = { zip, name ->
				modules.enqueueInstall(listOf(ZipSource(name) { dest ->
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
			exporter = AndroidImageExporter(app, folder = { downloadDir }, randomize = { randomizeNames }, token = ::randomToken)
		)
	}

	// ---- Actions shared by screens ----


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
		if (helper.status().getOrNull() == HelperStatus.NOT_INSTALLED) return
		val conf = engine.refusedLogSpec?.toAskConf(app.packageName) ?: return
		helper.writeConf(conf)
		denySync.sync()
	}

	/** The helper's settings for [HelperModule.install]; null when the engine has no refused-attempt log. */
	fun helperConf() = engine.refusedLogSpec?.toAskConf(app.packageName)

	/** Update checks while the app is open: the saved result first, then a refresh every half hour. */
	suspend fun refreshUpdatesWhileOpen() {
		feed.loadSaved()
		while (true) {
			feed.refresh()
			delay(REFRESH_MILLIS)
		}
	}

	private fun randomToken(): String {
		val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
		return String(CharArray(8) { alphabet[Random.nextInt(alphabet.length)] })
	}

	private companion object {
		const val REFRESH_MILLIS = 30 * 60 * 1000L
	}
}
