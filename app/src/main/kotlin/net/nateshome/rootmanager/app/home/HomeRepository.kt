package net.nateshome.rootmanager.app.home

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.nateshome.rootmanager.app.setup.SetupCheck
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.engine.GrantCounts
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.engine.countAt
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.xposed.FrameworkStatus
import net.nateshome.rootmanager.core.xposed.XposedFramework
import net.nateshome.rootmanager.feature.engines.TestedRange
import net.nateshome.rootmanager.feature.engines.ageText
import net.nateshome.rootmanager.ui.components.Loadable

/** The newest engine release the release list names. */
class LatestRelease(val version: String, val url: String)

/** Everything the Home screen draws: the data (never "Loading") and what is still going on behind it. */
data class HomeUi(val state: Loadable<HomeData>, val progress: HomeProgress = HomeProgress())

/**
 * Home's data, kept for the life of the process so the first read can start before the screen exists.
 *
 * - [ui] starts, synchronously, as the last saved [HomeSnapshot] (or placeholders on the very first run).
 * - [refresh] reads the parts on their own and publishes each one as it arrives: engine, framework, modules
 *   and root access together (the shell runs them one after another anyway), then the setup checks; the release
 *   list (network, started at once) and the Xposed hook scan (slow, last) never hold the rest up.
 * - A part that cannot be read keeps its last value and is reported as old ([Loadable.Ready.staleAge]); it is
 *   never shown as current. With nothing to keep, the engine part shows the error, the others say "unavailable".
 * - [onVisibleData] runs once the shell work behind the visible data is done: the moment other start-up work may
 *   use the shared root shell.
 */
