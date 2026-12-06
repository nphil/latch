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
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.supports
import net.nateshome.rootmanager.ui.components.Loadable

enum class DenySort { NAME, PACKAGE, INSTALLED, UPDATED }

data class DenyProcess(val name: String, val checked: Boolean)

/** One app in the DenyList. [checkedCount] of its [processes] are hidden from. */
data class DenyRow(val app: AppInfo, val processes: List<DenyProcess>) {
	val checkedCount: Int get() = processes.count { it.checked }
	val allChecked: Boolean get() = processes.isNotEmpty() && checkedCount == processes.size
}

data class DenyListState(
	val rows: List<DenyRow> = emptyList(),
	val query: String = "",
	val showSystem: Boolean = false,
	val showCore: Boolean = false,
	val sort: DenySort = DenySort.NAME,
	val reverse: Boolean = false
)

/** The hide-from-app list: filter, sort, and switch whole apps or single processes. */
class DenyListViewModel(
	engine: RootEngine,
	audit: AuditLog,
	private val installed: InstalledApps,
	clockMillis: () -> Long = System::currentTimeMillis,
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : OpViewModel(engine, audit, "denylist", clockMillis, dispatcher) {
	private val _state = MutableStateFlow<Loadable<DenyListState>>(Loadable.Loading)
	val state: StateFlow<Loadable<DenyListState>> = _state.asStateFlow()

	private var apps: List<AppInfo> = emptyList()
	private var entries: Set<DenyEntry> = emptySet()
	private var query = ""
	private var showSystem = false
	private var showCore = false
	private var sort = DenySort.NAME
	private var reverse = false

	init { refresh() }

	fun refresh() {
		scope.launch {
			if (!engine.supports(Capability.DENYLIST)) {
				_state.value = Loadable.Error("The DenyList is not supported by this engine")
				return@launch
			}
			apps = installed.load()
			when (val r = engine.denyList()) {
				is Outcome.Ok -> { entries = r.value.toSet(); publish() }
				is Outcome.Err -> _state.value = Loadable.Error(r.error.message)
			}
		}
	}

	fun setQuery(q: String) { query = q; publish() }
	fun setShowSystem(on: Boolean) { showSystem = on; publish() }
	fun setShowCore(on: Boolean) { showCore = on; publish() }
	fun setSort(by: DenySort) { sort = by; publish() }
	fun setReverse(on: Boolean) { reverse = on; publish() }

	private fun processesOf(app: AppInfo) = app.processes.ifEmpty { listOf(app.packageName) }

	private fun publish() {
		val rows = apps.map { app -> DenyRow(app, processesOf(app).map { DenyProcess(it, DenyEntry(app.packageName, it) in entries) }) }
			.filter { row ->
				val a = row.app
				val visible = row.checkedCount > 0 || ((showSystem || !a.isSystem) && (showCore || !a.isCore))
				visible && a.matches(query)
			}
		val comparator: Comparator<DenyRow> = when (sort) {
			DenySort.NAME -> compareBy { it.app.label.lowercase() }
			DenySort.PACKAGE -> compareBy { it.app.packageName }
			DenySort.INSTALLED -> compareBy { it.app.installTime }
			DenySort.UPDATED -> compareBy { it.app.updateTime }
		}
		val sorted = rows.sortedWith(if (reverse) comparator.reversed() else comparator)
		// Hidden apps stay on top, as the reference does.
		val ordered = sorted.filter { it.checkedCount > 0 } + sorted.filter { it.checkedCount == 0 }
		_state.value = Loadable.Ready(DenyListState(ordered, query, showSystem, showCore, sort, reverse))
	}

	/** Hide from every process of [app], or from none. */
	fun setApp(app: AppInfo, on: Boolean) {
		scope.launch {
			val targets = processesOf(app).map { DenyEntry(app.packageName, it) }.filter { (it in entries) != on }
			for (e in targets) setEntry(e, on)
			publish()
		}
	}

	fun setProcess(app: AppInfo, process: String, on: Boolean) {
		scope.launch {
			setEntry(DenyEntry(app.packageName, process), on)
			publish()
		}
	}

	private suspend fun setEntry(entry: DenyEntry, on: Boolean) {
		val ok = write(Capability.DENYLIST, if (on) "hide" else "unhide", entry.process, entry.packageName) {
			if (on) engine.addDeny(entry) else engine.removeDeny(entry)
		}
		if (ok) entries = if (on) entries + entry else entries - entry
	}

	companion object {
		fun factory(
			engine: RootEngine,
			audit: AuditLog,
			installed: InstalledApps,
			clockMillis: () -> Long = System::currentTimeMillis
		): ViewModelProvider.Factory = viewModelFactory {
			initializer { DenyListViewModel(engine, audit, installed, clockMillis) }
		}
	}
}
