package net.nateshome.rootmanager.feature.xposed

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.core.xposed.supports
import net.nateshome.rootmanager.ui.components.Loadable

/** Why an enabled module may not be doing anything, from data the framework gives us. */
enum class ModuleHint {
	/** Enabled but scoped to no app, so it hooks nothing. */
	NO_SCOPE,

	/** Enabled but its app is not installed any more. */
	NOT_INSTALLED,

	/** The module log has an error line naming it. */
	LOG_ERROR,
}

data class XModuleItem(
	val packageName: String,
	val label: String,
	val enabled: Boolean,
	/** Apps in the module's scope; null when the framework cannot list scopes. */
	val scopeCount: Int?,
	val hint: ModuleHint? = null,
	/** The newest log error naming this module, for [ModuleHint.LOG_ERROR]. */
	val hintDetail: String = "",
)

data class XposedModulesState(
	val items: List<XModuleItem>,
	val query: String = "",
	val message: String? = null,
)

/** The Xposed module list: enable and disable, with a hint for enabled modules that do nothing. */
class XposedModulesViewModel(
	private val env: XposedEnvironment,
	private val scope: CoroutineScope,
) : ViewModel(scope) {
	private val _state = MutableStateFlow<Loadable<XposedModulesState>>(Loadable.Loading)
	val state: StateFlow<Loadable<XposedModulesState>> = _state.asStateFlow()

	private var items: List<XModuleItem> = emptyList()
	private var query = ""
	private var message: String? = null

	init { refresh() }

	fun refresh() {
		scope.launch {
			val fw = env.framework
			if (!fw.supports(FrameworkCapability.MODULES)) {
				_state.value = Loadable.Error("Modules are not supported by ${fw.displayName}")
				return@launch
			}
			val modules = when (val r = fw.modules()) {
				is Outcome.Ok -> r.value
				is Outcome.Err -> { _state.value = Loadable.Error(r.error.message); return@launch }
			}
			val apps = env.apps.load()
			val installed = apps.map { it.packageName }.toSet()
			val labels = apps.associate { it.packageName to it.label }
			val log = if (fw.supports(FrameworkCapability.LOG_READ)) fw.readLog(LogKind.MODULES).getOrNull().orEmpty() else emptyList()
			items = modules.map { m ->
				val count = if (fw.supports(FrameworkCapability.SCOPE)) fw.scope(m.packageName).getOrNull()?.size else null
				val error = log.lastOrNull { m.packageName in it && ERROR.containsMatchIn(it) }
				val hint = when {
					!m.enabled -> null
					installed.isNotEmpty() && m.packageName !in installed -> ModuleHint.NOT_INSTALLED
					count == 0 -> ModuleHint.NO_SCOPE
					error != null -> ModuleHint.LOG_ERROR
					else -> null
				}
				XModuleItem(
					m.packageName, labels[m.packageName] ?: m.packageName, m.enabled, count, hint,
					if (hint == ModuleHint.LOG_ERROR) error!!.substringAfter("] ").trim() else "",
				)
			}.sortedBy { it.label.lowercase() }
			publish()
		}
	}

	private fun publish() {
		val q = query.trim()
		val shown = if (q.isEmpty()) items else items.filter { it.label.contains(q, true) || it.packageName.contains(q, true) }
		_state.value = Loadable.Ready(XposedModulesState(shown, query, message))
	}

	fun setQuery(q: String) { query = q; publish() }
	fun dismissMessage() { message = null; publish() }

	fun setEnabled(packageName: String, enabled: Boolean) {
		scope.launch {
			val r = env.framework.setModulesEnabled(listOf(packageName), enabled)
			env.record(if (enabled) "enable module" else "disable module", packageName, r)
			if (r is Outcome.Ok) {
				env.markChanged()
				refresh()
			} else {
				message = r.errorOrNull()?.message
				publish()
			}
		}
	}

	private companion object {
		val ERROR = Regex("""\bE/""")
	}
}
