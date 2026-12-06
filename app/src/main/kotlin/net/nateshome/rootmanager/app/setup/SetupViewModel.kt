package net.nateshome.rootmanager.app.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.app.AppGraph
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.ui.components.Loadable

/** The setup checks and their fixes. Every fix is written to the audit log and the checks are read again after it. */
class SetupViewModel(private val graph: AppGraph) : ViewModel() {
	private val _state = MutableStateFlow<Loadable<List<SetupCheck>>>(Loadable.Loading)
	val state: StateFlow<Loadable<List<SetupCheck>>> = _state.asStateFlow()

	private val _extras = MutableStateFlow(SetupExtras())
	val extras: StateFlow<SetupExtras> = _extras.asStateFlow()

	fun refresh() {
		viewModelScope.launch { _state.value = Loadable.Ready(graph.setup.run()) }
	}

	fun fix(check: SetupCheck) {
		viewModelScope.launch {
			_extras.update { it.copy(busy = check.id, message = null) }
			when (check.fix) {
				Fix.INSTALL_HELPER -> installHelper(check)
				Fix.REQUEST_NOTIFICATIONS -> {
					val granted = graph.pickers?.requestNotifications() == true
					_extras.update { it.copy(message = if (granted) "Notifications allowed" else "Notifications are still off") }
				}
				Fix.NONE -> Unit
				Fix.ROOT_COMMAND, Fix.ASK_ROOT -> {
					val result = graph.setup.fix(check.id)
					graph.audit.append(AuditEntry(System.currentTimeMillis(), "setup", "fix", check.title, result.message, result.ok))
					_extras.update { it.copy(message = "${check.title}: ${result.message}") }
				}
			}
			_extras.update { it.copy(busy = null) }
			refresh()
		}
	}

	private suspend fun installHelper(check: SetupCheck) {
		val conf = graph.helperConf()
		if (conf == null) {
			_extras.update { it.copy(message = "This root tool does not log refused requests, so the helper cannot work with it.") }
			return
		}
		val lines = ArrayList<String>()
		var exit = -1
		graph.helper.install(conf).collect { event ->
			when (event) {
				is ShellEvent.Line -> { lines += event.text; _extras.update { it.copy(console = lines.toList()) } }
				is ShellEvent.Exit -> exit = event.code
			}
		}
		val ok = exit == 0
		graph.audit.append(AuditEntry(System.currentTimeMillis(), "setup", "install helper", check.title, ok = ok))
		_extras.update {
			it.copy(message = if (ok) "Helper installed. It starts at the next boot." else "Helper install failed (exit $exit)")
		}
		if (ok) graph.syncHelper()
	}

	companion object {
		fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory { initializer { SetupViewModel(graph) } }
	}
}
