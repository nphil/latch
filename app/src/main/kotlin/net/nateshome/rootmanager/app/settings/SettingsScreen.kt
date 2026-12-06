package net.nateshome.rootmanager.app.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.data.ThemeMode
import net.nateshome.rootmanager.core.data.UpdateChannel
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons

/** What Settings shows besides the settings themselves. */
data class SettingsInfo(
	val appVersion: String,
	val askTimeoutSeconds: Int,
	/** Null below Android 13, where no permission is asked. */
	val notificationsGranted: Boolean?,
	val dynamicColorSupported: Boolean,
	val languageSettingsAvailable: Boolean,
	val downloadDirDefault: String,
	val message: String? = null
)

data class SettingsActions(
	val onThemeMode: (ThemeMode) -> Unit = {},
	val onDynamicColor: (Boolean) -> Unit = {},
	val onUpdateChannel: (UpdateChannel) -> Unit = {},
	val onRequireAuth: (Boolean) -> Unit = {},
	val onDnsOverHttps: (Boolean) -> Unit = {},
	val onRandomizeNames: (Boolean) -> Unit = {},
	val onDownloadDir: (String) -> Unit = {},
	val onRequestNotifications: () -> Unit = {},
	val onOpenRepositories: () -> Unit = {},
	val onOpenEngines: () -> Unit = {},
	val onOpenSetup: () -> Unit = {},
	val onOpenAudit: () -> Unit = {},
	val onBackup: () -> Unit = {},
	val onRestore: () -> Unit = {},
	val onOpenLanguage: () -> Unit = {},
	val onOpenChangelog: () -> Unit = {}
)

/**
 * Settings: five sections (Appearance, Root requests, Updates and sources, Data, About) that
 * sit in two columns when the screen is wide.
 */
@Composable
fun SettingsScreen(
	settings: AppSettings,
	info: SettingsInfo,
	modifier: Modifier = Modifier,
	actions: SettingsActions = SettingsActions()
) {
	BoxWithConstraints(modifier) {
		val wide = maxWidth >= 720.dp
		Column(
			Modifier
				.verticalScroll(rememberScrollState())
				.padding(horizontal = if (wide) Space.S6 else Space.S4, vertical = Space.S4),
			verticalArrangement = Arrangement.spacedBy(Space.S5)
		) {
			ScreenTitle("Settings", summary = info.message)
			if (wide) {
				Row(horizontalArrangement = Arrangement.spacedBy(Space.S5)) {
					Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S5)) {
						AppearanceSection(settings, info, actions)
						RootRequestsSection(settings, info, actions)
					}
					Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S5)) {
						UpdatesSection(settings, info, actions)
						DataSection(actions)
						AboutSection(info, actions)
					}
				}
			} else {
				AppearanceSection(settings, info, actions)
				RootRequestsSection(settings, info, actions)
				UpdatesSection(settings, info, actions)
				DataSection(actions)
				AboutSection(info, actions)
			}
		}
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceSection(settings: AppSettings, info: SettingsInfo, actions: SettingsActions) {
	SectionCard("Appearance") {
		val modes = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark")
		SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
			modes.forEachIndexed { index, (mode, label) ->
				SegmentedButton(
					selected = settings.themeMode == mode,
					onClick = { actions.onThemeMode(mode) },
					shape = SegmentedButtonDefaults.itemShape(index, modes.size),
					modifier = Modifier.heightIn(min = 48.dp)
				) { Text(label, maxLines = 1) }
			}
		}
		if (info.dynamicColorSupported) {
			SwitchRow("Material You colours", "Colours from your wallpaper", settings.dynamicColor, actions.onDynamicColor)
		}
		if (info.languageSettingsAvailable) {
			NavRow(AppIcons.Info, "Language", "Opens the system language page", actions.onOpenLanguage)
		}
	}
}

