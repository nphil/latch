package net.nateshome.rootmanager.feature.xposed

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.core.xposed.supports
import net.nateshome.rootmanager.ui.components.Loadable

data class XposedLogsState(
	val kind: LogKind,
	/** Lines after the search filter. */
	val lines: List<String>,
	val total: Int,
	val query: String,
	val wrap: Boolean,
	val canRotate: Boolean,
	val following: Boolean,
	val message: String? = null,
)

/** Framework logs: the modules log and the verbose log, searchable, wrappable, savable, rotatable. */
class XposedLogsViewModel(
	private val env: XposedEnvironment,
	private val scope: CoroutineScope,
	private val maxLines: Int = 5000,
) : ViewModel(scope) {
	private val _state = MutableStateFlow<Loadable<XposedLogsState>>(Loadable.Loading)
	val state: StateFlow<Loadable<XposedLogsState>> = _state.asStateFlow()

	private var kind = LogKind.MODULES
	private var all: List<String> = emptyList()
	private var query = ""
	private var wrap = true
	private var following = false
	private var message: String? = null
	private var job: Job? = null

	init { load() }

	fun select(k: LogKind) { kind = k; load() }
	fun refresh() = load()

	private fun load() {
		job?.cancel()
		val fw = env.framework
		if (!fw.supports(FrameworkCapability.LOG_READ)) {
			_state.value = Loadable.Error("Logs are not supported by ${fw.displayName}")
			return
		}
		_state.value = Loadable.Loading
		all = emptyList()
		following = false
		job = scope.launch {
			if (fw.supports(FrameworkCapability.LOG_FOLLOW)) {
				following = true
				val buffer = ArrayDeque<String>()
				publish()
				fw.followLog(kind).collect { e ->
					when (e) {
						is ShellEvent.Line -> {
							buffer.addLast(e.text)
							if (buffer.size > maxLines) buffer.removeFirst()
							all = buffer.toList()
							publish()
						}
						is ShellEvent.Exit -> { following = false; publish() }
					}
				}
				following = false
				publish()
			} else {
				when (val r = fw.readLog(kind)) {
					is Outcome.Ok -> { all = r.value.takeLast(maxLines); publish() }
					is Outcome.Err -> _state.value = Loadable.Error(r.error.message)
				}
			}
		}
	}

	private fun publish() {
		val q = query.trim()
		val shown = if (q.isEmpty()) all else all.filter { it.contains(q, true) }
		_state.value = Loadable.Ready(
			XposedLogsState(
				kind, shown, all.size, query, wrap,
				canRotate = env.framework.supports(FrameworkCapability.LOG_ROTATE),
				following = following, message = message,
			),
		)
	}

	fun setQuery(q: String) { query = q; if (_state.value is Loadable.Ready) publish() }
	fun setWrap(on: Boolean) { wrap = on; if (_state.value is Loadable.Ready) publish() }
	fun dismissMessage() { message = null; if (_state.value is Loadable.Ready) publish() }

	/** Starts a new log part; the old one is kept by the framework. */
	fun rotate() {
		scope.launch {
			val r = env.framework.rotateLog(kind)
			env.record("rotate log", kind.name.lowercase(), r)
			if (r is Outcome.Err) { message = r.error.message; publish() } else load()
		}
	}

	fun fileName(): String = "xposed-${kind.name.lowercase()}.log"

	/** The lines the search shows, as one text for the "save" dialog. */
	fun text(): String = ((_state.value as? Loadable.Ready)?.value?.lines ?: all).joinToString("\n")
}
