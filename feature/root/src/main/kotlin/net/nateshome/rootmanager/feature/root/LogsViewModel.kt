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
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.apps.AdbShell
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.LogLine
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.SuLogEntry
import net.nateshome.rootmanager.core.engine.supports
import net.nateshome.rootmanager.ui.components.Loadable

enum class LogTab(val capability: Capability) { SU(Capability.SU_LOG), ENGINE(Capability.ENGINE_LOG) }

/** [tabs] are the logs the engine has; only [tab] is loaded into [su] or [engine]. */
data class LogsState(
	val tab: LogTab,
	val tabs: List<LogTab>,
	val su: List<SuLogEntry> = emptyList(),
	val engine: List<LogLine> = emptyList(),
	/** The superuser log is not recorded on this setup, which is not the same as an empty log. */
	val suUnavailable: Boolean = false,
	/** The recorder exists but its history could not be read. */
	val suError: Boolean = false
) {
	val isEmpty: Boolean get() = if (tab == LogTab.SU) su.isEmpty() else engine.isEmpty()
}

/** Superuser log and engine log: view, refresh, clear and export as text. */
class LogsViewModel(
	engine: RootEngine,
	audit: AuditLog,
	clockMillis: () -> Long = System::currentTimeMillis,
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : OpViewModel(engine, audit, "logs", clockMillis, dispatcher) {
	private val tabs = LogTab.entries.filter { engine.supports(it.capability) }
	private var tab = tabs.firstOrNull() ?: LogTab.SU
	private val _state = MutableStateFlow<Loadable<LogsState>>(Loadable.Loading)
	val state: StateFlow<Loadable<LogsState>> = _state.asStateFlow()

	init { refresh() }

	fun select(t: LogTab) {
		if (t !in tabs) return
		tab = t
		refresh()
	}

	fun refresh() {
		scope.launch {
			if (tabs.isEmpty()) {
				_state.value = Loadable.Ready(LogsState(tab, tabs))
				return@launch
			}
			_state.value = when (tab) {
				LogTab.SU -> when (val r = engine.suLog()) {
					is Outcome.Ok -> Loadable.Ready(LogsState(tab, tabs, su = r.value))
					is Outcome.Err ->
						if (r.error is OpError.Unavailable) Loadable.Ready(LogsState(tab, tabs, suUnavailable = true))
						else Loadable.Ready(LogsState(tab, tabs, suError = true))
				}
				LogTab.ENGINE -> when (val r = engine.engineLog()) {
					is Outcome.Ok -> Loadable.Ready(LogsState(tab, tabs, engine = r.value))
					is Outcome.Err -> Loadable.Error(r.error.message)
				}
			}
		}
	}

	fun clear() {
		scope.launch {
			val ok = when (tab) {
				LogTab.SU -> write(Capability.SU_LOG, "clear su log", "su") { engine.clearSuLog() }
				LogTab.ENGINE -> write(Capability.ENGINE_LOG, "clear engine log", "engine") { engine.clearEngineLog() }
			}
			if (ok) refresh()
		}
	}

	/** The shown log as plain text, for saving to a file. */
	fun exportText(): String = (_state.value as? Loadable.Ready)?.value?.let(::logText).orEmpty()

	fun exportName(): String = if (tab == LogTab.SU) "su-log.txt" else "engine-log.txt"

	companion object {
		fun factory(engine: RootEngine, audit: AuditLog, clockMillis: () -> Long = System::currentTimeMillis): ViewModelProvider.Factory =
			viewModelFactory { initializer { LogsViewModel(engine, audit, clockMillis) } }
	}
}

/** One engine log line as the engine writes it. */
fun LogLine.format(): String = "$timestamp  $pid  $tid ${level.letter} $message"

/**
 * One superuser log row on a single line. The command preview is for the screen only: exports and
 * other copies leave it out because a command can carry credentials.
 */
fun SuLogEntry.format(withCommand: Boolean = false): String =
	"${formatDateClock(timeMillis)} ${action.name} ${AdbShell.labelOf(fromUid) ?: packageName} ($fromUid>$toUid pid $fromPid)" +
		(if (withCommand && command.isNotBlank()) " $command" else "") +
		(if (seContext.isNotBlank()) " $seContext" else "") + (if (gids.isNotBlank()) " gids=$gids" else "")

internal fun logText(s: LogsState): String =
	if (s.tab == LogTab.SU) s.su.joinToString("\n") { it.format() } else s.engine.joinToString("\n") { it.format() }
