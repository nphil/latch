package net.nateshome.rootmanager.app.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.LoadableContent
import net.nateshome.rootmanager.ui.components.IconTile
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StaleBanner
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.components.TileTone
import net.nateshome.rootmanager.ui.components.Tokens
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.components.ink
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.tones

data class HomeActions(
	val onOpenEngines: () -> Unit = {},
	val onOpenModules: () -> Unit = {},
	val onOpenUpdates: () -> Unit = {},
	val onOpenRoot: () -> Unit = {},
	val onOpenHide: () -> Unit = {},
	val onOpenSetup: () -> Unit = {},
	val onReboot: (RebootTarget) -> Unit = {},
	val onRefresh: () -> Unit = {},
	val onRemoveManagerHook: (String) -> Unit = {}
)

/** Two columns from this width; the page is capped at [WIDE_MAX] so cards never stretch. */
private val WIDE_AT = 720.dp
private val WIDE_MAX = 960.dp

/**
 * Home: two slim status pills (root, Xposed; each opens Engines), what needs attention, then counts of
 * modules and root access. Side by side when wide. The power button opens the reboot sheet (a grid of tiles); a tile asks
 * once more in a dialog before anything restarts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
	state: Loadable<HomeData>,
	modifier: Modifier = Modifier,
	actions: HomeActions = HomeActions(),
	message: String? = null,
	onDismissMessage: () -> Unit = {}
) {
	LoadableContent(state, modifier, onRetry = actions.onRefresh) { data, staleAge ->
		var sheetOpen by remember { mutableStateOf(false) }
		var pending by remember { mutableStateOf<RebootTarget?>(null) }
		val options = RebootOptions.forEngine(data.capabilities)
		BoxWithConstraints(modifier) {
			val wide = maxWidth >= WIDE_AT
			Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = Space.S4)) {
				Column(
					Modifier.contentWidth(if (wide) WIDE_MAX else Tokens.ContentMaxWidth).padding(horizontal = if (wide) Space.S6 else Space.S4),
					verticalArrangement = Arrangement.spacedBy(Space.S5)
				) {
					ScreenHeader(
						"Home",
						actions = {
							if (data.rootGranted) HeaderAction(AppIcons.Power, "Reboot menu") { sheetOpen = true }
						}
					)
					if (message != null) Banner(message, kind = BannerKind.Blocked, actionLabel = "Dismiss", onAction = onDismissMessage)
					data.managerHooks.forEach { module ->
						Banner(
							"$module can reach this app's root",
							kind = BannerKind.Blocked,
							actionLabel = "Remove",
							onAction = { actions.onRemoveManagerHook(module) }
						)
					}
					if (staleAge != null) StaleBanner(staleAge, onRefresh = actions.onRefresh)
					StatusRow(data, actions, wide)
					val attention = data.attention.isNotEmpty()
					if (wide) {
						Row(horizontalArrangement = Arrangement.spacedBy(Space.S5)) {
							if (attention) AttentionCard(data, actions, Modifier.weight(1.1f)) { target -> pending = target }
							CountsRow(data, actions, Modifier.weight(1f))
						}
					} else {
						if (attention) AttentionCard(data, actions) { target -> pending = target }
						CountsRow(data, actions)
					}
					Text(
						"Version ${data.appVersion}",
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}
			}
		}
		if (sheetOpen) {
			ModalBottomSheet(onDismissRequest = { sheetOpen = false }) {
				RebootSheetContent(options, onPick = { sheetOpen = false; pending = it.target })
			}
		}
		options.firstOrNull { it.target == pending }?.let { option ->
			BasicAlertDialog(onDismissRequest = { pending = null }) {
				Surface(shape = Tokens.CardShape, color = MaterialTheme.tones.raised, shadowElevation = 14.dp) {
					RebootConfirmContent(option, onConfirm = { pending = null; actions.onReboot(option.target) }, onCancel = { pending = null })
				}
			}
		}
	}
}

/** The reboot choices as glyph tiles, three then two, so no tile sits alone. Picking one leads to [RebootConfirmContent]. */
@Composable
fun RebootSheetContent(options: List<RebootOption>, onPick: (RebootOption) -> Unit, modifier: Modifier = Modifier) {
	Column(modifier.fillMaxWidth().padding(start = Space.S5, end = Space.S5, top = Space.S2, bottom = Space.S7), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
		options.chunked(3).forEach { row ->
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				row.forEach { RebootTile(it, Modifier.weight(1f), onPick) }
			}
		}
	}
}

