package net.nateshome.rootmanager.feature.bridge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.IconTile
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.SelectableCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StaleBanner
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.TileTone
import net.nateshome.rootmanager.ui.components.ToggleRow
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.icons.AppIcons

data class BridgeActions(
	val onRefresh: () -> Unit = {},
	val onType: (DeviceKind, Boolean) -> Unit = { _, _ -> },
	val onBrowser: (String, Boolean) -> Unit = { _, _ -> },
	val onAdd: (RecentDevice) -> Unit = {},
	val onRemove: (UsbId) -> Unit = {},
	val onTurnOnHooks: () -> Unit = {},
	val onOpenSetup: () -> Unit = {},
	val onDismissMessage: () -> Unit = {}
)

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) =
	Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** The status line, a sentence under it, and the pill: what the bridge will do for the next device plugged in. */
private data class Status(val title: String, val hint: String, val kind: StatusKind, val pill: String)

private fun status(d: BridgeData): Status = when {
	d.types.isEmpty() || d.settings.browsers.isEmpty() ->
		Status("Nothing is turned on", "Turn on a device type and a browser below", StatusKind.Off, "Off")
	d.helper != HelperCheck.READY ->
		Status("Not ready yet", "The helper module needs " + if (d.helper == HelperCheck.MISSING) "installing" else "its update", StatusKind.Warn, "Needs setup")
	d.hook == HookCheck.OFF ->
		Status("Not ready yet", "The system hooks are off, so the browser cannot use the device yet", StatusKind.Warn, "Needs setup")
	d.hook == HookCheck.RESTART ->
		Status("Almost ready", "Restart the tablet once to start the system hooks", StatusKind.Warn, "Needs restart")
	else -> Status(
		"Ready: " + d.types.joinToString(", ") { it.inSentence },
		if (d.attached > 0) (if (d.attached == 1) "1 device is plugged in now" else "${d.attached} devices are plugged in now") else "Plug a device in and the browser can use it right away",
		StatusKind.Ok, "Ready"
	)
}

/** "2 min ago", from seconds. */
fun agoText(seconds: Long): String = when {
	seconds < 10 -> "just now"
	seconds < 60 -> "$seconds s ago"
	seconds < 3600 -> "${seconds / 60} min ago"
	seconds < 86400 -> "${seconds / 3600} h ago"
	else -> "${seconds / 86400} d ago"
}

@Composable
private fun StatusCard(s: Status) {
	SelectableCard(Modifier.fillMaxWidth()) {
		Row(
			Modifier.fillMaxWidth().padding(Space.S5),
			horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically
		) {
			IconTile(AppIcons.Usb, tone = TileTone.Primary, size = 52.dp)
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(s.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
				Hint(s.hint)
				StatusPill(s.kind, s.pill, compact = true)
			}
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentRow(d: RecentDevice, nowSeconds: Long, actions: BridgeActions) {
	Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
		Row(horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically) {
			IconTile(AppIcons.Usb, tone = if (d.listed) TileTone.Primary else TileTone.Neutral, size = 40.dp)
			Column(Modifier.weight(1f)) {
				Text(d.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
				Hint(listOf(d.id.text, d.kindLabel ?: if (d.leftAlone) "Never touched" else "Not on the list", agoText(nowSeconds - d.time)).joinToString(" · "))
			}
			when {
				d.listed -> Unit
				d.leftAlone -> StatusPill(StatusKind.Off, "Left alone", compact = true)
				else -> ActionButton("Add", { actions.onAdd(d) }, style = ActionStyle.Tonal, glyph = AppIcons.Plus, height = 40.dp)
			}
		}
		val pills = d.did
		if (d.attached || pills.isNotEmpty()) {
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				if (d.attached) StatusPill(StatusKind.Info, "Plugged in", compact = true)
				for (p in pills) StatusPill(StatusKind.Ok, p, compact = true)
			}
		}
	}
}

/** The Hardware bridge: status, what to serve, which browsers, and what happened to the devices plugged in lately. */
@Composable
fun BridgeScreen(
	state: BridgeState, actions: BridgeActions, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null
) {
	Column(modifier.fillMaxSize().contentWidth()) {
		Column(Modifier.padding(horizontal = Space.S4).padding(top = Space.S4)) {
			ScreenHeader(
				"Hardware bridge", onBack = onBack, subtitle = "Let Chrome flash USB devices",
				actions = { HeaderAction(AppIcons.Refresh, "Refresh", actions.onRefresh) }
			)
		}
		LoadableContent(state.data, Modifier.weight(1f), loadingLabel = "Reading the device", onRetry = actions.onRefresh) { d, stale ->
			Column(
				Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.S4),
				verticalArrangement = Arrangement.spacedBy(Space.S4)
			) {
				if (stale != null) StaleBanner("Could not read the device. Showing what it said $stale.", onRefresh = actions.onRefresh)
				state.message?.let { Banner(it, kind = BannerKind.Caution, actionLabel = "Dismiss", onAction = actions.onDismissMessage) }
				StatusCard(status(d))
				if (d.helper != HelperCheck.READY) {
					Banner(
						if (d.helper == HelperCheck.MISSING) "Install the helper module in Setup" else "Update the helper module in Setup",
						kind = BannerKind.Caution, actionLabel = "Open Setup", onAction = actions.onOpenSetup
					)
				}
				if (d.hook == HookCheck.OFF) {
					Banner(
						"The system hooks are off. Turn the module on with the System framework scope.", kind = BannerKind.Info,
						actionLabel = "Turn on", onAction = actions.onTurnOnHooks
					)
				}
				SectionCard("Devices") {
					for (k in DeviceKind.entries) ToggleRow(k.label, k in d.settings.types, { actions.onType(k, it) }, caption = k.hint)
				}
				SectionCard("Browsers") {
					for (b in d.browsers) {
						ToggleRow(
							b.label, b.packageName in d.settings.browsers, { actions.onBrowser(b.packageName, it) },
							caption = if (b.packageName == BridgeSettings.DEFAULT_BROWSER) "No Allow dialog, no picker" else b.packageName
						)
					}
				}
				SectionCard("Recently plugged in") {
					if (d.recent.isEmpty()) Hint("Nothing plugged in yet. A device shows here with what the bridge did for it.")
					for (r in d.recent) RecentRow(r, d.readAt, actions)
				}
				if (d.settings.custom.isNotEmpty()) {
					SectionCard("Added by you") {
						for (c in d.settings.custom) {
							Row(horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically) {
								Column(Modifier.weight(1f)) {
									Text(c.name.ifEmpty { "Unknown device" }, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
									Hint(c.id.text)
								}
								ActionButton("Remove", { actions.onRemove(c.id) }, style = ActionStyle.Tonal, glyph = AppIcons.Trash, height = 40.dp)
							}
						}
					}
				}
			}
		}
	}
}
