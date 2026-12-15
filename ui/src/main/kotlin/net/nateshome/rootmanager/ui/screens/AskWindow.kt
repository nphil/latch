package net.nateshome.rootmanager.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import net.nateshome.rootmanager.ui.components.IconTile
import net.nateshome.rootmanager.ui.components.TileTone
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.Tokens
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.MonoTextStyle
import net.nateshome.rootmanager.ui.theme.status
import net.nateshome.rootmanager.ui.theme.tones

/**
 * What the person chose. [ALLOW_10_MIN] is "Allow this time" (a ten-minute grant; the window says "Lasts 10 minutes");
 * [ALWAYS_ALLOW] and [ALWAYS_DENY] are remembered.
 */
enum class AskChoice { ALLOW_10_MIN, ALWAYS_ALLOW, DENY, ALWAYS_DENY }

/**
 * The app that asked. [icon] is its launcher icon; without one the tile shows [glyph] (a computer for
 * the ADB shell) or a neutral glyph. [via] is a short, already redacted line naming the process that
 * started the request, when it could be found; null shows nothing.
 */
data class AskRequest(
	val appLabel: String,
	val packageName: String,
	val uid: Int,
	val icon: Painter? = null,
	val glyph: ImageVector? = null,
	val via: String? = null
)

sealed interface AskPhase {
	/** Waiting for a choice; no choice by [totalSeconds] means deny, nothing stored. */
	data class Asking(val secondsLeft: Int, val totalSeconds: Int = 30) : AskPhase

	/**
	 * Allowed. The app's first attempt was already refused, so [canReopen] offers to open it again.
	 */
	data class Allowed(val always: Boolean, val canReopen: Boolean) : AskPhase
}

/** The text column of the window: the app icon (48 dp) plus its gap. Everything under the header starts here. */
private val Gutter = 64.dp

/**
 * The Ask window, a raised 32 dp dialog: an app tried to use root and was refused. Stateless; the Ask
 * activity owns the countdown and the remember flag (ticked by default, so the buttons read
 * "Always allow" / "Always deny"). One left text column (the header text, Details, the countdown
 * and Remember all start on it) and one right edge for the buttons, which span the full inner width.
 * The requesting app's own icon is the only picture.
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
) {
	val colors = MaterialTheme.colorScheme
	Surface(
		modifier.widthIn(max = 400.dp).fillMaxWidth(),
		shape = Tokens.CardShape,
		color = MaterialTheme.tones.raised,
		shadowElevation = 14.dp
	) {
		Column(Modifier.padding(Space.S6)) {
			// TalkBack order: who is asking, then the countdown, Remember, and the buttons.
			Row(
				Modifier.traversalSlot(0f),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(Space.S4)
			) {
				AppIconSlot(request)
				Column(Modifier.weight(1f)) {
					Text(
						request.appLabel,
						Modifier.semantics { heading() },
						style = MaterialTheme.typography.titleMedium,
						color = colors.onSurface,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis
					)
					Text("wants root access", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
				}
			}
			Column(Modifier.padding(start = Gutter)) {
				Spacer(Modifier.height(Space.S2))
				request.via?.let { Via(it) }
				Details(request.packageName)
				when (phase) {
					is AskPhase.Asking -> AskingFields(phase, remember, onRememberChange)
					is AskPhase.Allowed -> AllowedStatus(phase)
				}
			}
			// The buttons own the full inner width (the right edge is the dialog's), so the glyph-led pair stays on one line.
			Spacer(Modifier.height(Space.S6))
			Box(Modifier.traversalSlot(3f)) {
				when (phase) {
					is AskPhase.Asking -> AskingButtons(remember, onChoice)
					is AskPhase.Allowed -> AllowedButtons(phase, onReopen, onClose)
				}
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
	Column(Modifier.traversalSlot(0.5f)) {
		TextButton(
			onClick = { open = !open },
			contentPadding = PaddingValues(end = Space.S2),
			modifier = Modifier.semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
			colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant)
		) {
			Text("Details", style = MaterialTheme.typography.labelLarge)
			Icon(if (open) AppIcons.ChevronDown else AppIcons.ChevronRight, null, Modifier.padding(start = Space.S1).size(18.dp))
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
						color = colors.surfaceContainerHighest,
						modifier = Modifier.minimumInteractiveComponentSize().semantics {
							contentDescription = "${all.size - 1} more packages"
							stateDescription = if (listAll) "Expanded" else "Collapsed"
						}
					) {
						Text(
							"+${all.size - 1}",
							Modifier.heightIn(min = Tokens.ChipHeight).padding(horizontal = Space.S3, vertical = Space.S1),
							style = MaterialTheme.typography.labelLarge,
							color = colors.onSurfaceVariant,
							maxLines = 1
						)
					}
				}
			}
			if (listAll) all.drop(1).forEach { Text(it, style = MonoTextStyle, color = colors.onSurfaceVariant) }
		}
	}
}

/** What started the request, one or two lines of plain text (never markup). */
@Composable
private fun Via(via: String) {
	Text(
		"Started by: $via",
		Modifier.traversalSlot(0.4f),
		style = MonoTextStyle,
		color = MaterialTheme.colorScheme.onSurfaceVariant,
		maxLines = 2,
		overflow = TextOverflow.Ellipsis
	)
}