@Composable
private fun RebootTile(option: RebootOption, modifier: Modifier, onPick: (RebootOption) -> Unit) {
	Surface(
		modifier.heightIn(min = 96.dp).clickable(role = Role.Button) { onPick(option) },
		shape = MaterialTheme.shapes.large,
		color = MaterialTheme.tones.card,
		contentColor = MaterialTheme.colorScheme.onSurface
	) {
		Column(
			Modifier.fillMaxWidth().padding(horizontal = Space.S2, vertical = Space.S3),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterVertically)
		) {
			IconTile(option.glyph, tone = TileTone.Secondary, size = 48.dp, glyphSize = 26.dp)
			Text(option.label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 1)
		}
	}
}

/** The last question before a restart: what it does, then Cancel or go. */
@Composable
fun RebootConfirmContent(option: RebootOption, onConfirm: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
	Column(modifier.padding(Space.S5), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
		Text("${option.label}?", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
		Text(option.effect, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
		EqualButtonRow(
			{ ActionButton("Cancel", onCancel, it, ActionStyle.Tonal, AppIcons.Close) },
			{ ActionButton(option.label, onConfirm, it, ActionStyle.Primary, option.glyph) }
		)
	}
}

/** Root and Xposed as two slim pills, each a tap target to the screen that manages it. */
@Composable
private fun StatusRow(data: HomeData, actions: HomeActions, wide: Boolean) {
	val colors = MaterialTheme.colorScheme
	val engineName = data.engineName
	val root: EnginePill = when {
		!data.rootGranted -> EnginePill("No root access", StatusKind.Bad, AppIcons.Close, "Root: no access", actions.onOpenSetup)
		!data.engine.installed -> EnginePill("Install $engineName", StatusKind.Off, AppIcons.Download, "Root: not installed", actions.onOpenEngines)
		else -> EnginePill("$engineName ${data.engine.version}", StatusKind.Ok, AppIcons.Check, "Root: active", actions.onOpenEngines)
	}
	val f = data.framework
	val xposed = if (f == null) {
		EnginePill("No framework running", StatusKind.Off, AppIcons.Dash, "Xposed: not installed", actions.onOpenEngines)
	} else {
		EnginePill("${data.frameworkName} ${f.version}", StatusKind.Ok, AppIcons.Check, "Xposed: active, ${f.enabledModules} modules on", actions.onOpenEngines, badge = f.enabledModules.toString())
	}
	if (wide) {
		Row(horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
			Pill(root, AppIcons.Root, colors.primaryContainer, Modifier.weight(1f))
			Pill(xposed, AppIcons.Hooks, colors.tertiaryContainer, Modifier.weight(1f))
		}
	} else {
		Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			Pill(root, AppIcons.Root, colors.primaryContainer, Modifier)
			Pill(xposed, AppIcons.Hooks, colors.tertiaryContainer, Modifier)
		}
	}
}

private class EnginePill(
	val label: String,
	val kind: StatusKind,
	val statusGlyph: ImageVector,
	val description: String,
	val onClick: () -> Unit,
	val badge: String? = null
)

/** One slim pill: engine glyph, name and version, an optional count, a status glyph. A faint container wash, no outline. */
@Composable
private fun Pill(p: EnginePill, glyph: ImageVector, wash: Color, modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	val tones = MaterialTheme.tones
	Surface(
		onClick = p.onClick,
		modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { contentDescription = "${p.label}. ${p.description}" },
		shape = CircleShape,
		color = tones.card,
		shadowElevation = tones.lift
	) {
		Row(
			Modifier.background(wash.copy(alpha = 0.4f)).padding(horizontal = Space.S5, vertical = Space.S2),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S3)
		) {
			Icon(glyph, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
			Text(p.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (p.badge != null) {
				Box(Modifier.heightIn(min = 24.dp).background(tones.well, CircleShape).padding(horizontal = Space.S2), Alignment.Center) {
					Text(p.badge, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1)
				}
			}
			Icon(p.statusGlyph, null, Modifier.size(20.dp), tint = p.kind.ink())
		}
	}
}

@Composable
private fun AttentionCard(data: HomeData, actions: HomeActions, modifier: Modifier = Modifier, askReboot: (RebootTarget) -> Unit) {
	val colors = MaterialTheme.colorScheme
	SectionCard("Needs attention", modifier, glyph = AppIcons.Warning, glyphTint = StatusKind.Warn.ink()) {
		Column {
			data.attention.forEach { item ->
				val open = when (item.action) {
					AttentionAction.OPEN_ENGINES -> actions.onOpenEngines
					AttentionAction.OPEN_UPDATES -> actions.onOpenUpdates
					AttentionAction.OPEN_SETUP -> actions.onOpenSetup
					AttentionAction.REBOOT -> ({ askReboot(RebootTarget.SYSTEM) })
				}
				// The engine update carries the one filled button of the page; the rest open on tap.
				val update = item.action == AttentionAction.OPEN_ENGINES && data.engineUpdate != null
				Row(
					Modifier
						.fillMaxWidth()
						.heightIn(min = 60.dp)
						.then(if (update) Modifier else Modifier.clickable(role = Role.Button, onClick = open)),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(Space.S3)
				) {
					Icon(item.kind.glyph, "Needs attention", Modifier.size(24.dp), tint = item.kind.ink())
					Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
					if (update) {
						ActionButton("Update", open, style = ActionStyle.Primary, glyph = AppIcons.Download, height = Tokens.ButtonHeight)
					} else {
						Icon(AppIcons.ChevronRight, null, tint = colors.onSurfaceVariant)
					}
				}
			}
		}
	}
}

/** Modules and root access, two tiles of the same height. Each opens its screen. */
@Composable
private fun CountsRow(data: HomeData, actions: HomeActions, modifier: Modifier = Modifier) {
	Row(modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
		ModulesTile(data, actions, Modifier.weight(1f).fillMaxHeight())
		RootAccessTile(data, actions, Modifier.weight(1f).fillMaxHeight())
	}
}

@Composable
private fun CountTile(title: String, glyph: ImageVector, tone: TileTone, onClick: () -> Unit, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
	val tones = MaterialTheme.tones
	Surface(onClick = onClick, modifier = modifier, shape = Tokens.CardShape, color = tones.card, shadowElevation = tones.lift) {
		Column(Modifier.fillMaxWidth().padding(Space.S5), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				IconTile(glyph, tone = tone, size = 36.dp, glyphSize = 20.dp)
				Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
			}
			content()
		}
	}
}

@Composable
private fun ModulesTile(data: HomeData, actions: HomeActions, modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	val off = data.modules.count { !it.enabled }
	CountTile("Modules", AppIcons.Modules, TileTone.Secondary, actions.onOpenModules, modifier) {
		if (data.modules.isEmpty()) {
			Text("None installed", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
		} else {
			Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
				Text("${data.modules.size}", style = MaterialTheme.typography.displayMedium, color = colors.onSurface)
				Text("installed", Modifier.padding(bottom = Space.S3), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
			}
			Row(horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
				Count(AppIcons.Check, "${data.modules.size - off} on", StatusKind.Ok)
				if (off > 0) Count(AppIcons.Close, "$off off", StatusKind.Off)
			}
		}
		if (data.moduleUpdateCount > 0) {
			val n = data.moduleUpdateCount
			StatusPill(StatusKind.Warn, if (n == 1) "1 update" else "$n updates", glyph = AppIcons.Download)
		}
	}
}

@Composable
private fun RootAccessTile(data: HomeData, actions: HomeActions, modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	val counts = data.grantCounts
	CountTile("Root access", AppIcons.Root, TileTone.Tertiary, actions.onOpenRoot, modifier) {
		if (counts == null) {
			Text("Unavailable: the list of apps could not be read", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
		} else if (counts.allowed + counts.restricted + counts.denied == 0) {
			Text("No app has asked yet", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
		} else {
			Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				Count(AppIcons.Check, "${counts.allowed} allowed", StatusKind.Ok)
				if (counts.restricted > 0) Count(AppIcons.Info, "${counts.restricted} restricted", StatusKind.Info)
				Count(AppIcons.Close, "${counts.denied} denied", StatusKind.Bad)
			}
		}
		ActionButton("Hide root", actions.onOpenHide, style = ActionStyle.Tonal, glyph = AppIcons.Hooks)
	}
}

/** A count with its status glyph and one word: "4 allowed". One text node, so it reads as one phrase. */
@Composable
private fun Count(glyph: ImageVector, text: String, kind: StatusKind) {
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
		Icon(glyph, null, Modifier.size(20.dp), tint = kind.ink())
		Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
	}
}
