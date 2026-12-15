package net.nateshome.rootmanager.feature.xposed

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.SectionTab
import net.nateshome.rootmanager.ui.components.SectionTabs
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.MonoTextStyle
import net.nateshome.rootmanager.ui.theme.status
import net.nateshome.rootmanager.ui.theme.tones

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
			SectionTabs(
				listOf(SectionTab(LogKind.MODULES.name, "Modules"), SectionTab(LogKind.VERBOSE.name, "Verbose")),
				s.kind.name,
				{ actions.onKind(LogKind.valueOf(it)) },
			)
			Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
				SearchField(s.query, actions.onQuery, Modifier.weight(1f))
				HeaderAction(AppIcons.Refresh, "Reload", actions.onRefresh)
				HeaderAction(AppIcons.Download, "Save log", actions.onSave)
				var menu by remember { mutableStateOf(false) }
				Box {
					HeaderAction(AppIcons.More, "More") { menu = true }
					DropdownMenu(menu, onDismissRequest = { menu = false }) {
						DropdownMenuItem(
							text = { Text("Wrap lines") },
							trailingIcon = { if (s.wrap) Icon(AppIcons.Check, "On") },
							onClick = { menu = false; actions.onWrap(!s.wrap) },
						)
						if (s.canRotate) {
							DropdownMenuItem(
								text = { Text("Start a new log part") },
								leadingIcon = { Icon(AppIcons.Plus, null) },
								onClick = { menu = false; actions.onRotate() },
							)
						}
					}
				}
			}
			s.message?.let { Banner(it, kind = BannerKind.Caution, actionLabel = "Dismiss", onAction = actions.onDismissMessage) }
			if (s.lines.isEmpty()) {
				EmptyState(if (s.total == 0) "Log is empty" else "No match", modifier = Modifier.weight(1f), icon = AppIcons.Root)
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
	Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.tones.well) {
		SelectionContainer {
			Box(if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())) {
				LazyColumn(state = list, contentPadding = PaddingValues(Space.S3)) {
					itemsIndexed(lines, key = { i, _ -> i }) { _, line ->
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
