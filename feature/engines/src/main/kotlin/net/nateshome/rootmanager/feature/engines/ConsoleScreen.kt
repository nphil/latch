package net.nateshome.rootmanager.feature.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.engine.WritePlan
import net.nateshome.rootmanager.ui.components.ConsoleView
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

data class ConsoleActions(
	val onDone: () -> Unit = {},
	val onReboot: (soft: Boolean) -> Unit = {}
)

/**
 * The live output of a flow. Back is hidden while it runs (leaving would hide a half-finished
 * install); when it ends the page shows the exit status and the follow-up actions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsoleScreen(page: Page.Console, modifier: Modifier = Modifier, actions: ConsoleActions = ConsoleActions()) {
	Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
		Column(
			Modifier.widthIn(max = 840.dp).fillMaxSize().padding(Space.S4),
			verticalArrangement = Arrangement.spacedBy(Space.S4)
		) {
			BackHeader(page.title, if (page.running) null else actions.onDone)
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
				FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S3), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
					if (page.canReboot) {
						Button(onClick = { actions.onReboot(false) }, Modifier.heightIn(min = 52.dp)) {
							Icon(AppIcons.Power, null, Modifier.size(20.dp))
							Text("Reboot", Modifier.padding(start = Space.S2))
						}
					}
					if (page.canSoftReboot) {
						FilledTonalButton(onClick = { actions.onReboot(true) }, Modifier.heightIn(min = 52.dp)) {
							Icon(AppIcons.Refresh, null, Modifier.size(20.dp))
							Text("Soft reboot", Modifier.padding(start = Space.S2))
						}
					}
					OutlinedButton(onClick = actions.onDone, Modifier.heightIn(min = 52.dp)) { Text("Done") }
				}
			}
		}
	}
}
