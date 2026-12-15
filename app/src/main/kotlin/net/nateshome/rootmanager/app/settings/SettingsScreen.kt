package net.nateshome.rootmanager.app.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.data.RootUseNotice
import net.nateshome.rootmanager.core.data.ThemeMode
import net.nateshome.rootmanager.core.data.UpdateChannel
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.ChipOption
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.FilterChipRow
import net.nateshome.rootmanager.ui.components.NavRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.ToggleRow
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.icons.AppIcons

/** What Settings shows besides the settings themselves. */
data class SettingsInfo(
	val appVersion: String,
	val askTimeoutSeconds: Int,
	/** Null below Android 13, where no permission is asked. */
	val notificationsGranted: Boolean?,
	val dynamicColorSupported: Boolean,
	val languageSettingsAvailable: Boolean,
	val message: String? = null
)

data class SettingsActions(
	val onThemeMode: (ThemeMode) -> Unit = {},
	val onDynamicColor: (Boolean) -> Unit = {},
	val onShowLabels: (Boolean) -> Unit = {},
	val onUpdateChannel: (UpdateChannel) -> Unit = {},
	val onRequireAuth: (Boolean) -> Unit = {},
	val onRootUseNotice: (RootUseNotice) -> Unit = {},
	val onDnsOverHttps: (Boolean) -> Unit = {},
	val onRandomizeNames: (Boolean) -> Unit = {},
	val onPickDownloadFolder: () -> Unit = {},
	val onResetDownloadFolder: () -> Unit = {},
	val onRequestNotifications: () -> Unit = {},
	val onOpenSetup: () -> Unit = {},
	val onOpenAudit: () -> Unit = {},
	val onBackup: () -> Unit = {},
	val onRestore: () -> Unit = {},
	val onOpenLanguage: () -> Unit = {},
	val onOpenChangelog: () -> Unit = {},
	val onOpenCredits: () -> Unit = {}
)

private val WIDE_AT = 720.dp

/**
 * Settings: Appearance, Root requests, Updates and downloads, Data, Diagnostics and About, in one column
 * that stops at 840 dp and is centred on wide screens.
 */
@Composable
fun SettingsScreen(
	settings: AppSettings,
	info: SettingsInfo,
	modifier: Modifier = Modifier,
	actions: SettingsActions = SettingsActions()
) {
	BoxWithConstraints(modifier) {
		val wide = maxWidth >= WIDE_AT
		Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = Space.S4)) {
			Column(
				Modifier.contentWidth().padding(horizontal = if (wide) Space.S6 else Space.S4),
				verticalArrangement = Arrangement.spacedBy(Space.S5)
			) {
				ScreenHeader("Settings")
				if (info.message != null) Banner(info.message)
				AppearanceSection(settings, info, actions)
				RootRequestsSection(settings, info, actions)
				UpdatesSection(settings, actions)
				DataSection(actions)
				DiagnosticsSection(actions)
				AboutSection(info, actions)
			}
		}
	}
}

@Composable
private fun AppearanceSection(settings: AppSettings, info: SettingsInfo, actions: SettingsActions) {
	SectionCard("Appearance") {
		val modes = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark")
		ToggleRow("Show labels", settings.showLabels, actions.onShowLabels, glyph = AppIcons.Info, caption = "Name every button, not only its glyph")
		FilterChipRow(
			modes.map { (mode, label) -> ChipOption(mode.name, label) },
			setOf(settings.themeMode.name),
			onToggle = { name -> modes.firstOrNull { it.first.name == name }?.let { actions.onThemeMode(it.first) } }
		)
		if (info.dynamicColorSupported) {
			ToggleRow("Material You colours", settings.dynamicColor, actions.onDynamicColor, glyph = AppIcons.Discover)
		}
		if (info.languageSettingsAvailable) {
			NavRow("Language", actions.onOpenLanguage, glyph = AppIcons.OpenOut)
		}
	}
}

