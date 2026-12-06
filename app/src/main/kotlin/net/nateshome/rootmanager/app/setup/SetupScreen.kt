package net.nateshome.rootmanager.app.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.ConsoleView
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.icons.AppIcons

data class SetupActions(
	val onFix: (SetupCheck) -> Unit = {},
	val onOpenSettings: (SetupCheck) -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onBack: () -> Unit = {}
)

/** What the page shows beyond the checks: the helper install output and the last fix result. */
data class SetupExtras(val busy: CheckId? = null, val message: String? = null, val console: List<String> = emptyList())

/** Setup checks: what the app needs, one row each, with a one-tap fix or a link to the system page. */
@Composable
fun SetupScreen(
	state: Loadable<List<SetupCheck>>,
	modifier: Modifier = Modifier,
	extras: SetupExtras = SetupExtras(),
	actions: SetupActions = SetupActions()
) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { checks, _ ->
		BoxWithConstraints(modifier) {
			val wide = maxWidth >= 720.dp
			Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = Space.S4)) {
				Column(
					Modifier.contentWidth().padding(horizontal = if (wide) Space.S6 else Space.S4),
					verticalArrangement = Arrangement.spacedBy(Space.S5)
				) {
				ScreenHeader(
					"Setup checks",
					onBack = actions.onBack,
					actions = { HeaderAction(AppIcons.Refresh, "Check again", actions.onRefresh) }
				)
				if (extras.message != null) Banner(extras.message)
				val groups = listOf(
					"Root and helper" to listOf(CheckId.ROOT, CheckId.HELPER_INSTALLED, CheckId.HELPER_RUNNING),
					"Permissions" to listOf(CheckId.NOTIFICATIONS, CheckId.AUTOSTART, CheckId.POPUP, CheckId.OVERLAY, CheckId.BATTERY)
				)
				groups.forEach { (title, ids) ->
					val rows = checks.filter { it.id in ids }
					if (rows.isNotEmpty()) {
						SectionCard(title) {
							Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
								rows.forEach { CheckRow(it, extras.busy == it.id, actions) }
							}
						}
					}
				}
				if (extras.console.isNotEmpty()) {
					SectionCard("Helper install") { ConsoleView(extras.console, Modifier.heightIn(max = 220.dp)) }
				}
				}
			}
		}
	}
}

@Composable
private fun CheckRow(check: SetupCheck, busy: Boolean, actions: SetupActions) {
	val kind = when (check.state) {
		CheckState.OK -> StatusKind.Ok
		CheckState.MISSING -> StatusKind.Warn
		CheckState.UNKNOWN -> StatusKind.Off
	}
	Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
		Row(
			Modifier.fillMaxWidth().heightIn(min = 56.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3)
		) {
			StatusPill(kind, check.title, labelVisible = false, description = "${check.title}: ${check.state.name.lowercase()}")
			Column(Modifier.weight(1f)) {
				Text(check.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
				if (check.state != CheckState.OK && check.detail.isNotEmpty()) {
					Text(check.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}
		}
		if (check.state != CheckState.OK && (check.fix != Fix.NONE || check.canOpenSettings)) {
			val buttons = buildList<@Composable (Modifier) -> Unit> {
				if (check.fix != Fix.NONE) add { m -> ActionButton(fixLabel(check), { actions.onFix(check) }, m, ActionStyle.Tonal, fixGlyph(check.fix), enabled = !busy) }
				if (check.canOpenSettings) add { m -> ActionButton("Open settings", { actions.onOpenSettings(check) }, m, ActionStyle.Tonal, AppIcons.OpenOut) }
			}
			EqualButtonRow(*buttons.toTypedArray())
		}
	}
}

private fun fixGlyph(fix: Fix) = when (fix) {
	Fix.INSTALL_HELPER -> AppIcons.Download
	Fix.ASK_ROOT -> AppIcons.Root
	else -> AppIcons.Check
}

private fun fixLabel(check: SetupCheck): String = when (check.fix) {
	Fix.INSTALL_HELPER -> if (check.state == CheckState.MISSING && check.detail.startsWith("A newer")) "Update helper" else "Install helper"
	Fix.ASK_ROOT -> "Ask for root"
	Fix.REQUEST_NOTIFICATIONS -> "Allow"
	else -> "Fix"
}
