package net.nateshome.rootmanager.feature.root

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.MountNamespace
import net.nateshome.rootmanager.core.engine.MultiuserMode
import net.nateshome.rootmanager.core.engine.SuNotification
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.status

data class SettingsActions(
	val onZygisk: (Boolean) -> Unit = {},
	val onDenylistEnforced: (Boolean) -> Unit = {},
	val onRootAccess: (RootAccess) -> Unit = {},
	val onMultiuser: (MultiuserMode) -> Unit = {},
	val onMountNamespace: (MountNamespace) -> Unit = {},
	val onRestrictNew: (Boolean) -> Unit = {},
	val onSuNotification: (SuNotification) -> Unit = {},
	val onCreateHosts: () -> Unit = {},
	val onReboot: () -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onBack: () -> Unit = {}
)

/** Engine settings. Every control appears only when the engine can do it. */
@Composable
fun EngineSettingsScreen(state: Loadable<SettingsData>, modifier: Modifier = Modifier, actions: SettingsActions = SettingsActions()) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { d, _ ->
		val caps = d.capabilities
		Column(
			Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.S4),
			verticalArrangement = Arrangement.spacedBy(Space.S4)
		) {
			BackHeader("Engine settings", actions.onBack)
			if (Capability.ZYGISK in caps || Capability.DENYLIST in caps) {
				SectionCard {
					if (Capability.ZYGISK in caps) SwitchRow("Zygisk", d.zygisk, actions.onZygisk)
					if (d.zygiskNeedsReboot) RebootNotice(actions.onReboot)
					if (Capability.DENYLIST in caps && Capability.ZYGISK in caps) {
						SwitchRow("Enforce DenyList", d.denylistEnforced, actions.onDenylistEnforced)
					}
				}
			}
			if (Capability.SU_SETTINGS in caps) {
				SectionCard {
					ChoiceRow(
						"Root access",
						listOf(RootAccess.DISABLED to "Off", RootAccess.APPS_ONLY to "Apps", RootAccess.ADB_ONLY to "ADB", RootAccess.APPS_AND_ADB to "Apps and ADB"),
						d.rootAccess, actions.onRootAccess
					)
					ChoiceRow(
						"Multiuser",
						listOf(MultiuserMode.OWNER_ONLY to "Owner only", MultiuserMode.OWNER_MANAGED to "Owner managed", MultiuserMode.USER to "Per user"),
						d.multiuser, actions.onMultiuser
					)
					ChoiceRow(
						"Mount namespace",
						listOf(MountNamespace.GLOBAL to "Global", MountNamespace.REQUESTER to "Inherit", MountNamespace.ISOLATE to "Isolated"),
						d.mountNamespace, actions.onMountNamespace
					)
					SwitchRow("Restrict new apps", d.restrictNew, actions.onRestrictNew)
					ChoiceRow(
						"Notification",
						listOf(SuNotification.NONE to "None", SuNotification.TOAST to "Toast", SuNotification.STATUS_BAR to "Status bar"),
						d.suNotification, actions.onSuNotification
					)
				}
			}
			if (Capability.SYSTEMLESS_HOSTS in caps) {
				SectionCard {
					Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
						Text("Systemless hosts", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
						FilledTonalButton(onClick = actions.onCreateHosts, Modifier.heightIn(min = 52.dp), enabled = !d.hostsCreated) {
							Icon(if (d.hostsCreated) AppIcons.Check else AppIcons.Plus, null, Modifier.size(20.dp))
							Text(if (d.hostsCreated) "Created" else "Create", Modifier.padding(start = Space.S2))
						}
					}
				}
			}
		}
	}
}

@Composable
private fun RebootNotice(onReboot: () -> Unit) {
	Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.status.warn.copy(alpha = 0.16f)) {
		Row(
			Modifier.padding(start = Space.Inset, end = Space.S2, top = Space.S2, bottom = Space.S2),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3)
		) {
			Icon(AppIcons.Power, "Reboot to apply", Modifier.size(20.dp), tint = MaterialTheme.status.warn)
			Text("Reboot to apply", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
			FilledTonalButton(onClick = onReboot, Modifier.heightIn(min = Space.Target)) { Text("Reboot") }
		}
	}
}
