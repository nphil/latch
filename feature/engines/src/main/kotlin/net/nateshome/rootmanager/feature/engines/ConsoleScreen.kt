package net.nateshome.rootmanager.feature.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.engine.WritePlan
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.ConsoleView
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.icons.AppIcons

data class ConsoleActions(
	val onDone: () -> Unit = {},
	val onSaveLog: () -> Unit = {},
	val onReboot: (soft: Boolean) -> Unit = {},
	val onRetry: () -> Unit = {}
)

/**
 * The live output of a flow. Back is hidden while it runs (leaving would hide a half-finished
 * install); when it ends the page shows the exit status and the follow-up actions.
 */
@Composable
fun ConsoleScreen(page: Page.Console, modifier: Modifier = Modifier, actions: ConsoleActions = ConsoleActions()) {
	Column(
		modifier.contentWidth().fillMaxHeight().padding(Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		ScreenHeader(page.title, onBack = if (page.running) null else actions.onDone)
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
			when {
				page.running -> {
					CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
					SubtleText("Running. Keep this screen open.")
				}
				page.exitCode == 0 -> StatusPill(StatusKind.Ok, page.result ?: "Finished")
				page.exitCode == WritePlan.EXIT_SLOT_NOT_ACTIVATED && page.result != null -> StatusPill(StatusKind.Warn, page.result)
				else -> StatusPill(StatusKind.Bad, "Failed (exit ${page.exitCode ?: 1})")
			}
		}
		ConsoleView(page.lines, Modifier.weight(1f).fillMaxWidth())
		if (!page.running) {
			EqualButtonRow(
				*listOfNotNull<@Composable (Modifier) -> Unit>(
					{ m -> ActionButton("Save log", actions.onSaveLog, m, glyph = AppIcons.Download) },
					if (page.canRetry) { m -> ActionButton("Try again", actions.onRetry, m, ActionStyle.Primary, AppIcons.Refresh) } else null,
					if (page.canReboot) { m -> ActionButton("Reboot", { actions.onReboot(false) }, m, ActionStyle.Primary, AppIcons.Power) } else null,
					if (page.canSoftReboot) { m -> ActionButton("Soft reboot", { actions.onReboot(true) }, m, glyph = AppIcons.Refresh) } else null,
					{ m -> ActionButton("Done", actions.onDone, m, glyph = AppIcons.Check) }
				).toTypedArray()
			)
		}
	}
}
