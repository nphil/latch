package net.nateshome.rootmanager.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.Tokens
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.MonoTextStyle
import net.nateshome.rootmanager.ui.theme.status

/**
 * What the person chose. [ALLOW_10_MIN] is "Allow this time" (a short grant, no minutes shown);
 * [ALWAYS_ALLOW] and [ALWAYS_DENY] are remembered.
 */
enum class AskChoice { ALLOW_10_MIN, ALWAYS_ALLOW, DENY, ALWAYS_DENY }

/** The app that asked. [icon] is its launcher icon; null shows a neutral glyph. */
data class AskRequest(
	val appLabel: String,
	val packageName: String,
	val uid: Int,
	val icon: Painter? = null
)

sealed interface AskPhase {
	/** Waiting for a choice; no choice by [totalSeconds] means deny, nothing stored. */
	data class Asking(val secondsLeft: Int, val totalSeconds: Int = 30) : AskPhase

	/**
	 * Allowed. The app's first attempt was already refused, so [canReopen] offers to open it again.
	 */
	data class Allowed(val always: Boolean, val canReopen: Boolean) : AskPhase
}

/**
 * The Ask window: an app tried to use root and was refused. Stateless; the Ask activity
 * owns the countdown and the remember flag (ticked by default, so the buttons read
 * "Always allow" / "Always deny"). [brandMark] draws this app's own mark in the header.
 */
@Composable
fun AskWindow(
	request: AskRequest,
	phase: AskPhase,
	remember: Boolean,
	onRememberChange: (Boolean) -> Unit,
	onChoice: (AskChoice) -> Unit,
	onReopen: () -> Unit,
	onClose: () -> Unit,
	modifier: Modifier = Modifier,
	brandMark: (@Composable () -> Unit)? = null
) {
	val colors = MaterialTheme.colorScheme
	Surface(
		modifier.widthIn(max = 400.dp).fillMaxWidth(),
		shape = MaterialTheme.shapes.extraLarge,
		color = colors.surfaceContainerHighest,
		tonalElevation = 6.dp,
		shadowElevation = 6.dp,
		border = BorderStroke(1.dp, colors.outlineVariant)
	) {
		Column(Modifier.padding(Space.S6), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
			// TalkBack order: who is asking, then the countdown, Remember, and the buttons.
			Column(Modifier.traversalSlot(0f), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
					if (brandMark != null) Box(Modifier.size(28.dp)) { brandMark() }
					Text("Root request", Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
				}
				Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
					AppIconSlot(request)
					Text(
						request.appLabel,
						Modifier.weight(1f).semantics { heading() },
						style = MaterialTheme.typography.titleMedium,
						color = colors.onSurface,
						maxLines = 2,
						overflow = TextOverflow.Ellipsis
					)
				}
				Details(request.packageName)
			}
			when (phase) {
				is AskPhase.Asking -> AskingBody(phase, remember, onRememberChange, onChoice)
				is AskPhase.Allowed -> AllowedBody(request, phase, onReopen, onClose)
			}
		}
	}
}

/** One stop in the reading order; the slots of a window are read in ascending [index]. */
private fun Modifier.traversalSlot(index: Float): Modifier = semantics {
	isTraversalGroup = true
	traversalIndex = index
}

/**
 * Secondary detail, closed by default: the package name. Apps sharing a uid arrive as a comma
 * list; the rest sit behind a "+N" chip that lists them all.
 */
@Composable
private fun Details(packageText: String) {
	val colors = MaterialTheme.colorScheme
	val all = remember(packageText) { packageText.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
	var open by rememberSaveable { mutableStateOf(false) }
	var listAll by rememberSaveable { mutableStateOf(false) }
	Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
		Row(
			Modifier
				.heightIn(min = Tokens.ButtonHeight)
				.clickable(role = Role.Button, onClick = { open = !open })
				.semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.S1)
		) {
			Text("Details", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
			Icon(if (open) AppIcons.ChevronDown else AppIcons.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
		}
		if (open) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
				Text(
					all.firstOrNull().orEmpty(), Modifier.weight(1f, fill = false),
					style = MonoTextStyle, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
				)
				if (all.size > 1) {
					Surface(
						onClick = { listAll = !listAll },
						shape = Tokens.ChipShape,
						color = colors.secondaryContainer,
						modifier = Modifier.minimumInteractiveComponentSize().semantics {
							contentDescription = "${all.size - 1} more packages"
							stateDescription = if (listAll) "Expanded" else "Collapsed"
						}
					) {
						Text(
							"+${all.size - 1}",
							Modifier.heightIn(min = Tokens.ChipHeight).padding(horizontal = Space.S3, vertical = Space.S1),
							style = MaterialTheme.typography.labelLarge,
							color = colors.onSecondaryContainer,
							maxLines = 1
						)
					}
				}
			}
			if (listAll) all.drop(1).forEach { Text(it, style = MonoTextStyle, color = colors.onSurfaceVariant) }
		}
	}
}

