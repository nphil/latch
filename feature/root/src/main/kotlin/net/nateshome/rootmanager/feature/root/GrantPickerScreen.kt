package net.nateshome.rootmanager.feature.root

import net.nateshome.rootmanager.core.apps.AppInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.components.ChipOption
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.FilterChipRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons

data class PickerActions(
	val onQuery: (String) -> Unit = {},
	val onShowSystem: (Boolean) -> Unit = {},
	val onPick: (AppInfo) -> Unit = {},
	val onConfirm: () -> Unit = {},
	val onCancel: () -> Unit = {},
	val onBack: () -> Unit = {}
)

/** Choose an app to give root. Tapping a row shows who would get root; Allow there confirms. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrantPickerScreen(
	state: Loadable<PickerState>,
	modifier: Modifier = Modifier,
	actions: PickerActions = PickerActions(),
	/** An allow waiting for the owner's OK. */
	confirm: GrantConfirm? = null
) {
	confirm?.let { GrantConfirmDialog(it, actions.onConfirm, actions.onCancel) }
	LoadableContent(state, modifier) { s, _ ->
		LazyColumn(
			modifier.contentWidth(),
			contentPadding = PaddingValues(Space.S4),
			verticalArrangement = Arrangement.spacedBy(Space.S4)
		) {
			item { ScreenHeader("Add an app", onBack = actions.onBack) }
			item { SearchField(s.query, actions.onQuery) }
			item {
				FilterChipRow(
					listOf(ChipOption("system", "System apps", AppIcons.Settings)), if (s.showSystem) setOf("system") else emptySet(),
					onToggle = { actions.onShowSystem(!s.showSystem) }
				)
			}
			if (s.apps.isEmpty()) item { EmptyState("No apps found", icon = AppIcons.Discover) }
			items(s.apps, key = { "${it.uid}:${it.packageName}" }) { app ->
				AppRow(app.label, app.packageName, packageName = app.packageName, onClick = { actions.onPick(app) }, trailing = {
					androidx.compose.material3.Icon(AppIcons.ChevronRight, null)
				})
			}
		}
	}
}

