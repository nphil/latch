package net.nateshome.rootmanager.feature.root

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.components.ConsoleView
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn

data class LogsActions(
	val onTab: (LogTab) -> Unit = {},
	val onSave: () -> Unit = {},
	val onClear: () -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onBack: () -> Unit = {}
)

/** The superuser log and the engine log, with save and clear. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(state: Loadable<LogsState>, modifier: Modifier = Modifier, actions: LogsActions = LogsActions()) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { s, _ ->
		Column(Modifier.fillMaxSize().padding(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
			BackHeader("Logs", actions.onBack) {
				if (!s.isEmpty) {
					GlyphButton(AppIcons.Download, "Save log", actions.onSave)
					GlyphButton(AppIcons.Trash, "Clear log", actions.onClear)
				}
			}
			if (s.tabs.size > 1) {
				Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
					s.tabs.forEach { t ->
						FilterChip(s.tab == t, { actions.onTab(t) }, { Text(if (t == LogTab.SU) "Superuser" else "Engine") }, Modifier.heightIn(min = Space.Target))
					}
				}
			}
			if (s.tabs.isEmpty()) {
				EmptyState("No logs", "", icon = AppIcons.Clock)
			} else if (s.isEmpty) {
				EmptyState("Log is empty", "", icon = AppIcons.Clock)
			} else {
				ConsoleView(
					if (s.tab == LogTab.SU) s.su.map { it.format() } else s.engine.map { it.format() },
					Modifier.weight(1f).fillMaxWidth(), followTail = s.tab == LogTab.ENGINE
				)
			}
		}
	}
}