/** The app's own icon; without one, a neutral glyph on a tonal disc. */
@Composable
private fun AppIconSlot(request: AskRequest) {
	if (request.icon != null) {
		Image(request.icon, contentDescription = null, Modifier.size(40.dp))
	} else {
		Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp)) {
			Box(contentAlignment = Alignment.Center) {
				Icon(AppIcons.Modules, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimary)
			}
		}
	}
}

@Composable
private fun AskingBody(
	phase: AskPhase.Asking,
	remember: Boolean,
	onRememberChange: (Boolean) -> Unit,
	onChoice: (AskChoice) -> Unit
) {
	val colors = MaterialTheme.colorScheme
	Row(
		Modifier.traversalSlot(1f).semantics(mergeDescendants = true) {
			contentDescription = "Denies itself in ${phase.secondsLeft} seconds"
		},
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S3)
	) {
		LinearProgressIndicator(
			progress = { (phase.secondsLeft.coerceAtLeast(0).toFloat() / phase.totalSeconds).coerceIn(0f, 1f) },
			modifier = Modifier.weight(1f),
			trackColor = colors.outlineVariant,
			gapSize = 0.dp,
			drawStopIndicator = {}
		)
		Text("${phase.secondsLeft} s", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
	}
	Row(
		Modifier
			.traversalSlot(2f)
			.fillMaxWidth()
			.heightIn(min = Tokens.ButtonHeight)
			.toggleable(value = remember, role = Role.Checkbox, onValueChange = onRememberChange),
		verticalAlignment = Alignment.CenterVertically
	) {
		Checkbox(checked = remember, onCheckedChange = null, modifier = Modifier.padding(end = Space.S3))
		Text("Remember", style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
	}
	val allowLabel = if (remember) "Always allow" else "Allow this time"
	val denyLabel = if (remember) "Always deny" else "Deny this time"
	val allow = { onChoice(if (remember) AskChoice.ALWAYS_ALLOW else AskChoice.ALLOW_10_MIN) }
	val deny = { onChoice(if (remember) AskChoice.ALWAYS_DENY else AskChoice.DENY) }
	Box(Modifier.traversalSlot(3f)) {
		if (LocalDensity.current.fontScale <= 1.3f) {
			// Side by side while the labels fit on one line; stacked at large text.
			EqualButtonRow(
				{ m -> ActionButton(denyLabel, deny, m, ActionStyle.DangerTonal, AppIcons.Close) },
				{ m -> ActionButton(allowLabel, allow, m, ActionStyle.Primary, AppIcons.Check, height = Tokens.ButtonHeight) }
			)
		} else {
			Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				ActionButton(allowLabel, allow, Modifier.fillMaxWidth(), ActionStyle.Primary, AppIcons.Check, height = Tokens.ButtonHeight)
				ActionButton(denyLabel, deny, Modifier.fillMaxWidth(), ActionStyle.DangerTonal, AppIcons.Close)
			}
		}
	}
}

@Composable
private fun AllowedBody(request: AskRequest, phase: AskPhase.Allowed, onReopen: () -> Unit, onClose: () -> Unit) {
	Row(Modifier.traversalSlot(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
		Icon(AppIcons.Check, null, Modifier.size(20.dp), tint = MaterialTheme.status.ok)
		Text(
			if (phase.always) "Always allowed" else "Allowed this time",
			style = MaterialTheme.typography.titleMedium,
			color = MaterialTheme.colorScheme.onSurface
		)
	}
	Column(Modifier.traversalSlot(2f)) {
		if (phase.canReopen) {
			EqualButtonRow(
				{ m -> ActionButton("Reopen", onReopen, m, ActionStyle.Tonal, AppIcons.OpenOut, height = Tokens.ButtonHeight) },
				{ m -> ActionButton("Done", onClose, m, ActionStyle.Tonal, AppIcons.Check, height = Tokens.ButtonHeight) }
			)
		} else {
			ActionButton("Done", onClose, Modifier.fillMaxWidth(), ActionStyle.Tonal, AppIcons.Check, height = Tokens.ButtonHeight)
		}
	}
}