class HomeRepository(
	private val engine: RootEngine,
	private val framework: XposedFramework,
	private val shell: RootShell,
	private val checks: suspend () -> List<SetupCheck>,
	/** Modules whose Xposed scope hooks this app; null when it could not be read. */
	private val managerHooks: suspend () -> List<String>?,
	private val latestRelease: suspend () -> LatestRelease?,
	private val pendingVersion: () -> String?,
	/** How many module updates are known; only trusted once [moduleUpdatesReady] is done. */
	private val moduleUpdates: Flow<Int>,
	private val moduleUpdatesReady: Deferred<Unit>,
	private val appVersion: String,
	private val store: HomeSnapshotStore,
	private val scope: CoroutineScope,
	private val clockMillis: () -> Long = System::currentTimeMillis,
	private val onVisibleData: () -> Unit = {},
	private val trace: (String) -> Unit = {}
) {
	private data class Sections(
		val engine: Stamped<EngineRead>? = null,
		val engineUpdate: Stamped<Update?>? = null,
		val framework: Stamped<FrameworkStatus?>? = null,
		val modules: Stamped<List<Module>>? = null,
		val grants: Stamped<GrantCounts?>? = null,
		val hooks: List<String> = emptyList(),
		val checks: List<SetupCheck>? = null,
		val rebootPending: Boolean = false,
		val moduleUpdates: Int? = null,
		val cachedModuleUpdates: Int = 0,
		val cachedAttention: List<Attention> = emptyList(),
		/** Read from the device in this process. */
		val fresh: Set<HomeSection> = emptySet(),
		/** The last read failed; the value shown is from an earlier read. */
		val failed: Set<HomeSection> = emptySet(),
		/** The last read failed and there is no value to show. */
		val unavailable: Set<HomeSection> = emptySet(),
		val engineError: String? = null,
		val refreshing: Boolean = false
	) {
		fun stamp(s: HomeSection): Long? = when (s) {
			HomeSection.ENGINE -> engine?.at
			HomeSection.FRAMEWORK -> framework?.at
			HomeSection.MODULES -> modules?.at
			HomeSection.GRANTS -> grants?.at
		}
	}

	private val lock = Any()
	private var sections = initial()
	private val _ui = MutableStateFlow(compose(sections))
	val ui: StateFlow<HomeUi> = _ui.asStateFlow()

	private var job: Job? = null
	private var again = false
	private val saveLock = Mutex()

	init {
		// Once the update lists are loaded their size is the live count; until then the saved one stands.
		scope.launch {
			moduleUpdatesReady.await()
			moduleUpdates.collect { n -> mutate { it.copy(moduleUpdates = n) }; persist() }
		}
	}

	/**
	 * Reads everything again. A read already running is joined; with [force] (after a change that Home must show)
	 * another one follows it.
	 */
	fun refresh(force: Boolean = false) {
		synchronized(lock) {
			if (job?.isActive == true) {
				if (force) again = true
				return
			}
			job = scope.launch {
				try {
					load()
				} finally {
					val rerun = synchronized(lock) { job = null; again.also { again = false } }
					if (rerun) refresh()
				}
			}
		}
	}

	private fun initial(): Sections {
		val c = store.cached?.takeIf { it.engineName == engine.displayName && it.frameworkName == framework.displayName } ?: return Sections()
		return Sections(
			engine = c.engine, engineUpdate = c.engineUpdate, framework = c.framework, modules = c.modules, grants = c.grants,
			cachedModuleUpdates = c.moduleUpdateCount, cachedAttention = c.attention
		)
	}

	private fun mutate(f: (Sections) -> Sections) = synchronized(lock) {
		sections = f(sections)
		_ui.value = compose(sections)
	}

	private fun persist() {
		scope.launch { saveLock.withLock { snapshot()?.let { store.save(it) } } }
	}

	private fun snapshot(): HomeSnapshot? {
		val s = synchronized(lock) { sections }
		if (s.engine == null) return null
		return HomeSnapshot(
			engineName = engine.displayName, frameworkName = framework.displayName,
			engine = s.engine, engineUpdate = s.engineUpdate, framework = s.framework, modules = s.modules, grants = s.grants,
			moduleUpdateCount = s.moduleUpdates ?: s.cachedModuleUpdates, attention = attention(s)
		)
	}

	// ---- reading ----

	private suspend fun load() {
		mutate { it.copy(refreshing = true) }
		trace("home refresh started")
		// The release list is network and the hook scan is slow: both run on the long-lived scope, so the read
		// (and the next refresh) never waits for them.
		val latest = scope.async { try { latestRelease() } catch (e: CancellationException) { throw e } catch (e: Exception) { null } }
		val installed = CompletableDeferred<EngineStatus?>()
		scope.launch { readUpdate(installed, latest) }
		try {
			coroutineScope {
				val parts = listOf(
					async { readEngine().also { installed.complete(it) } },
					async { readFramework() },
					async { readGrants() },
					async { readModules() }
				)
				parts.awaitAll()
				trace("home engine, framework, modules and access read")
				persist()
				readChecks()
			}
		} finally {
			installed.complete(null)
			mutate { it.copy(refreshing = false) }
		}
		persist()
		trace("home data complete")
		onVisibleData()
		scope.launch { readHooks() }
	}

	private suspend fun guarded(section: HomeSection, body: suspend () -> Unit) {
		try {
			body()
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			failed(section, e.message ?: "Could not be read")
		}
	}

	private fun failed(section: HomeSection, message: String) = mutate { s ->
		val has = s.stamp(section) != null
		when {
			has -> s.copy(failed = s.failed + section)
			section == HomeSection.ENGINE -> s.copy(engineError = message)
			else -> s.copy(unavailable = s.unavailable + section)
		}
	}

	private suspend fun readEngine(): EngineStatus? {
		var result: EngineStatus? = null
		guarded(HomeSection.ENGINE) {
			val granted = shell.isRootAvailable()
			trace("root shell ready, granted=$granted")
			val status = if (!granted) {
				EngineStatus.NotInstalled
			} else when (val r = engine.status()) {
				is Outcome.Ok -> r.value
				is Outcome.Err -> if (r.error is OpError.NoRoot) EngineStatus.NotInstalled else null.also { failed(HomeSection.ENGINE, r.error.message) }
			}
			if (status != null) {
				result = status
				val at = clockMillis()
				mutate {
					it.copy(
						engine = Stamped(EngineRead(status, granted), at), fresh = it.fresh + HomeSection.ENGINE, engineError = null,
						failed = it.failed - HomeSection.ENGINE, unavailable = it.unavailable - HomeSection.ENGINE
					)
				}
				trace("engine read: ${status.version.ifEmpty { "not installed" }}")
			}
		}
		return result
	}

	private suspend fun readFramework() = guarded(HomeSection.FRAMEWORK) {
		val value: FrameworkStatus? = if (!shell.isRootAvailable()) null else when (val r = framework.status()) {
			is Outcome.Ok -> r.value
			// No framework running is an answer, not a failure.
			is Outcome.Err -> if (r.error.meansAbsent()) null else { failed(HomeSection.FRAMEWORK, r.error.message); return@guarded }
		}
		val at = clockMillis()
		mutate {
			it.copy(
				framework = Stamped(value, at), fresh = it.fresh + HomeSection.FRAMEWORK,
				failed = it.failed - HomeSection.FRAMEWORK, unavailable = it.unavailable - HomeSection.FRAMEWORK
			)
		}
		trace("framework read: ${value?.version ?: "none"}")
	}

	private suspend fun readModules() = guarded(HomeSection.MODULES) {
		val value: List<Module> = if (!shell.isRootAvailable()) emptyList() else when (val r = engine.modules()) {
			is Outcome.Ok -> r.value
			is Outcome.Err -> if (r.error is OpError.Unsupported) emptyList() else { failed(HomeSection.MODULES, r.error.message); return@guarded }
		}
		val at = clockMillis()
		mutate {
			it.copy(
				modules = Stamped(value, at), fresh = it.fresh + HomeSection.MODULES,
				failed = it.failed - HomeSection.MODULES, unavailable = it.unavailable - HomeSection.MODULES
			)
		}
		trace("modules read: ${value.size}")
	}

	private suspend fun readGrants() = guarded(HomeSection.GRANTS) {
		val at = clockMillis()
		// A failed read is "unavailable", never an empty table; expired rows are not counted as allowed.
		val value: GrantCounts? = if (!shell.isRootAvailable()) null else when (val r = engine.grants()) {
			is Outcome.Ok -> r.value.countAt(at / 1000)
			is Outcome.Err -> if (r.error is OpError.Unsupported) null else { failed(HomeSection.GRANTS, r.error.message); return@guarded }
		}
		mutate {
			it.copy(
				grants = Stamped(value, at), fresh = it.fresh + HomeSection.GRANTS,
				failed = it.failed - HomeSection.GRANTS, unavailable = it.unavailable - HomeSection.GRANTS
			)
		}
		trace("access read")
	}

	/** Compares the engine's release list (already being fetched) with the installed engine, once that is known. */
	private suspend fun readUpdate(status: Deferred<EngineStatus?>, latest: Deferred<LatestRelease?>) {
		val installed = status.await() ?: return
		val update: Update? = if (!installed.installed) {
			null
		} else {
			val release = latest.await() ?: return // offline: the saved answer stands
			// An engine installed this boot only applies after a reboot: its card says so, Home does not offer it again.
			val pending = pendingVersion()
			val newer = TestedRange.isNewer(release.version, installed.version) && (pending == null || TestedRange.isNewer(release.version, pending))
			if (newer) Update(installed.version, release.version, release.url) else null
		}
		val at = clockMillis()
		mutate { it.copy(engineUpdate = Stamped(update, at)) }
		trace("engine release list read")
		persist()
	}

	private suspend fun readChecks() {
		val list = try { checks() } catch (e: CancellationException) { throw e } catch (e: Exception) { return }
		val reboot = pendingVersion() != null
		mutate { it.copy(checks = list, rebootPending = reboot) }
		trace("setup checks read")
	}

	private suspend fun readHooks() {
		if (sections.engine?.value?.rootGranted == false) return mutate { it.copy(hooks = emptyList()) }
		val found = try { managerHooks() } catch (e: CancellationException) { throw e } catch (e: Exception) { null } ?: return
		mutate { it.copy(hooks = found) }
		trace("hook scan read")
	}

	// ---- what the screen draws ----

	private fun attention(s: Sections): List<Attention> {
		val read = s.engine?.value
		val settled = s.fresh + s.unavailable
		val list = s.checks
		// Rebuilt from real reads only once its inputs are in; until then the saved list stands.
		if (read == null || list == null || HomeSection.ENGINE !in s.fresh || HomeSection.MODULES !in settled) return s.cachedAttention
		return HomeAttention.build(
			engine.displayName, read.rootGranted, update(s, read.status), s.moduleUpdates ?: s.cachedModuleUpdates,
			s.modules?.value.orEmpty(), list, s.rebootPending
		)
	}

	/** The saved offer only counts while it is for the engine version that is installed. */
	private fun update(s: Sections, status: EngineStatus): Update? =
		s.engineUpdate?.value?.takeIf { status.installed && it.current == status.version }

	private fun compose(s: Sections): HomeUi {
		if (s.engine == null && s.engineError != null) return HomeUi(Loadable.Error(s.engineError))
		val read = s.engine?.value
		val status = read?.status ?: EngineStatus.NotInstalled
		val data = HomeData(
			engineName = engine.displayName,
			engine = status,
			engineUpdate = update(s, status),
			capabilities = engine.capabilities,
			frameworkName = framework.displayName,
			framework = s.framework?.value,
			modules = s.modules?.value.orEmpty(),
			moduleUpdateCount = s.moduleUpdates ?: s.cachedModuleUpdates,
			grantCounts = s.grants?.value,
			managerHooks = s.hooks,
			appVersion = appVersion,
			attention = attention(s),
			rootGranted = read?.rootGranted ?: true
		)
		val pending = HomeSection.entries.filterTo(HashSet()) { s.stamp(it) == null && it !in s.unavailable }
		val oldest = s.failed.mapNotNull { s.stamp(it) }.minOrNull()
		return HomeUi(Loadable.Ready(data, oldest?.let { ageText(clockMillis(), it) }), HomeProgress(s.refreshing, pending))
	}

	private fun OpError.meansAbsent() = this is OpError.NotInstalled || this is OpError.NotRunning || this is OpError.Unsupported || this is OpError.NoRoot
}
