package net.nateshome.rootmanager.feature.root

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.MountNamespace
import net.nateshome.rootmanager.core.engine.MultiuserMode
import net.nateshome.rootmanager.core.engine.SuNotification
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.NavRow
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.ToggleRow
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.icons.AppIcons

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

/** One-of-several setting: a row with the current value that opens a menu of choices. */
@Composable
private fun <T> Choice(title: String, hint: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
	var open by remember { mutableStateOf(false) }
	Box {
		NavRow(title, { open = true }, caption = hint, value = options.firstOrNull { it.first == selected }?.second)
		DropdownMenu(open, { open = false }) {
			options.forEach { (value, label) ->
				DropdownMenuItem(
					text = { Text(label) },
					onClick = { open = false; onSelect(value) },
					leadingIcon = { if (value == selected) Icon(AppIcons.Check, null, Modifier.size(20.dp)) }
				)
			}
		}
	}
}

/** Engine settings. Every control appears only when the engine can do it. */
@Composable
fun EngineSettingsScreen(state: Loadable<SettingsData>, modifier: Modifier = Modifier, actions: SettingsActions = SettingsActions()) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { d, _ ->
		val caps = d.capabilities
		Column(
			Modifier.contentWidth().verticalScroll(rememberScrollState()).padding(start = Space.S4, end = Space.S4, top = Space.S4, bottom = Space.S8),
			verticalArrangement = Arrangement.spacedBy(Space.S4)
		) {
			ScreenHeader("Engine settings", onBack = actions.onBack)
			if (d.zygiskNeedsReboot && Capability.ZYGISK in caps) {
				Banner("Reboot to apply", kind = BannerKind.Caution, glyph = AppIcons.Power, actionLabel = "Reboot", onAction = actions.onReboot)
			}
			if (Capability.ZYGISK in caps || Capability.DENYLIST in caps) {
				SectionCard {
					if (Capability.ZYGISK in caps) ToggleRow("Zygisk", d.zygisk, actions.onZygisk, caption = "Lets modules run inside apps")
					if (Capability.DENYLIST in caps && Capability.ZYGISK in caps) {
						HorizontalDivider()
						ToggleRow("Enforce DenyList", d.denylistEnforced, actions.onDenylistEnforced, caption = "Hide root from the apps on the DenyList")
					}
				}
			}
			if (Capability.SU_SETTINGS in caps) {
				SectionCard {
					Choice(
						"Root access", "Who may use root: apps, ADB or both",
						listOf(RootAccess.DISABLED to "Off", RootAccess.APPS_ONLY to "Apps", RootAccess.ADB_ONLY to "ADB", RootAccess.APPS_AND_ADB to "Apps and ADB"),
						d.rootAccess, actions.onRootAccess
					)
					Choice(
						"Multiuser", "How root works with other users on this device",
						listOf(MultiuserMode.OWNER_ONLY to "Owner only", MultiuserMode.OWNER_MANAGED to "Owner managed", MultiuserMode.USER to "Per user"),
						d.multiuser, actions.onMultiuser
					)
					Choice(
						"Mount namespace", "Whether apps see root's file changes or an isolated copy",
						listOf(MountNamespace.GLOBAL to "Global", MountNamespace.REQUESTER to "Inherit", MountNamespace.ISOLATE to "Isolated"),
						d.mountNamespace, actions.onMountNamespace
					)
					Choice(
						"Notification", "How you are told when an app uses root",
						listOf(SuNotification.NONE to "None", SuNotification.TOAST to "Toast", SuNotification.STATUS_BAR to "Status bar"),
						d.suNotification, actions.onSuNotification
					)
					HorizontalDivider()
					ToggleRow("Restrict new apps", d.restrictNew, actions.onRestrictNew)
				}
			}
			if (Capability.SYSTEMLESS_HOSTS in caps) {
				ActionButton(
					if (d.hostsCreated) "Hosts created" else "Create systemless hosts", actions.onCreateHosts,
					Modifier.fillMaxWidth(), glyph = if (d.hostsCreated) AppIcons.Check else AppIcons.Plus, enabled = !d.hostsCreated
				)
			}
		}
	}
}
