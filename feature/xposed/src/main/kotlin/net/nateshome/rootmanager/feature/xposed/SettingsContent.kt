package net.nateshome.rootmanager.feature.xposed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.ToggleRow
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
			Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Space.S5),
			verticalArrangement = Arrangement.spacedBy(Space.S5),
		) {
			s.message?.let { Banner(it, kind = BannerKind.Info, actionLabel = "Dismiss", onAction = actions.onDismissMessage) }
			SectionCard(
				s.frameworkName,
				trailing = { if (s.status != null) StatusPill(StatusKind.Ok, "Running") },
			) {
				s.status?.let {
					ValueRow("Version", shortVersion(it.version))
					ValueRow("API", it.apiVersion.toString())
					ValueRow("Modules on", it.enabledModules.toString())
				}
				s.verboseLog?.let { ToggleRow("Verbose log", it, actions.onVerboseLog, glyph = AppIcons.Root) }
				s.statusNotification?.let { ToggleRow("Status notification", it, actions.onStatusNotification, glyph = AppIcons.Info) }
			}
			if (s.canBackup) {
				SectionCard("Backup") {
					EqualButtonRow(
						{ ActionButton("Back up", actions.onBackup, it, glyph = AppIcons.Download) },
						{ ActionButton("Restore", actions.onRestore, it, glyph = AppIcons.OpenOut) },
					)
				}
			}
		}
	}
}

@Composable
private fun ValueRow(label: String, value: String) {
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
		Text(label, style = MaterialTheme.typography.bodyLarge)
		Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}
