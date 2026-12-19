package net.nateshome.rootmanager.feature.bridge

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.ui.components.Loadable

/** Everything the screen shows once a read has finished. */
data class BridgeData(
	val settings: BridgeSettings,
	val browsers: List<Browser>,
	val helper: HelperCheck,
	val hook: HookCheck,
	/** What the module says about each system hook; empty until it has started. */
	val hooks: List<HookStatus>,
	val recent: List<RecentDevice>,
	/** Listed devices plugged in right now. */
	val attached: Int,
	/** When this was read, in epoch seconds: "2 min ago" counts from it. */
	val readAt: Long
) {
	/** Turned-on device types, in screen order. */
	val types: List<DeviceKind> get() = DeviceKind.entries.filter { it in settings.types }

	/** The hooks that are not doing their job, once the module is running: the screen names each one. */
	val hookProblems: List<HookStatus> get() = if (hook == HookCheck.ACTIVE) hooks.filter { !it.healthy } else emptyList()

	/** True when a hook a flashing device cannot do without is not working. */
	val coreBroken: Boolean get() = hookProblems.any { it.id in HookIds.CORE }

	/** True when a plugged-in listed device would be served: the helper and the hooks are running and a type and a browser are on. */
	val ready: Boolean get() = helper == HelperCheck.READY && hook == HookCheck.ACTIVE && !coreBroken && types.isNotEmpty() && settings.browsers.isNotEmpty()
}

data class BridgeState(
	val data: Loadable<BridgeData> = Loadable.Loading,
	val message: String? = null
)

/** State and actions of the Hardware bridge screen. Settings are kept by the app, then written to the device for the helper and the hooks. */
class BridgeViewModel(
	private val env: BridgeEnvironment,
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {
	private val scope = CoroutineScope(SupervisorJob() + dispatcher)
	private var settings = env.settings
	private var events: List<BridgeEvent> = env.initial?.events.orEmpty()
	private var helper = env.initial?.helper ?: HelperCheck.MISSING
	private var hook = env.initial?.hook ?: HookCheck.OFF
	private var hooks = env.initial?.hooks.orEmpty()
	private var attached = env.initial?.attached ?: 0
	private var onDevice: String? = null
	private var readAt = env.initial?.at ?: 0L
	private var hookEnabled: Boolean? = null

	private val _state = MutableStateFlow(BridgeState(if (env.initial == null) Loadable.Loading else Loadable.Ready(build())))
	val state: StateFlow<BridgeState> = _state.asStateFlow()

	init { refresh() }

	/** Waits for every started action. For tests. */
	internal suspend fun settle() {
		while (true) {
			val pending = scope.coroutineContext[Job]!!.children.toList()
			if (pending.isEmpty()) return
			pending.joinAll()
		}
	}

	override fun onCleared() = scope.cancel()

	private fun build() = BridgeData(
		settings,
		KNOWN_BROWSERS.filter { it.packageName == BridgeSettings.DEFAULT_BROWSER || it.packageName in env.installedPackages() || it.packageName in settings.browsers },
		helper, hook, hooks,
		recentDevices(events, BridgeConfig.of(settings)),
		attached,
		readAt / 1000
	)

	private fun publish() = _state.update { it.copy(data = Loadable.Ready(build())) }

	fun consumeMessage() = _state.update { it.copy(message = null) }

	/** The full read: the device's files, the module's state in Vector, and the config written if it is not there yet. */
	fun refresh() {
		scope.launch { read(withFramework = true) }
	}

	/** The cheap read for coming back to the screen and for the live list: the device's files only. */
	fun reload() {
		scope.launch { read(withFramework = false) }
	}

	private suspend fun read(withFramework: Boolean) {
		val r = env.shell.run(BridgeCommands.read)
		if (!r.isSuccess) {
			_state.update {
				val old = it.data
				it.copy(data = if (old is Loadable.Ready) old.copy(staleAge = agoText((env.clockMillis() - readAt) / 1000)) else Loadable.Error("Root access is needed to read the device"))
			}
			return
		}
		val reading = BridgeCommands.parse(r.stdout)
		helper = reading.helper
		hooks = reading.hooks
		attached = reading.attached
		events = reading.events
		onDevice = reading.config.trim()
		val framework = if (withFramework || hookEnabled == null) checkHook() else hookEnabled
		hookEnabled = framework
		hook = when {
			framework != true -> HookCheck.OFF
			reading.alive == BridgeFiles.HOOK_REVISION -> HookCheck.ACTIVE
			else -> HookCheck.RESTART
		}
		syncConfig()
		readAt = env.clockMillis()
		publish()
		env.onSnapshot(BridgeSnapshot(events.takeLast(SNAPSHOT_EVENTS), helper, hook, attached, readAt, hooks))
	}

	/** True when this app is a turned-on Xposed module with the system scope; null when Vector cannot be asked. */
	private suspend fun checkHook(): Boolean? {
		val own = env.ownPackage
		val module = (env.framework.modules() as? Outcome.Ok)?.value?.firstOrNull { it.packageName == own } ?: return false
		if (!module.enabled) return false
		val scope = (env.framework.scope(own) as? Outcome.Ok)?.value ?: return null
		return scope.any { it.isFramework }
	}

	private suspend fun syncConfig() {
		val want = BridgeConfig.of(settings).render().trim()
		if (onDevice == want) return
		if (env.writeConfig(settings)) onDevice = want else _state.update { it.copy(message = "Could not save the settings to the device") }
	}

	private fun change(next: BridgeSettings) {
		if (next == settings) return
		settings = next
		env.saveSettings(next)
		publish()
		scope.launch { syncConfig() }
	}

	fun setType(kind: DeviceKind, on: Boolean) = change(settings.copy(types = if (on) settings.types + kind else settings.types - kind))

	fun setBrowser(pkg: String, on: Boolean) = change(settings.copy(browsers = if (on) settings.browsers + pkg else settings.browsers - pkg))

	/** Adds a device the user picked from the list: its vendor and product id join the listed devices. */
	fun add(device: RecentDevice) {
		if (settings.custom.any { it.id == device.id }) return
		change(settings.copy(custom = settings.custom + CustomDevice(device.id, device.name)))
	}

	fun remove(id: UsbId) = change(settings.copy(custom = settings.custom.filterNot { it.id == id }))

	/** Turns on this app as an Xposed module and gives it the system scope. A restart finishes it. */
	fun turnOnHooks() {
		scope.launch {
			val own = env.ownPackage
			val on = env.framework.setModulesEnabled(listOf(own), true)
			val scoped = if (on is Outcome.Ok) env.framework.addScope(own, listOf(ScopeEntry.FRAMEWORK)) else on
			if (scoped is Outcome.Err) _state.update { it.copy(message = "Could not turn it on: ${scoped.error.message}") }
			read(withFramework = true)
		}
	}

	companion object {
		private const val SNAPSHOT_EVENTS = 60

		fun factory(env: BridgeEnvironment): ViewModelProvider.Factory = viewModelFactory { initializer { BridgeViewModel(env) } }
	}
}
