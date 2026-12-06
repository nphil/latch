package net.nateshome.rootmanager.app.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.BoxWithConstraints
import net.nateshome.rootmanager.ui.components.ConsoleView
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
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
			Column(
				Modifier
					.verticalScroll(rememberScrollState())
					.padding(horizontal = if (wide) Space.S6 else Space.S4, vertical = Space.S4),
				verticalArrangement = Arrangement.spacedBy(Space.S5)
			) {
				val missing = checks.count { it.needsAttention }
				ScreenTitle(
					"Setup checks",
					summary = if (missing == 0) "All set" else "$missing to fix",
					trailing = {
						IconButton(onClick = actions.onRefresh, Modifier.size(52.dp)) { Icon(AppIcons.Refresh, "Check again") }
						IconButton(onClick = actions.onBack, Modifier.size(52.dp)) { Icon(AppIcons.Back, "Back") }
					}
				)
				if (extras.message != null) {
					Text(extras.message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
				}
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
				if (check.detail.isNotEmpty()) {
					Text(check.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}
		}
		if (check.state != CheckState.OK && (check.fix != Fix.NONE || check.canOpenSettings)) {
			Row(horizontalArrangement = Arrangement.spacedBy(Space.S2), modifier = Modifier.padding(start = 44.dp)) {
				if (check.fix != Fix.NONE) {
					FilledTonalButton(onClick = { actions.onFix(check) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
						Icon(fixGlyph(check.fix), null, Modifier.size(20.dp))
						Text(fixLabel(check), Modifier.padding(start = Space.S2), maxLines = 1)
					}
				}
				if (check.canOpenSettings) {
					OutlinedButton(onClick = { actions.onOpenSettings(check) }, Modifier.heightIn(min = 48.dp)) {
						Icon(AppIcons.OpenOut, null, Modifier.size(20.dp))
						Text("Open settings", Modifier.padding(start = Space.S2), maxLines = 1)
					}
				}
			}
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
