package net.nateshome.rootmanager.feature.xposed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.shortVersion
import net.nateshome.rootmanager.ui.icons.AppIcons

data class XposedSettingsActions(
	val onVerboseLog: (Boolean) -> Unit = {},
	val onStatusNotification: (Boolean) -> Unit = {},
	val onBackup: () -> Unit = {},
	val onRestore: () -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onDismissMessage: () -> Unit = {},
)

/** Framework settings and whole-set backup. Stateless; see [XposedSettingsViewModel]. */
@Composable
fun XposedSettingsContent(state: Loadable<XposedSettingsState>, actions: XposedSettingsActions, modifier: Modifier = Modifier) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { s, _ ->
		Column(
			Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(PaddingValues(bottom = Space.S5)),
			verticalArrangement = Arrangement.spacedBy(Space.S5),
		) {
			s.message?.let { MessageBar(it, actions.onDismissMessage) }
			SectionCard(s.frameworkName + (s.status?.let { " ${shortVersion(it.version)}" } ?: "")) {
				s.status?.let {
					Text(
						"API ${it.apiVersion}  \u00B7  ${it.enabledModules} on",
						style = MaterialTheme.typography.bodyMedium,
						color = MaterialTheme.colorScheme.onSurfaceVariant,
					)
				}
				s.verboseLog?.let { SwitchRow(AppIcons.Root, "Verbose log", it, actions.onVerboseLog) }
				s.statusNotification?.let { SwitchRow(AppIcons.Info, "Status notification", it, actions.onStatusNotification) }
			}
			if (s.canBackup) {
				SectionCard("Backup") {
					Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
						FilledTonalButton(onClick = actions.onBackup, Modifier.weight(1f).heightIn(min = 52.dp)) {
							Icon(AppIcons.Download, null, Modifier.size(20.dp))
							Text("Back up", Modifier.padding(start = Space.S2))
						}
						FilledTonalButton(onClick = actions.onRestore, Modifier.weight(1f).heightIn(min = 52.dp)) {
							Icon(AppIcons.OpenOut, null, Modifier.size(20.dp))
							Text("Restore", Modifier.padding(start = Space.S2))
						}
					}
				}
			}
		}
	}
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
	Row(
		Modifier.fillMaxWidth().heightIn(min = Space.Target),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S3),
	) {
		Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
		Switch(checked, onChange)
	}
}
