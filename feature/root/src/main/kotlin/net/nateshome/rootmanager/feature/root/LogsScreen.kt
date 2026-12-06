package net.nateshome.rootmanager.feature.root

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.core.engine.LogLevel
import net.nateshome.rootmanager.core.engine.SuAction
import net.nateshome.rootmanager.ui.components.ConsoleView
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionTab
import net.nateshome.rootmanager.ui.components.SectionTabs
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.icons.AppIcons

data class LogsActions(
	val onTab: (LogTab) -> Unit = {},
	val onSave: () -> Unit = {},
	val onClear: () -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onBack: () -> Unit = {}
)

/** The superuser log and the engine log, with save and clear. Refused and failed lines are coloured by ConsoleView. */
@Composable
fun LogsScreen(state: Loadable<LogsState>, modifier: Modifier = Modifier, actions: LogsActions = LogsActions()) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { s, _ ->
		Column(Modifier.contentWidth().fillMaxSize().padding(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
			ScreenHeader("Logs", onBack = actions.onBack, actions = {
				if (!s.isEmpty) {
					HeaderAction(AppIcons.Download, "Save log", actions.onSave)
					// The history belongs to the official app; we only read it.
					if (s.tab != LogTab.SU) HeaderAction(AppIcons.Trash, "Clear log", actions.onClear)
				}
			})
			if (s.tabs.size > 1) {
				SectionTabs(s.tabs.map { SectionTab(it.name, if (it == LogTab.SU) "Superuser" else "Engine") }, s.tab.name, { actions.onTab(LogTab.valueOf(it)) })
			}
			if (s.tabs.isEmpty()) {
				EmptyState("No logs", icon = AppIcons.Clock)
			} else if (s.tab == LogTab.SU && s.suUnavailable) {
				EmptyState("Recorder not installed", icon = AppIcons.Info)
			} else if (s.tab == LogTab.SU && s.suError) {
				EmptyState("History could not be read", icon = AppIcons.Info, actionLabel = "Try again", onAction = actions.onRefresh)
			} else if (s.tab == LogTab.SU && s.isEmpty) {
				EmptyState("No recorded requests", icon = AppIcons.Clock)
			} else if (s.isEmpty) {
				EmptyState("Log is empty", icon = AppIcons.Clock)
			} else {
				ConsoleView(
					if (s.tab == LogTab.SU) s.su.map { (if (it.action == SuAction.DENY) "! " else "") + it.format(withCommand = true) }
					else s.engine.map { (when (it.level) { LogLevel.ERROR, LogLevel.FATAL -> "E/"; LogLevel.WARN -> "W/"; else -> "" }) + it.format() },
					Modifier.weight(1f).fillMaxWidth(), followTail = s.tab == LogTab.ENGINE
				)
			}
		}
	}
}
