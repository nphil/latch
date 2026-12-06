package net.nateshome.rootmanager.feature.xposed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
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
			s.message?.let { Banner(it, kind = BannerKind.Info, actionLabel = "OK", onAction = actions.onDismissMessage) }
			SectionCard(s.frameworkName + (s.status?.let { " ${shortVersion(it.version)}" } ?: "")) {
				s.status?.let {
					Text(
						"API ${it.apiVersion}  \u00B7  ${it.enabledModules} on",
						style = MaterialTheme.typography.bodyMedium,
						color = MaterialTheme.colorScheme.onSurfaceVariant,
					)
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
