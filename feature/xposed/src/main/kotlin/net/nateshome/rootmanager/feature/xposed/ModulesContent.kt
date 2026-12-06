package net.nateshome.rootmanager.feature.xposed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ModuleRow
import net.nateshome.rootmanager.ui.components.RowBadge
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.icons.AppIcons

data class XposedModulesActions(
	val onToggle: (packageName: String, enabled: Boolean) -> Unit = { _, _ -> },
	val onOpenScope: (packageName: String) -> Unit = {},
	val onQuery: (String) -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onDismissMessage: () -> Unit = {},
)

/** The module list. Stateless; [XposedDestinations] wires it to [XposedModulesViewModel]. */
@Composable
fun XposedModulesContent(
	state: Loadable<XposedModulesState>,
	actions: XposedModulesActions,
	modifier: Modifier = Modifier,
) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { s, _ ->
		Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
			if (s.items.size > SEARCH_FROM || s.query.isNotEmpty()) SearchField(s.query, actions.onQuery)
			s.message?.let { Banner(it, kind = BannerKind.Caution, actionLabel = "OK", onAction = actions.onDismissMessage) }
			if (s.items.isEmpty()) {
				EmptyState(if (s.query.isEmpty()) "No Xposed modules" else "No match", icon = AppIcons.Hooks)
			} else {
				LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S4), contentPadding = PaddingValues(bottom = Space.S5)) {
					items(s.items, key = { it.packageName }) { m ->
						ModuleRow(
							name = m.label,
							subtitle = m.packageName,
							description = hintText(m),
							enabled = m.enabled,
							onEnabledChange = { actions.onToggle(m.packageName, it) },
							badges = badges(m),
							onClick = { actions.onOpenScope(m.packageName) },
						)
					}
				}
			}
		}
	}
}

private const val SEARCH_FROM = 8

private fun hintText(m: XModuleItem) = if (m.hint == ModuleHint.LOG_ERROR) m.hintDetail else ""

private fun badges(m: XModuleItem): List<RowBadge> = buildList {
	when (m.hint) {
		ModuleHint.NO_SCOPE -> add(RowBadge(StatusKind.Warn, "No scope", glyphOnly = true))
		ModuleHint.NOT_INSTALLED -> add(RowBadge(StatusKind.Bad, "App is not installed", glyphOnly = true))
		ModuleHint.LOG_ERROR -> add(RowBadge(StatusKind.Bad, "Error in log", glyphOnly = true))
		null -> {}
	}
	val count = m.scopeCount
	if (count != null && count > 0) add(RowBadge(StatusKind.Info, "$count", AppIcons.Hooks))
}
