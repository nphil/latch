package net.nateshome.rootmanager.app.home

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
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.feature.xposed.removeManagerScope

/** Home's data comes from the process-wide [HomeRepository], which may already be reading when this exists. */
class HomeViewModel(private val graph: AppGraph) : ViewModel() {
	private val repo = graph.home

	/** The last known Home at once (never "Loading"), updated in place as fresh reads arrive. */
	val ui: StateFlow<HomeUi> = repo.ui

	private val _message = MutableStateFlow<String?>(null)
	val message: StateFlow<String?> = _message.asStateFlow()

	fun dismissMessage() = _message.update { null }

	/** Reads everything again. The old data stays on screen until the new data is there. */
	fun refresh() = repo.refresh()

	/** Takes this app out of [module]'s Xposed scope, then reads Home again. */
	fun removeManagerHook(module: String) {
		viewModelScope.launch {
			val result = graph.xposedEnv.removeManagerScope(module)
			if (result is Outcome.Err) _message.value = "Could not remove the hook: ${result.error.message}"
			repo.refresh(force = true)
		}
	}

	fun reboot(target: RebootTarget) {
		viewModelScope.launch {
			val result = graph.reboot(target, "home")
			if (result is Outcome.Err) _message.value = "Could not reboot: ${result.error.message}"
		}
	}

	companion object {
		fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory { initializer { HomeViewModel(graph) } }
	}
}
