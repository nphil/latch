package net.nateshome.rootmanager.feature.root

import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.apps.InstalledApps
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.ui.components.Loadable

data class PickerState(
	val query: String = "",
	val showSystem: Boolean = false,
	/** Apps without a grant that match the search, by name. */
	val apps: List<AppInfo> = emptyList()
)

/** Pick an app to give root. Apps that already have a grant row are left out. */
class GrantPickerViewModel(
	engine: RootEngine,
	audit: AuditLog,
	private val installed: InstalledApps,
	clockMillis: () -> Long = System::currentTimeMillis,
	private val authenticate: suspend () -> Boolean = { true },
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : OpViewModel(engine, audit, "root", clockMillis, dispatcher) {
	private val _state = MutableStateFlow<Loadable<PickerState>>(Loadable.Loading)
	val state: StateFlow<Loadable<PickerState>> = _state.asStateFlow()

	private var all: List<AppInfo> = emptyList()
	private var query = ""
	private var showSystem = false

	init { refresh() }

	fun refresh() {
		scope.launch {
			val granted = engine.grants().getOrNull()?.map { it.uid }?.toSet().orEmpty()
			all = installed.load().filter { it.uid !in granted }
			publish()
		}
	}

	fun setQuery(q: String) { query = q; publish() }
	fun setShowSystem(on: Boolean) { showSystem = on; publish() }

	private fun publish() {
		_state.value = Loadable.Ready(
			PickerState(
				query, showSystem,
				all.filter { (showSystem || !it.isSystem) && it.matches(query) }.sortedBy { it.label.lowercase() }
			)
		)
	}

	/** Allow [app]; [onDone] runs after the grant is stored. */
	fun grant(app: AppInfo, onDone: () -> Unit = {}) {
		scope.launch {
			if (!authenticate()) return@launch
			val sameUid = all.filter { it.uid == app.uid }.map { it.packageName }.ifEmpty { listOf(app.packageName) }
			val ok = write(Capability.GRANTS, "grant", app.uid.toString(), app.packageName) {
				engine.setGrant(Grant(app.uid, sameUid, Policy.ALLOW))
			}
			if (ok) {
				all = all.filter { it.uid != app.uid }
				publish()
				onDone()
			}
		}
	}

	companion object {
		fun factory(
			engine: RootEngine,
			audit: AuditLog,
			installed: InstalledApps,
			clockMillis: () -> Long = System::currentTimeMillis,
			authenticate: suspend () -> Boolean = { true }
		): ViewModelProvider.Factory = viewModelFactory {
			initializer { GrantPickerViewModel(engine, audit, installed, clockMillis, authenticate) }
		}
	}
}