@Composable
private fun RootRequestsSection(settings: AppSettings, info: SettingsInfo, actions: SettingsActions) {
	SectionCard("Root requests") {
		InfoRow(AppIcons.Clock, "Ask window", "Waits ${info.askTimeoutSeconds} seconds, then denies")
		if (info.notificationsGranted != null) {
			Row(
				Modifier.fillMaxWidth().heightIn(min = 56.dp),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(Space.S3)
			) {
				Column(Modifier.weight(1f)) {
					Text("Notifications", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
					Text("Needed to bring the Ask window up", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
				}
				if (info.notificationsGranted) {
					StatusPill(StatusKind.Ok, "Allowed")
				} else {
					FilledTonalButton(onClick = actions.onRequestNotifications, Modifier.heightIn(min = 48.dp)) { Text("Allow") }
				}
			}
		}
		SwitchRow("Confirm with device lock", "Before a grant changes", settings.requireAuthForGrants, actions.onRequireAuth)
		NavRow(AppIcons.Check, "Setup checks", "Root, helper module, permissions", actions.onOpenSetup)
		NavRow(AppIcons.Clock, "Audit log", "What this app changed", actions.onOpenAudit)
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdatesSection(settings: AppSettings, info: SettingsInfo, actions: SettingsActions) {
	var editing by remember { mutableStateOf(false) }
	SectionCard("Updates and sources") {
		val channels = listOf(UpdateChannel.STABLE to "Stable", UpdateChannel.BETA to "Beta")
		Text("Engine updates", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
		SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
			channels.forEachIndexed { index, (channel, label) ->
				SegmentedButton(
					selected = (settings.updateChannel == UpdateChannel.BETA) == (channel == UpdateChannel.BETA),
					onClick = { actions.onUpdateChannel(channel) },
					shape = SegmentedButtonDefaults.itemShape(index, channels.size),
					modifier = Modifier.heightIn(min = 48.dp)
				) { Text(label, maxLines = 1) }
			}
		}
		Text("Beta also offers pre-releases", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		NavRow(AppIcons.Hooks, "Engines", "Root tool and Xposed framework", actions.onOpenEngines)
		NavRow(AppIcons.Discover, "Repositories", "Where modules come from", actions.onOpenRepositories)
		SwitchRow("DNS over HTTPS", "Looks up download servers privately", settings.dnsOverHttps, actions.onDnsOverHttps)
		NavRow(AppIcons.Download, "Download folder", settings.downloadDir.ifEmpty { info.downloadDirDefault }, { editing = true })
		SwitchRow("Random file names", "For patched images", settings.randomizeOutputNames, actions.onRandomizeNames)
	}
	if (editing) {
		DownloadFolderDialog(settings.downloadDir, info.downloadDirDefault, { editing = false }) {
			actions.onDownloadDir(it)
			editing = false
		}
	}
}

@Composable
private fun DataSection(actions: SettingsActions) {
	SectionCard("Backup") {
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
			FilledTonalButton(onClick = actions.onBackup, Modifier.weight(1f).heightIn(min = 52.dp)) {
				Icon(AppIcons.Download, null, Modifier.size(20.dp))
				Text("Back up", Modifier.padding(start = Space.S2), maxLines = 1)
			}
			FilledTonalButton(onClick = actions.onRestore, Modifier.weight(1f).heightIn(min = 52.dp)) {
				Icon(AppIcons.Refresh, null, Modifier.size(20.dp))
				Text("Restore", Modifier.padding(start = Space.S2), maxLines = 1)
			}
		}
		Text("Saves this app's settings to a file you choose. Modules and root access are not included.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}

@Composable
private fun AboutSection(info: SettingsInfo, actions: SettingsActions) {
	SectionCard("About") {
		InfoRow(AppIcons.Info, "Version", info.appVersion)
		NavRow(AppIcons.OpenOut, "Changelog", "Releases on GitHub", actions.onOpenChangelog)
		InfoRow(AppIcons.Check, "Licence", "GPL-3.0")
		Text(
			"Built from the open-source Magisk, KernelSU manager, MMRL and Vector projects. Updates come through Obtainium.",
			style = MaterialTheme.typography.bodyMedium,
			color = MaterialTheme.colorScheme.onSurfaceVariant
		)
	}
}

@Composable
private fun SwitchRow(title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
	Row(
		Modifier
			.fillMaxWidth()
			.heightIn(min = 56.dp)
			.toggleable(checked, role = Role.Switch, onValueChange = onChange),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		Column(Modifier.weight(1f)) {
			Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
			if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		Switch(checked, onCheckedChange = null)
	}
}

@Composable
private fun NavRow(glyph: ImageVector, title: String, summary: String, onClick: () -> Unit) {
	Row(
		Modifier
			.fillMaxWidth()
			.heightIn(min = 56.dp)
			.clickable(role = Role.Button, onClick = onClick),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		Icon(glyph, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		Column(Modifier.weight(1f)) {
			Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
			Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
		}
		Icon(AppIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}

@Composable
private fun InfoRow(glyph: ImageVector, title: String, value: String) {
	Row(
		Modifier.fillMaxWidth().heightIn(min = 56.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		Icon(glyph, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		Column(Modifier.weight(1f)) {
			Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
			Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

@Composable
private fun DownloadFolderDialog(current: String, default: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
	var text by remember { mutableStateOf(current) }
	val valid = SettingsBackup.isValidDownloadDir(text.trim())
	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text("Download folder") },
		text = {
			OutlinedTextField(
				value = text,
				onValueChange = { text = it },
				singleLine = true,
				isError = !valid,
				label = { Text("Full path") },
				placeholder = { Text(default) },
				supportingText = { Text(if (valid) "Empty uses $default. Applies after the app restarts." else "Use a full path that starts with /") },
				keyboardOptions = KeyboardOptions.Default
			)
		},
		confirmButton = { TextButton(onClick = { onSave(text.trim()) }, enabled = valid) { Text("Save") } },
		dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
	)
}