@Composable
private fun RootRequestsSection(settings: AppSettings, info: SettingsInfo, actions: SettingsActions) {
	SectionCard("Root requests") {
		ValueRow(AppIcons.Clock, "Ask window timeout", "${info.askTimeoutSeconds} s")
		if (info.notificationsGranted != null) {
			Row(
				Modifier.fillMaxWidth().heightIn(min = 56.dp),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(Space.S4)
			) {
				Icon(AppIcons.Info, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
				Text("Notifications", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
				if (info.notificationsGranted) {
					StatusPill(StatusKind.Ok, "Allowed")
				} else {
					ActionButton("Allow", actions.onRequestNotifications, glyph = AppIcons.Check)
				}
			}
		}
		Text("Root use notices", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
		Text("Shown when an app uses root", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		val notices = listOf(RootUseNotice.TOAST to "Toast", RootUseNotice.NOTIFICATION to "Notification", RootUseNotice.OFF to "Off")
		FilterChipRow(
			notices.map { (mode, label) -> ChipOption(mode.name, label) },
			setOf(settings.rootUseNotice.name),
			onToggle = { name -> notices.firstOrNull { it.first.name == name }?.let { actions.onRootUseNotice(it.first) } }
		)
		ToggleRow("Confirm grants with device lock", settings.requireAuthForGrants, actions.onRequireAuth, glyph = AppIcons.Root)
	}
}

@Composable
private fun UpdatesSection(settings: AppSettings, actions: SettingsActions) {
	SectionCard("Updates and downloads") {
		val channels = listOf(UpdateChannel.STABLE to "Stable", UpdateChannel.BETA to "Beta")
		FilterChipRow(
			channels.map { (channel, label) -> ChipOption(channel.name, label) },
			setOf(if (settings.updateChannel == UpdateChannel.BETA) UpdateChannel.BETA.name else UpdateChannel.STABLE.name),
			onToggle = { name -> channels.firstOrNull { it.first.name == name }?.let { actions.onUpdateChannel(it.first) } }
		)
		ToggleRow("DNS over HTTPS", settings.dnsOverHttps, actions.onDnsOverHttps, glyph = AppIcons.Info, caption = "Look up download addresses privately")
		NavRow("Download folder", actions.onPickDownloadFolder, glyph = AppIcons.Download, value = DownloadFolder.label(settings.downloadDir))
		if (settings.downloadDir.isNotEmpty()) {
			ActionButton("Use ${DownloadFolder.DEFAULT_LABEL}", actions.onResetDownloadFolder, glyph = AppIcons.Refresh)
		}
		ToggleRow("Random names for patched files", settings.randomizeOutputNames, actions.onRandomizeNames, glyph = AppIcons.Dash)
	}
}

@Composable
private fun DataSection(actions: SettingsActions) {
	SectionCard("Data") {
		EqualButtonRow(
			{ ActionButton("Back up", actions.onBackup, it, ActionStyle.Tonal, AppIcons.Download) },
			{ ActionButton("Restore", actions.onRestore, it, ActionStyle.Tonal, AppIcons.Refresh) }
		)
	}
}

@Composable
private fun DiagnosticsSection(actions: SettingsActions) {
	SectionCard("Diagnostics") {
		NavRow("Setup checks", actions.onOpenSetup, glyph = AppIcons.Diagnostics)
		NavRow("Audit log", actions.onOpenAudit, glyph = AppIcons.Clock)
	}
}

@Composable
private fun AboutSection(info: SettingsInfo, actions: SettingsActions) {
	SectionCard("About") {
		ValueRow(AppIcons.Info, "Version", info.appVersion)
		NavRow("Changelog", actions.onOpenChangelog, glyph = AppIcons.OpenOut)
		NavRow("Credits and licence", actions.onOpenCredits, glyph = AppIcons.OpenOut, value = "GPL-3.0")
	}
}

/** A fact, not a control: glyph, title, short value on the right. */
@Composable
private fun ValueRow(glyph: ImageVector, title: String, value: String) {
	Row(
		Modifier.fillMaxWidth().heightIn(min = 56.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S4)
	) {
		Icon(glyph, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
		Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
	}
}
