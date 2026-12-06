package net.nateshome.rootmanager.feature.xposed

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.core.xposed.supports
import net.nateshome.rootmanager.ui.components.Loadable

data class ScopeState(
	val module: String,
	val moduleLabel: String,
	val rows: List<ScopeRow>,
	val filters: ScopeFilters,
	val selectedCount: Int,
	val added: Int,
	val removed: Int,
	val hasRecommended: Boolean,
	val locked: Boolean,
	/** Null when the framework or app cannot auto-add; otherwise the current switch. */
	val autoAdd: Boolean?,
	val applying: Boolean = false,
	val message: String? = null,
) {
	val dirty: Boolean get() = added + removed > 0
}

/**
 * The scope picker for one module. Ticks build a draft; [apply] writes it in one call and marks a
 * soft reboot as pending. Every write is appended to the audit log.
 */
class ScopeViewModel(
	private val env: XposedEnvironment,
	private val module: String,
	private val scope: CoroutineScope,
) : ViewModel(scope) {
	private val _state = MutableStateFlow<Loadable<ScopeState>>(Loadable.Loading)
	val state: StateFlow<Loadable<ScopeState>> = _state.asStateFlow()

	private val backup = XposedBackup(env.framework)
	private var apps: List<AppInfo> = emptyList()
	private var saved: Set<ScopeEntry> = emptySet()
	private var draft: Set<ScopeEntry> = emptySet()
	private var touched: Set<ScopeEntry> = emptySet()
	private var filters = ScopeFilters()
	private var context = ScopeContext()
	private var label = module
	private var autoAdd: Boolean? = null
	private var applying = false
	private var message: String? = null

	init { refresh() }

	fun refresh() {
		scope.launch {
			val fw = env.framework
			if (!fw.supports(FrameworkCapability.SCOPE)) {
				_state.value = Loadable.Error("Scopes are not supported by ${fw.displayName}")
				return@launch
			}
			val entries = when (val r = fw.scope(module)) {
				is Outcome.Ok -> r.value
				is Outcome.Err -> { _state.value = Loadable.Error(r.error.message); return@launch }
			}
			apps = env.apps.load()
			label = apps.firstOrNull { it.packageName == module }?.label ?: module
			saved = entries.toSet()
			draft = saved
			touched = emptySet()
			val hints = env.hints
			context = ScopeContext(
				recommended = hints.recommendedScope(module).orEmpty().toSet(),
				staticScope = hints.isStaticScope(module),
				modulePackages = fw.modules().getOrNull().orEmpty().map { it.packageName }.toSet(),
				isGame = hints::isGame,
				systemTarget = fw.supports(FrameworkCapability.SCOPE_SYSTEM_TARGET),
			)
			autoAdd = hints.autoAdd(module)
			publish()
		}
	}

	private fun publish() {
		val rows = scopeRows(apps, saved, draft, touched, filters, context)
		_state.value = Loadable.Ready(
			ScopeState(
				module = module, moduleLabel = label, rows = rows, filters = filters,
				selectedCount = draft.size, added = (draft - saved).size, removed = (saved - draft).size,
				hasRecommended = context.recommended.isNotEmpty(), locked = context.locked,
				autoAdd = autoAdd, applying = applying, message = message,
			),
		)
	}

	private fun edit(change: () -> Unit) { change(); publish() }

	fun setQuery(q: String) = edit { filters = filters.copy(query = q) }
	fun setHideSystem(on: Boolean) = edit { filters = filters.copy(hideSystem = on) }
	fun setHideGames(on: Boolean) = edit { filters = filters.copy(hideGames = on) }
	fun setHideModules(on: Boolean) = edit { filters = filters.copy(hideModules = on) }
	fun setRecommendedOnly(on: Boolean) = edit { filters = filters.copy(recommendedOnly = on) }
	fun setSort(s: ScopeSort) = edit { filters = filters.copy(sort = s) }
	fun toggleReverse() = edit { filters = filters.copy(reverse = !filters.reverse) }
	fun dismissMessage() = edit { message = null }

	fun toggle(entry: ScopeEntry) = edit {
		if (entry.packageName !in context.recommended && context.locked) return@edit
		touched = touched + entry
		draft = if (entry in draft) draft - entry else draft + entry
	}

	private fun visible(): List<ScopeEntry> =
		(_state.value as? Loadable.Ready)?.value?.rows?.map { it.entry }.orEmpty()

	fun selectVisible() = edit {
		val v = visible().filter { !context.locked || it.packageName in context.recommended }
		draft = draft + v
	}

	fun clearVisible() = edit {
		val v = visible().toSet()
		touched = touched + (draft intersect v)
		draft = draft - v
	}

	/** Ticks every installed app the module recommends (and the framework, when it asks for it). */
	fun useRecommended() = edit {
		val wanted = context.recommended
		val picks = apps.filter { !it.isCore && it.packageName in wanted }.map { ScopeEntry(it.packageName, it.uid / 100_000) }
		val framework = if (context.systemTarget && ScopeEntry.FRAMEWORK_PACKAGE in wanted) listOf(ScopeEntry.FRAMEWORK) else emptyList()
		draft = draft + picks + framework
	}

	fun discard() = edit { draft = saved }

	/** Writes the draft as the module's whole scope. */
	fun apply() {
		if (applying || draft == saved) return
		val added = (draft - saved).size
		val removed = (saved - draft).size
		applying = true
		publish()
		scope.launch {
			val r = env.framework.setScope(module, draft.toList())
			env.record("set scope", module, r, "+$added -$removed")
			applying = false
			if (r is Outcome.Ok) {
				saved = draft
				env.markChanged()
			} else message = r.errorOrNull()?.message
			publish()
		}
	}

	fun setAutoAdd(on: Boolean) {
		scope.launch {
			val r = env.hints.setAutoAdd(module, on)
			env.record("auto-add " + if (on) "on" else "off", module, r)
			if (r is Outcome.Ok) autoAdd = on else message = r.errorOrNull()?.message
			publish()
		}
	}

	fun backupFileName(): String = "$module-scope.json"

	/** The saved scope as JSON text for the system "create document" dialog. */
	suspend fun exportJson(): String? = when (val r = backup.exportScope(module)) {
		is Outcome.Ok -> r.value
		is Outcome.Err -> { message = r.error.message; publish(); null }
	}

	/** Writes a backup file over the module's scope. */
	fun importJson(text: String) {
		scope.launch {
			val parsed = backup.parseScope(module, text)
			val r = parsed.let {
				when (it) {
					is Outcome.Ok -> env.framework.setScope(module, it.value).also { w -> if (w is Outcome.Ok) { draft = it.value.toSet(); saved = draft; touched = emptySet() } }
					is Outcome.Err -> it
				}
			}
			env.record("restore scope", module, r)
			if (r is Outcome.Ok) env.markChanged() else message = r.errorOrNull()?.message
			publish()
		}
	}
}
