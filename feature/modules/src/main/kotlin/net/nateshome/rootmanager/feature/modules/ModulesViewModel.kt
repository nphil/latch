package net.nateshome.rootmanager.feature.modules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.engine.supports
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.XModule
import net.nateshome.rootmanager.core.xposed.XposedFramework
import net.nateshome.rootmanager.ui.components.Loadable
import java.io.File

/**
 * The module lists as last read, kept by the app so the tab opens on them (no loading screen) and refreshes in place.
 * [at] is when they were read (epoch milliseconds).
 */
@Serializable
data class ModulesSnapshot(
	val rootModules: List<Module>,
	val xModules: List<XModule>,
	val scopeCounts: Map<String, Int> = emptyMap(),
	val at: Long,
)

/**
 * The combined module list, the install queue and the console. Everything runs on [scope]
 * (the main thread in the app), so state is only touched from one thread.
 * Writes are appended to [audit] with source `modules`.
 */
class ModulesViewModel(
	private val engine: RootEngine,
	private val framework: XposedFramework?,
	private val audit: AuditLog,
	/** App cache folder; zips are staged under `modules/` and deleted after each install. */
	private val cacheDir: File,
	private val scope: CoroutineScope,
	private val callbacks: ModulesCallbacks = ModulesCallbacks(),
	/** Newer versions of installed root modules, keyed by module id. */
	updates: Flow<Map<String, Update>> = emptyFlow(),
	private val fetcher: ZipFetcher? = null,
	private val appLabel: (String) -> String? = { null },
	private val io: CoroutineDispatcher = Dispatchers.IO,
	private val now: () -> Long = System::currentTimeMillis,
	/** The lists as last read, shown at once until the first fresh read replaces them. */
	initial: ModulesSnapshot? = null,
	/** Called with every successful read, for the app to keep. */
	private val onSnapshot: (ModulesSnapshot) -> Unit = {},
) : ViewModel(scope) {
	private val _state = MutableStateFlow<Loadable<ModulesState>>(Loadable.Loading)
	val state: StateFlow<Loadable<ModulesState>> = _state.asStateFlow()

	private val _console = MutableStateFlow(ConsoleState())
	val console: StateFlow<ConsoleState> = _console.asStateFlow()

	private var rootModules: List<Module> = emptyList()
	private var xModules: List<XModule> = emptyList()
	private var scopeCounts: Map<String, Int> = emptyMap()
	private var updateMap: Map<String, Update> = emptyMap()
	private var filter = ModuleFilter.ALL
	private var changedThisSession = false
	private var message: String? = null
	private var loaded = false
	/** When the lists on screen were read; the age shown if the next read fails. */
	private var readAt = 0L
	private var staleSince: Long? = null
	private var sort = ModuleSort.GROUPED
	private var reverse = false
	private var pinUpdates = false
	private var pinEnabled = false
	private var selection: Set<String> = emptySet()

	private class Work(
		val id: Int,
		val title: String,
		val kind: JobKind,
		val xposedPackage: String?,
		val moduleId: String?,
		val start: suspend (Work) -> Flow<ShellEvent>,
	) {
		val lines = ArrayList<AnsiLine>()
		val decoder = AnsiDecoder()
		var staged: File? = null
		var phase: JobPhase = JobPhase.Queued
		var truncated = false
	}

	private val works = ArrayList<Work>()
	private var nextId = 1
	private var pumping = false

	init {
		if (initial != null) {
			rootModules = initial.rootModules
			xModules = initial.xModules
			scopeCounts = initial.scopeCounts
			readAt = initial.at
			loaded = true
			publish()
		}
		scope.launch { updates.collect { updateMap = it; publish() } }
		refresh()
	}

	fun refresh() {
		scope.launch { load() }
	}

	fun setFilter(f: ModuleFilter) {
		filter = f
		publish()
	}

	fun setSort(s: ModuleSort) { sort = s; publish() }
	fun toggleReverse() { reverse = !reverse; publish() }
	fun setPinUpdates(on: Boolean) { pinUpdates = on; publish() }
	fun setPinEnabled(on: Boolean) { pinEnabled = on; publish() }

	/** Long press on a row: starts selecting with it, or flips it while already selecting. */
	fun toggleSelect(key: String) {
		selection = if (key in selection) selection - key else selection + key
		publish()
	}

	/**
	 * Plain tap on a row. While selecting it flips the row and returns true; otherwise it changes
	 * nothing and returns false, and the caller opens the module. Decided here, not from the last
	 * drawn state, so a tap right after a long press cannot open a page instead.
	 */
	fun tapRow(key: String): Boolean {
		if (selection.isEmpty()) return false
		toggleSelect(key)
		return true
	}

	/** Picks every module the current filter shows. */
	fun selectAll() {
		val shown = (state.value as? Loadable.Ready)?.value?.visible.orEmpty()
		selection = selection + shown.map { it.key }
		publish()
	}

	fun clearSelection() { selection = emptySet(); publish() }

	/** Enables or disables every selected module: root ones one by one, Xposed ones in one call. */
	fun setSelectedEnabled(enabled: Boolean) {
		val picked = (state.value as? Loadable.Ready)?.value?.items.orEmpty().filter { it.key in selection }
		selection = emptySet()
		if (picked.isEmpty()) { publish(); return }
		scope.launch {
			val roots = picked.filter { it.kind == ModuleKind.ROOT }
			val xs = picked.filter { it.kind == ModuleKind.XPOSED }
			var failure: Outcome.Err? = null
			for (m in roots) {
				val r = engine.setModuleEnabled(m.id, enabled)
				if (r is Outcome.Err && failure == null) failure = r
			}
			if (xs.isNotEmpty()) {
				val r = framework?.setModulesEnabled(xs.map { it.id }, enabled) ?: notInstalled()
				if (r is Outcome.Err && failure == null) failure = r
			}
			val verb = if (enabled) "enable" else "disable"
			val r: Outcome<Unit> = failure ?: Outcome.unit
			record("bulk $verb", picked.joinToString(",") { it.id }, r)
			afterWrite(r, needsReboot = roots.isNotEmpty())
		}
	}

	fun dismissMessage() {
		message = null
		publish()
	}

	// ----- list -----

	private suspend fun load() {
		val errors = ArrayList<OpError>()
		val root = engine.modules()
		val x = framework?.modules()
		// A part that could not be read keeps its last value (and the screen says it is old); only an answer replaces it.
		if (root is Outcome.Ok) rootModules = root.value else if (root is Outcome.Err) {
			if (root.error is OpError.Unsupported) rootModules = emptyList() else errors += root.error
		}
		if (x is Outcome.Ok) xModules = x.value else if (x is Outcome.Err) {
			if (x.error is OpError.Unsupported) xModules = emptyList() else errors += x.error
		}
		if (errors.isEmpty()) {
			scopeCounts = if (framework != null && FrameworkCapability.SCOPE in framework.capabilities) {
				xModules.mapNotNull { m -> framework.scope(m.packageName).getOrNull()?.let { m.packageName to it.size } }.toMap()
			} else emptyMap()
		}
		if (errors.isNotEmpty() && !loaded && rootModules.isEmpty() && xModules.isEmpty()) {
			_state.value = Loadable.Error(errors.first().message)
			return
		}
		if (errors.isNotEmpty()) {
			message = errors.first().message
			staleSince = readAt
		} else {
			staleSince = null
			readAt = now()
			onSnapshot(ModulesSnapshot(rootModules, xModules, scopeCounts, readAt))
		}
		loaded = true
		publish()
	}

	private fun publish() {
		if (!loaded) return
		val items = moduleItems(rootModules, xModules, updateMap, appLabel, scopeCounts)
		_state.value = Loadable.Ready(
			ModulesState(
				items = items,
				filter = filter,
				capabilities = engine.capabilities,
				frameworkCapabilities = framework?.capabilities.orEmpty(),
				hasFramework = framework != null && FrameworkCapability.MODULES in framework.capabilities,
				rebootPending = changedThisSession || items.any { it.needsReboot },
				canUpdate = fetcher != null && Capability.MODULE_INSTALL in engine.capabilities,
				canOpenWebUi = callbacks.onOpenWebUi != null,
				canOpenScope = callbacks.onOpenScope != null,
				message = message,
				sort = sort, reverse = reverse, pinUpdates = pinUpdates, pinEnabled = pinEnabled,
				selection = selection.filterTo(HashSet()) { k -> items.any { it.key == k } },
			),
			staleAge = staleSince?.let { ageWords(now() - it) },
		)
	}

	// ----- writes -----

	fun setEnabled(item: ModuleItem, enabled: Boolean) {
		scope.launch {
			val r = when (item.kind) {
				ModuleKind.ROOT -> engine.setModuleEnabled(item.id, enabled)
				ModuleKind.XPOSED -> framework?.setModulesEnabled(listOf(item.id), enabled) ?: notInstalled()
			}
			record(if (enabled) "enable" else "disable", item.id, r)
			afterWrite(r, needsReboot = item.kind == ModuleKind.ROOT)
		}
	}

	/** [removed] true marks the module for removal at next boot; false restores it. */
	fun setRemoved(item: ModuleItem, removed: Boolean) {
		if (item.kind != ModuleKind.ROOT) return
		scope.launch {
			val r = engine.setModuleRemoved(item.id, removed)
			record(if (removed) "remove" else "restore", item.id, r)
			afterWrite(r, needsReboot = true)
		}
	}

	private suspend fun afterWrite(r: Outcome<Unit>, needsReboot: Boolean) {
		if (r is Outcome.Err) message = r.error.message else if (needsReboot) changedThisSession = true
		load()
	}

	private fun notInstalled(): Outcome<Unit> = Outcome.err(OpError.NotInstalled("Xposed framework"))

	private suspend fun record(action: String, target: String, r: Outcome<*>, detail: String = "") {
		val err = (r as? Outcome.Err)?.error?.message
		audit.append(AuditEntry(now(), SOURCE, action, target, err ?: detail, ok = r.isOk))
	}

	fun reboot() {
		callbacks.onReboot?.let { it(); return }
		scope.launch {
			val r = engine.reboot(RebootTarget.SYSTEM)
			record("reboot", "system", r)
			if (r is Outcome.Err) { message = r.error.message; publish() }
		}
	}

	fun openWebUi(item: ModuleItem) {
		if (item.kind == ModuleKind.ROOT && item.hasWebUi) callbacks.onOpenWebUi?.invoke(item.id)
	}

	fun chooseApps(packageName: String) {
		val result = callbacks.onInstallResult
		if (result != null) result("xposed", packageName) else callbacks.onOpenScope?.invoke(packageName)
	}

	fun openScope(item: ModuleItem) {
		if (item.kind == ModuleKind.XPOSED) callbacks.onOpenScope?.invoke(item.id)
	}

	// ----- console jobs -----

	/** Queues one install per zip; they run one after another and the console opens on the first. */
	fun enqueueInstall(zips: List<ZipSource>) {
		if (zips.isEmpty()) return
		if (!engine.supports(Capability.MODULE_INSTALL)) {
			zips.forEach { z -> z.moduleId?.let { callbacks.onInstallFinished?.invoke(it, false, "This root tool cannot install modules") } }
			return
		}
		// An update that is already queued or running is not queued again; one that failed is replaced by the new try.
		val fresh = zips.filter { z -> z.moduleId == null || works.none { it.moduleId == z.moduleId && it.kind == JobKind.INSTALL && !it.phase.finished } }
		works.removeAll { w -> w.phase is JobPhase.Failed && fresh.any { it.moduleId != null && it.moduleId == w.moduleId } }
		if (fresh.isEmpty()) {
			openConsole()
			return
		}
		val first = works.size
		for (z in fresh) {
			z.moduleId?.let { callbacks.onInstallStarted?.invoke(it) }
			addWork(z.name, JobKind.INSTALL, z.xposedPackage, z.moduleId) { w -> stageAndInstall(w, z) }
		}
		_console.update { it.copy(open = true, selected = first.coerceAtMost(works.lastIndex)) }
		pump()
	}

	/** Installs the newer version of [item] from its release feed. */
	fun update(item: ModuleItem) {
		val u = item.update ?: return
		val fetch = fetcher ?: return
		enqueueInstall(listOf(ZipSource(item.name, moduleId = item.id) { dest -> fetch.fetch(item.id, u, dest) }))
	}

	fun runAction(item: ModuleItem) {
		if (item.kind != ModuleKind.ROOT || !item.hasAction || !engine.supports(Capability.MODULE_ACTION)) return
		val first = works.size
		addWork(item.name, JobKind.ACTION, null) { engine.runAction(item.id) }
		_console.update { it.copy(open = true, selected = first) }
		pump()
	}

	private fun addWork(title: String, kind: JobKind, xposedPackage: String?, moduleId: String? = null, start: suspend (Work) -> Flow<ShellEvent>) {
		works += Work(nextId++, title, kind, xposedPackage, moduleId, start)
		publishConsole()
	}

	private suspend fun stageAndInstall(w: Work, zip: ZipSource): Flow<ShellEvent> {
		val dir = File(cacheDir, "modules")
		val file = File(dir, "install-${w.id}.zip")
		w.staged = file
		val r = withContext(io) {
			dir.mkdirs()
			try {
				zip.copyTo(file)
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Outcome.err(OpError.Failed(e.message ?: "Could not read the file"))
			}
		}
		return when (r) {
			is Outcome.Ok -> engine.installModule(file.absolutePath)
			is Outcome.Err -> flowOf(ShellEvent.Line(r.error.message, isError = true), ShellEvent.Exit(1))
		}
	}

	private fun pump() {
		if (pumping) return
		pumping = true
		scope.launch {
			try {
				while (true) run(works.firstOrNull { it.phase == JobPhase.Queued } ?: break)
			} finally {
				pumping = false
			}
			load()
		}
	}

	private suspend fun run(w: Work) {
		w.phase = JobPhase.Running
		_console.update { s -> s.copy(selected = works.indexOf(w).takeIf { it >= 0 } ?: s.selected) }
		publishConsole()
		var code: Int? = null
		var reason: String? = null
		try {
			w.start(w).collect { e ->
				when (e) {
					is ShellEvent.Line -> append(w, e)
					is ShellEvent.Exit -> code = e.code
				}
			}
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			reason = e.message ?: "Failed"
			append(w, ShellEvent.Line(reason, isError = true))
		} finally {
			w.staged?.let { f -> withContext(io) { f.delete() } }
		}
		val ok = code == 0 && reason == null
		w.phase = if (ok) JobPhase.Done else JobPhase.Failed(code, reason)
		if (ok && w.kind == JobKind.INSTALL) changedThisSession = true
		publishConsole()
		if (w.kind == JobKind.INSTALL) w.moduleId?.let { callbacks.onInstallFinished?.invoke(it, ok, if (ok) null else job(w).failure) }
		val action = if (w.kind == JobKind.INSTALL) "install" else "action"
		audit.append(AuditEntry(now(), SOURCE, action, w.title, if (ok) "" else (reason ?: "exit $code"), ok))
	}

	private fun job(w: Work) = ConsoleJob(w.id, w.title, w.kind, w.phase, LinesView(w.lines, w.lines.size), w.xposedPackage, w.moduleId)

	private fun append(w: Work, e: ShellEvent.Line) {
		if (w.lines.size >= MAX_LINES) {
			if (!w.truncated) {
				w.truncated = true
				w.lines += AnsiLine("… output truncated", error = true)
				publishConsole()
			}
			return
		}
		w.lines += w.decoder.decode(e.text, e.isError)
		publishConsole()
	}

	private fun publishConsole() {
		_console.update { s ->
			s.copy(jobs = works.map(::job))
		}
	}

	/**
	 * One "Try again" for everything that failed: each failed install runs again from its own source
	 * (an update re-copies the zip it already downloaded, so nothing is fetched twice).
	 */
	fun retryFailed() {
		val failed = works.filter { it.kind == JobKind.INSTALL && it.phase is JobPhase.Failed }
		if (failed.isEmpty()) return
		for (w in failed) {
			w.lines.clear()
			w.truncated = false
			w.phase = JobPhase.Queued
			w.moduleId?.let { callbacks.onInstallStarted?.invoke(it) }
		}
		_console.update { it.copy(open = true) }
		publishConsole()
		pump()
	}

	fun selectJob(index: Int) {
		_console.update { if (index in it.jobs.indices) it.copy(selected = index) else it }
	}

	fun openConsole() {
		_console.update { if (it.jobs.isEmpty()) it else it.copy(open = true) }
	}

	/** Hides the console. Finished jobs are dropped; running ones keep going and can be reopened. */
	fun closeConsole() {
		if (works.none { !it.phase.finished }) {
			works.clear()
			_console.value = ConsoleState()
		} else {
			_console.update { it.copy(open = false) }
		}
	}

	/** Plain text of the selected job's output, for Save log. */
	fun logText(): String =
		_console.value.current?.lines?.joinToString("\n") { it.text }.orEmpty()

	/** Suggested file name for Save log. */
	fun logFileName(): String {
		val title = _console.value.current?.title.orEmpty().replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_')
		return "${title.ifEmpty { "module" }}.log"
	}

	/** Read-only view of the first [size] lines of an append-only list. */
	private class LinesView(private val src: ArrayList<AnsiLine>, override val size: Int) : AbstractList<AnsiLine>() {
		override fun get(index: Int): AnsiLine {
			if (index !in 0 until size) throw IndexOutOfBoundsException("$index of $size")
			return src[index]
		}
	}

	companion object {
		const val SOURCE = "modules"
		const val MAX_LINES = 20_000

		/** For `ViewModelProvider`. The scope lives until the ViewModel is cleared. */
		fun factory(
			engine: RootEngine,
			framework: XposedFramework?,
			audit: AuditLog,
			cacheDir: File,
			callbacks: ModulesCallbacks = ModulesCallbacks(),
			updates: Flow<Map<String, Update>> = emptyFlow(),
			fetcher: ZipFetcher? = null,
			appLabel: (String) -> String? = { null },
			initial: ModulesSnapshot? = null,
			onSnapshot: (ModulesSnapshot) -> Unit = {},
		): ViewModelProvider.Factory = viewModelFactory {
			initializer {
				ModulesViewModel(
					engine, framework, audit, cacheDir,
					CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
					callbacks, updates, fetcher, appLabel, initial = initial, onSnapshot = onSnapshot,
				)
			}
		}
	}
}

private fun ageWords(millis: Long): String {
	val minutes = millis.coerceAtLeast(0) / 60_000
	return when {
		minutes < 1 -> "just now"
		minutes < 60 -> "$minutes min ago"
		minutes < 60 * 24 -> "${minutes / 60} h ago"
		else -> "${minutes / (60 * 24)} d ago"
	}
}
