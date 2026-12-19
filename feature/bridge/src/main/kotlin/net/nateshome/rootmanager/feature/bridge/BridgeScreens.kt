package net.nateshome.rootmanager.feature.bridge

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

/** The status line and a sentence under it: what the bridge will do for the next device plugged in. */
private data class Status(val title: String, val hint: String, val ok: Boolean)

private fun status(d: BridgeData): Status = when {
	d.types.isEmpty() || d.settings.browsers.isEmpty() -> Status("Nothing is turned on", "Turn on a device type and a browser below", false)
	d.helper != HelperCheck.READY ->
		Status("Not ready yet", "The helper module needs " + if (d.helper == HelperCheck.MISSING) "installing" else "its update", false)
	d.hook == HookCheck.OFF -> Status("Not ready yet", "The system hooks are off", false)
	d.hook == HookCheck.RESTART -> Status("Almost ready", "Restart once to start the system hooks", false)
	d.coreBroken -> Status("Not fully working", "A system hook Chrome needs is not working", false)
	else -> Status(
		"Ready: " + d.types.joinToString(", ") { it.inSentence },
		if (d.attached > 0) (if (d.attached == 1) "1 device is plugged in now" else "${d.attached} devices are plugged in now") else "Plug a device in and the browser can use it",
		true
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
			IconTile(AppIcons.Usb, tone = if (s.ok) TileTone.Primary else TileTone.Neutral, size = 52.dp)
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
				Text(s.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
				Hint(s.hint)
			}
		}
	}
}

@Composable
private fun RecentRow(d: RecentDevice, nowSeconds: Long, actions: BridgeActions) {
	Row(horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically) {
		IconTile(AppIcons.Usb, tone = if (d.listed) TileTone.Primary else TileTone.Neutral, size = 40.dp)
		Column(Modifier.weight(1f)) {
			Text(d.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
			Hint(
				listOfNotNull(d.id.text, d.kindLabel, if (d.attached) "plugged in now" else agoText(nowSeconds - d.time)).joinToString(" · ")
			)
			val line = when {
				d.did.isNotEmpty() -> d.did.joinToString(", ")
				d.leftAlone -> "Left alone"
				d.listed -> null
				else -> "Not on the list"
			}
			if (line != null) Hint(line)
		}
		if (!d.listed && !d.leftAlone) ActionButton("Add", { actions.onAdd(d) }, style = ActionStyle.Tonal, glyph = AppIcons.Plus, height = 40.dp)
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
						"Turn on the system hooks", kind = BannerKind.Info,
						actionLabel = "Turn on", onAction = actions.onTurnOnHooks
					)
				}
				for (h in d.hookProblems) Banner("${HookIds.label(h.id)}: ${h.problem}", kind = BannerKind.Caution)
				SectionCard("Devices") {
					for (k in DeviceKind.entries) ToggleRow(k.label, k in d.settings.types, { actions.onType(k, it) }, caption = k.hint)
					for (c in d.settings.custom) {
						ToggleRow(c.name.ifEmpty { "Unknown device" }, true, { actions.onRemove(c.id) }, caption = "${c.id.text} · added by you")
					}
				}
				if (d.browsers.size > 1 || d.settings.browsers.isEmpty()) {
					SectionCard("Browsers") {
						for (b in d.browsers) ToggleRow(b.label, b.packageName in d.settings.browsers, { actions.onBrowser(b.packageName, it) })
					}
				}
				SectionCard("Recently plugged in") {
					if (d.recent.isEmpty()) Hint("Nothing plugged in yet")
					for (r in d.recent) RecentRow(r, d.readAt, actions)
				}
			}
		}
	}
}
