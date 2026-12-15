package net.nateshome.rootmanager.app.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.nateshome.rootmanager.app.AppGraph
import net.nateshome.rootmanager.core.Brand
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.engine.countAt
import net.nateshome.rootmanager.feature.xposed.findManagerScopes
import net.nateshome.rootmanager.feature.xposed.removeManagerScope
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.feature.engines.TestedRange
import net.nateshome.rootmanager.feature.engines.latest
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.app.BuildConfig

/** Home's data: the engine, the framework, modules, grants and the attention list. */
class HomeViewModel(private val graph: AppGraph) : ViewModel() {
	private val _state = MutableStateFlow<Loadable<HomeData>>(Loadable.Loading)
	val state: StateFlow<Loadable<HomeData>> = _state.asStateFlow()

	private val _message = MutableStateFlow<String?>(null)
	val message: StateFlow<String?> = _message.asStateFlow()

	fun dismissMessage() = _message.update { null }

	/** Reads everything again. The old data stays on screen until the new data is there. */
	fun refresh() {
		viewModelScope.launch { _state.value = load() }
	}

	/** Takes this app out of [module]'s Xposed scope, then reads Home again. */
	fun removeManagerHook(module: String) {
		viewModelScope.launch {
			val result = graph.xposedEnv.removeManagerScope(module)
			if (result is Outcome.Err) _message.value = "Could not remove the hook: ${result.error.message}"
			_state.value = load()
		}
	}

	fun reboot(target: RebootTarget) {
		viewModelScope.launch {
			val result = graph.reboot(target, "home")
			if (result is Outcome.Err) _message.value = "Could not reboot: ${result.error.message}"
		}
	}

	private suspend fun load(): Loadable<HomeData> = coroutineScope {
		val engine = graph.engine
		val checks = async { graph.setup.run() }
		val rootGranted = graph.shell.isRootAvailable()
		val status: EngineStatus = if (!rootGranted) {
			EngineStatus.NotInstalled
		} else when (val s = engine.status()) {
			is Outcome.Ok -> s.value
			is Outcome.Err -> if (s.error is OpError.NoRoot) EngineStatus.NotInstalled else return@coroutineScope Loadable.Error(s.error.message)
		}
		val modules = if (rootGranted) engine.modules().getOrNull().orEmpty() else emptyList()
		// A failed read is "unavailable", never an empty table; expired rows are not counted as allowed.
		val grantCounts = if (rootGranted) engine.grants().getOrNull()?.countAt(System.currentTimeMillis() / 1000) else null
		val managerHooks = if (rootGranted) graph.xposedEnv.findManagerScopes().getOrNull()?.map { it.module }.orEmpty() else emptyList()
		val framework = if (rootGranted) graph.framework.status().getOrNull() else null
		val update = if (status.installed) engineUpdate(status) else null
		val updates = graph.feed.updates.value.size
		val allChecks = checks.await()
		Loadable.Ready(
			HomeData(
				engineName = engine.displayName,
				engine = status,
				engineUpdate = update,
				capabilities = engine.capabilities,
				frameworkName = graph.framework.displayName,
				framework = framework,
				modules = modules,
				moduleUpdateCount = updates,
				grantCounts = grantCounts,
				managerHooks = managerHooks,
				appVersion = BuildConfig.VERSION_NAME,
				attention = HomeAttention.build(
					engine.displayName, rootGranted, update, updates, modules, allChecks,
					rebootPending = graph.pendingInstalls.versionFor(engine.id) != null
				),
				rootGranted = rootGranted
			)
		)
	}

	/** A newer release of the engine than the installed one, from the release list (cached; short wait). */
	private suspend fun engineUpdate(status: EngineStatus): Update? {
		val entry = graph.registry.entry(graph.engine.id) ?: return null
		val latest = withTimeoutOrNull(8_000) { graph.releases.feed(entry).latest } ?: return null
		// An engine installed this boot only applies after a reboot: its card says so, Home does not offer it again.
		val pending = graph.pendingInstalls.versionFor(graph.engine.id)
		val newer = TestedRange.isNewer(latest.version, status.version) && (pending == null || TestedRange.isNewer(latest.version, pending))
		return if (newer) Update(status.version, latest.version, latest.asset.url) else null
	}

	companion object {
		fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory { initializer { HomeViewModel(graph) } }
	}
}
