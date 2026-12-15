package net.nateshome.rootmanager.feature.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditEntry
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** The public Xposed module catalogue: browse, search, and install an APK as root. */
class XposedStoreViewModel(
	private val env: DiscoverEnvironment,
	private val scope: CoroutineScope
) : ViewModel() {
	private val entries = MutableStateFlow<List<XModuleEntry>>(emptyList())
	private val installedPackages = MutableStateFlow<Set<String>?>(null)
	private val query = MutableStateFlow("")
	private val sort = MutableStateFlow(XSort.UPDATED)
	private val loading = MutableStateFlow(false)
	private val error = MutableStateFlow<String?>(null)
	private val loaded = MutableStateFlow(false)
	private val selected = MutableStateFlow<String?>(null)
	private val busy = MutableStateFlow<Map<String, XInstall>>(emptyMap())
	private var loadJob: Job? = null

	val state: StateFlow<XposedStoreUi> = combine(
		entries, installedPackages, combine(query, sort, selected) { q, s, sel -> Triple(q, s, sel) },
		combine(loading, error, loaded) { l, e, d -> Triple(l, e, d) }, busy
	) { all, installed, (q, s, sel), (isLoading, err, isLoaded), working ->
		val rows = all.filter { matches(it, q) }
			.let { list ->
				when (s) {
					XSort.UPDATED -> list.sortedByDescending { it.latestReleaseTime.orEmpty() }
					XSort.NAME -> list.sortedBy { it.title.lowercase() }
					XSort.STARS -> list.sortedByDescending { it.stargazerCount ?: 0 }
				}
			}
			.map { XRow(it, installed?.contains(it.name) == true) }
		XposedStoreUi(rows, q, s, isLoading, err, isLoaded, sel, working, installed != null)
	}.stateIn(scope, SharingStarted.Eagerly, XposedStoreUi())

	/** Loads the catalogue the first time the tab is shown. */
	fun ensureLoaded() {
		if (!loaded.value && !loading.value) load(false)
	}

	fun load(force: Boolean = true) {
		if (loading.value) return
		loading.value = true
		error.value = null
		loadJob = scope.launch {
			try {
				when (val r = env.xposedRepo.load(force)) {
					is Outcome.Ok -> {
						entries.value = r.value
						loaded.value = true
					}
					is Outcome.Err -> error.value = r.error.message
				}
				refreshInstalled()
			} finally {
				loading.value = false
			}
		}
	}

	private suspend fun refreshInstalled() {
		val fw = env.framework ?: return
		(fw.modules() as? Outcome.Ok)?.let { r -> installedPackages.value = r.value.map { it.packageName }.toSet() }
	}

	fun setQuery(text: String) {
		query.value = text
	}

	fun setSort(value: XSort) {
		sort.value = value
	}

	fun select(packageName: String?) {
		selected.value = packageName
	}

	private val locks = ConcurrentHashMap<String, Mutex>()

	/**
	 * Downloads the newest APK (an intact earlier download of it is reused), checks it is the app that was
	 * selected, and installs it with root `pm install`. The file is removed once installed or refused; when the
	 * install itself fails it stays, so "Try again" starts at the install, not at the download.
	 */
	fun install(packageName: String) {
		val entry = entries.value.firstOrNull { it.name == packageName } ?: return
		val asset = entry.apk ?: return
		val url = asset.downloadUrl ?: return
		if (busy.value[packageName].let { it is XInstall.Downloading || it is XInstall.Installing }) return
		busy.update { it + (packageName to XInstall.Downloading(0, asset.size)) }
		scope.launch {
			val file = ArtifactCache.file(File(env.downloadDir, "xposed"), packageName, entry.version, url, "apk")
			val got = fetchVerified(env.apkDownloader, file, url, locks) { done, total -> busy.update { it + (packageName to XInstall.Downloading(done, total)) } }
			var detail = ""
			var keep = false
			val result = when (got) {
				is Outcome.Err -> got
				is Outcome.Ok -> {
					// What was downloaded must be the app that was selected, signed, and the same bytes that get installed.
					val identity = withContext(Dispatchers.IO) { env.apkInspector.inspect(file) }
					val refusal = XposedApkCheck.verify(entry, entry.release, identity)
					if (identity != null) detail = XposedApkCheck.describe(identity, got.value.sha256)
					val intact = withContext(Dispatchers.IO) { ZipDownloader.sha256Hex(file) == got.value.sha256 }
					when {
						refusal != null -> Outcome.Err(OpError.Failed(refusal))
						!intact -> Outcome.Err(OpError.Failed("The downloaded file changed; it was not installed"))
						else -> {
							busy.update { it + (packageName to XInstall.Installing) }
							env.xposedInstaller.install(file).also { keep = it is Outcome.Err }
						}
					}
				}
			}
			if (!keep) withContext(Dispatchers.IO) { ArtifactCache.discard(file) }
			val ok = result is Outcome.Ok
			val failure = (result as? Outcome.Err)?.error?.message
			env.audit.append(
				AuditEntry(
					env.clockMillis(), SOURCE, "install xposed module", packageName,
					listOfNotNull(detail.takeIf { it.isNotEmpty() }, failure).joinToString("; "), ok
				)
			)
			busy.update { it + (packageName to if (ok) XInstall.Done else XInstall.Failed((result as Outcome.Err).error.message)) }
			if (ok) refreshInstalled()
		}
	}

	/** After an install: lead the user on to turning the module on and choosing its apps. */
	fun chooseApps(packageName: String) = env.onXposedInstalled(packageName)

	fun openUrl(url: String) {
		if (Urls.parse(url, env.policy) != null) env.openUrl(url)
	}

	private fun matches(e: XModuleEntry, q: String): Boolean {
		val t = q.trim()
		return t.isEmpty() || e.title.contains(t, true) || e.name.contains(t, true) || e.summary.orEmpty().contains(t, true)
	}

	override fun onCleared() {
		scope.coroutineContext[Job]?.cancel()
	}

	companion object {
		const val SOURCE = "discover"

		fun factory(env: DiscoverEnvironment): ViewModelProvider.Factory = viewModelFactory {
			initializer { XposedStoreViewModel(env, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
		}
	}
}
