package net.nateshome.rootmanager.feature.root

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.engine.MountNamespace
import net.nateshome.rootmanager.core.engine.MultiuserMode
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.engine.SuNotification
import net.nateshome.rootmanager.core.engine.supports
import net.nateshome.rootmanager.ui.components.Loadable

/** Values of [SettingKey.ROOT_ACCESS]. */
enum class RootAccess(val raw: Int) { DISABLED(0), APPS_ONLY(1), ADB_ONLY(2), APPS_AND_ADB(3) }

/**
 * Engine settings as shown. [zygiskNeedsReboot] is true once the Zygisk switch no longer matches
 * what is running. Missing engine values read as the engine's defaults (0, root access 3).
 */
data class SettingsData(
	val status: EngineStatus,
	val values: Map<String, Int>,
	val capabilities: Set<Capability>,
	val zygiskNeedsReboot: Boolean = false,
	val hostsCreated: Boolean = false
) {
	val zygisk: Boolean get() = (values[SettingKey.ZYGISK] ?: if (status.zygisk) 1 else 0) != 0
	val denylistEnforced: Boolean get() = status.denylistEnforced
	val rootAccess: RootAccess get() = RootAccess.entries.firstOrNull { it.raw == (values[SettingKey.ROOT_ACCESS] ?: 3) } ?: RootAccess.APPS_AND_ADB
	val multiuser: MultiuserMode get() = MultiuserMode.entries.firstOrNull { it.raw == (values[SettingKey.MULTIUSER_MODE] ?: 0) } ?: MultiuserMode.OWNER_ONLY
	val mountNamespace: MountNamespace get() = MountNamespace.entries.firstOrNull { it.raw == (values[SettingKey.MOUNT_NAMESPACE] ?: 1) } ?: MountNamespace.REQUESTER
	val restrictNew: Boolean get() = (values[SettingKey.SU_RESTRICT] ?: 0) != 0
	val suNotification: SuNotification get() = SuNotification.entries.firstOrNull { it.raw == (values[SettingKey.SU_NOTIFICATION] ?: 2) } ?: SuNotification.STATUS_BAR
}

class SettingsViewModel(
	engine: RootEngine,
	audit: AuditLog,
	clockMillis: () -> Long = System::currentTimeMillis,
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : OpViewModel(engine, audit, "engine", clockMillis, dispatcher) {
	private val _state = MutableStateFlow<Loadable<SettingsData>>(Loadable.Loading)
	val state: StateFlow<Loadable<SettingsData>> = _state.asStateFlow()

	private var zygiskAtStart: Boolean? = null
	private var hostsCreated = false

	init { refresh() }

	fun refresh() {
		scope.launch {
			val status = when (val s = engine.status()) {
				is Outcome.Ok -> s.value
				is Outcome.Err -> { _state.value = Loadable.Error(s.error.message); return@launch }
			}
			val values = if (engine.supports(Capability.SU_SETTINGS) || engine.supports(Capability.ZYGISK)) {
				engine.settings().getOrNull().orEmpty()
			} else emptyMap()
			val data = SettingsData(status, values, engine.capabilities)
			if (zygiskAtStart == null) zygiskAtStart = data.zygisk
			_state.value = Loadable.Ready(
				data.copy(zygiskNeedsReboot = data.zygisk != zygiskAtStart || data.zygisk != status.zygisk, hostsCreated = hostsCreated)
			)
		}
	}

	private fun set(key: String, value: Int, action: String, needs: Capability = Capability.SU_SETTINGS) {
		scope.launch {
			if (write(needs, action, key, value.toString()) { engine.setSetting(key, value) }) refresh()
		}
	}

	fun setZygisk(on: Boolean) = set(SettingKey.ZYGISK, if (on) 1 else 0, if (on) "zygisk on" else "zygisk off", Capability.ZYGISK)
	fun setRootAccess(mode: RootAccess) = set(SettingKey.ROOT_ACCESS, mode.raw, "root access ${mode.name.lowercase()}")
	fun setMultiuser(mode: MultiuserMode) = set(SettingKey.MULTIUSER_MODE, mode.raw, "multiuser ${mode.name.lowercase()}")
	fun setMountNamespace(mode: MountNamespace) = set(SettingKey.MOUNT_NAMESPACE, mode.raw, "mount namespace ${mode.name.lowercase()}")
	fun setRestrictNew(on: Boolean) = set(SettingKey.SU_RESTRICT, if (on) 1 else 0, if (on) "restrict new on" else "restrict new off")
	fun setSuNotification(mode: SuNotification) = set(SettingKey.SU_NOTIFICATION, mode.raw, "su notification ${mode.name.lowercase()}")

	fun setDenylistEnforced(on: Boolean) {
		scope.launch {
			if (write(Capability.DENYLIST, if (on) "denylist enforce on" else "denylist enforce off", "denylist") { engine.setDenylistEnforced(on) }) refresh()
		}
	}

	fun createHosts() {
		scope.launch {
			if (write(Capability.SYSTEMLESS_HOSTS, "systemless hosts", "hosts") { engine.createSystemlessHosts() }) {
				hostsCreated = true
				refresh()
			}
		}
	}

	/** Reboot so a Zygisk change takes effect. */
	fun reboot() {
		scope.launch {
			write(null, "reboot", "system") { engine.reboot(RebootTarget.SYSTEM) }
		}
	}

	companion object {
		private val ALWAYS = Capability.GRANTS // placeholder replaced below

		fun factory(engine: RootEngine, audit: AuditLog, clockMillis: () -> Long = System::currentTimeMillis): ViewModelProvider.Factory =
			viewModelFactory { initializer { SettingsViewModel(engine, audit, clockMillis) } }
	}
}