/** The app's own icon at 48 dp; without one, a glyph tile. */
@Composable
private fun AppIconSlot(request: AskRequest) {
	if (request.icon != null) {
		Image(request.icon, contentDescription = null, Modifier.size(48.dp))
	} else {
		IconTile(request.glyph ?: AppIcons.Modules, tone = TileTone.Neutral, size = 48.dp, glyphSize = 24.dp)
	}
}

@Composable
private fun AskingFields(phase: AskPhase.Asking, remember: Boolean, onRememberChange: (Boolean) -> Unit) {
	val colors = MaterialTheme.colorScheme
	Spacer(Modifier.height(Space.S2))
	Row(
		Modifier.traversalSlot(1f).fillMaxWidth().semantics(mergeDescendants = true) {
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
	Spacer(Modifier.height(Space.S2))
	Row(
		Modifier
			.traversalSlot(2f)
			.fillMaxWidth()
			.heightIn(min = Tokens.ButtonHeight)
			.toggleable(value = remember, role = Role.Checkbox, onValueChange = onRememberChange),
		verticalAlignment = Alignment.CenterVertically
	) {
		// The 48 dp touch box of a checkbox hides a 18 dp square; line that square up with the text column.
		Box(Modifier.size(width = 18.dp, height = Tokens.ButtonHeight), contentAlignment = Alignment.Center) {
			Checkbox(checked = remember, onCheckedChange = null, modifier = Modifier.requiredSize(Tokens.ButtonHeight))
		}
		Text("Remember my choice", Modifier.padding(start = Space.S3), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskingButtons(remember: Boolean, onChoice: (AskChoice) -> Unit) {
	Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Space.S2)) {
		// A glyph-led pair on the dialog's right edge; wraps onto two right-aligned lines at large text.
		FlowRow(
			Modifier.fillMaxWidth(),
			horizontalArrangement = Arrangement.spacedBy(Space.S2, Alignment.End),
			verticalArrangement = Arrangement.spacedBy(Space.S2)
		) {
			ActionButton(
				if (remember) "Always deny" else "Deny this time",
				{ onChoice(if (remember) AskChoice.ALWAYS_DENY else AskChoice.DENY) },
				style = ActionStyle.DangerTonal, glyph = AppIcons.Close
			)
			ActionButton(
				if (remember) "Always allow" else "Allow this time",
				{ onChoice(if (remember) AskChoice.ALWAYS_ALLOW else AskChoice.ALLOW_10_MIN) },
				style = ActionStyle.Primary, glyph = AppIcons.Check, height = Tokens.ButtonHeight
			)
		}
		// "Allow this time" is not one request: the app may use root freely for the whole grant.
		if (!remember) {
			Text("Lasts 10 minutes", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

@Composable
private fun AllowedStatus(phase: AskPhase.Allowed) {
	Spacer(Modifier.height(Space.S2))
	Row(
		Modifier.traversalSlot(1f).heightIn(min = Tokens.ButtonHeight),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.S2)
	) {
		Icon(AppIcons.Check, null, Modifier.size(20.dp), tint = MaterialTheme.status.ok)
		Text(
			if (phase.always) "Always allowed" else "Allowed this time",
			style = MaterialTheme.typography.titleSmall,
			color = MaterialTheme.colorScheme.onSurface
		)
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllowedButtons(phase: AskPhase.Allowed, onReopen: () -> Unit, onClose: () -> Unit) {
	FlowRow(
		Modifier.fillMaxWidth(),
		horizontalArrangement = Arrangement.spacedBy(Space.S2, Alignment.End),
		verticalArrangement = Arrangement.spacedBy(Space.S2)
	) {
		if (phase.canReopen) ActionButton("Reopen", onReopen, style = ActionStyle.Tonal, glyph = AppIcons.OpenOut)
		ActionButton("Done", onClose, style = ActionStyle.Tonal)
	}
}
