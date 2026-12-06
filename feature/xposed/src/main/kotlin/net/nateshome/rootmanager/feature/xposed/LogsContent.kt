package net.nateshome.rootmanager.feature.xposed

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.MonoTextStyle
import net.nateshome.rootmanager.ui.theme.status

data class XposedLogsActions(
	val onKind: (LogKind) -> Unit = {},
	val onQuery: (String) -> Unit = {},
	val onWrap: (Boolean) -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onSave: () -> Unit = {},
	val onRotate: () -> Unit = {},
	val onDismissMessage: () -> Unit = {},
)

/** Framework logs. Stateless; see [XposedLogsViewModel]. */
@Composable
fun XposedLogsContent(state: Loadable<XposedLogsState>, actions: XposedLogsActions, modifier: Modifier = Modifier) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { s, _ ->
		Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
				FilterChip(s.kind == LogKind.MODULES, { actions.onKind(LogKind.MODULES) }, { Text("Modules") })
				FilterChip(s.kind == LogKind.VERBOSE, { actions.onKind(LogKind.VERBOSE) }, { Text("Verbose") })
				Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
					FilterChip(
						s.wrap, { actions.onWrap(!s.wrap) }, { Text("Wrap") },
						leadingIcon = if (s.wrap) ({ Icon(AppIcons.Check, null, Modifier.size(18.dp)) }) else null,
					)
					IconButton(onClick = actions.onRefresh, Modifier.size(Space.Target)) { Icon(AppIcons.Refresh, "Reload") }
					IconButton(onClick = actions.onSave, Modifier.size(Space.Target)) { Icon(AppIcons.Download, "Save log") }
					if (s.canRotate) IconButton(onClick = actions.onRotate, Modifier.size(Space.Target)) { Icon(AppIcons.Plus, "Start a new log part") }
				}
			}
			SearchField(s.query, actions.onQuery)
			s.message?.let { MessageBar(it, actions.onDismissMessage) }
			if (s.lines.isEmpty()) {
				EmptyState(if (s.total == 0) "Log is empty" else "No match", "", Modifier.weight(1f), icon = AppIcons.Root)
			} else {
				LogView(s.lines, s.wrap, followTail = s.query.isEmpty(), Modifier.weight(1f))
			}
		}
	}
}

@Composable
private fun LogView(lines: List<String>, wrap: Boolean, followTail: Boolean, modifier: Modifier) {
	val list = rememberLazyListState()
	LaunchedEffect(lines.size, followTail) {
		if (followTail && lines.isNotEmpty()) list.scrollToItem(lines.lastIndex)
	}
	val status = MaterialTheme.status
	Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
		SelectionContainer {
			Box(if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())) {
				LazyColumn(state = list, contentPadding = PaddingValues(Space.S3)) {
					itemsIndexed(lines) { _, line ->
						Text(
							line,
							style = MonoTextStyle,
							softWrap = wrap,
							color = when {
								" E/" in line -> status.bad
								" W/" in line -> status.warn
								else -> MaterialTheme.colorScheme.onSurface
							},
						)
					}
				}
			}
		}
	}
}
