package net.nateshome.rootmanager.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.MonoTextStyle
import net.nateshome.rootmanager.ui.theme.status

/** What the person chose. Allow without "remember" is a 10 minute grant; with it, a permanent one. */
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
 * owns the countdown and the remember flag. [brandMark] draws the app's own icon in the header.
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
		modifier.widthIn(max = 420.dp).fillMaxWidth(),
		shape = MaterialTheme.shapes.extraLarge,
		color = colors.surfaceContainerHigh,
		tonalElevation = 3.dp
	) {
		Column(Modifier.padding(Space.S6), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
				if (brandMark != null) Box(Modifier.size(28.dp)) { brandMark() }
				Text("Root request", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
			}
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
				AppIconSlot(request.icon)
				Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
					Text(request.appLabel, style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
					Text(request.packageName, style = MonoTextStyle, color = colors.onSurfaceVariant)
					Text("uid ${request.uid}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
				}
			}
			when (phase) {
				is AskPhase.Asking -> AskingBody(request, phase, remember, onRememberChange, onChoice)
				is AskPhase.Allowed -> AllowedBody(request, phase, onReopen, onClose)
			}
		}
	}
}

@Composable
private fun AppIconSlot(icon: Painter?) {
	if (icon != null) {
		Image(icon, contentDescription = null, Modifier.size(56.dp))
	} else {
		Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(56.dp)) {
			Box(contentAlignment = Alignment.Center) {
				Icon(AppIcons.Modules, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
			}
		}
	}
}

@Composable
private fun AskingBody(
	request: AskRequest,
	phase: AskPhase.Asking,
	remember: Boolean,
	onRememberChange: (Boolean) -> Unit,
	onChoice: (AskChoice) -> Unit
) {
	val colors = MaterialTheme.colorScheme
	Text("${request.appLabel} wants to run commands as root.", style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
	Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
		LinearProgressIndicator(
			progress = { (phase.secondsLeft.coerceAtLeast(0).toFloat() / phase.totalSeconds).coerceIn(0f, 1f) },
			modifier = Modifier.fillMaxWidth()
		)
		Text("Denies itself in ${phase.secondsLeft} s", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
	}
	Row(
		Modifier
			.fillMaxWidth()
			.heightIn(min = Space.Target)
			.clickable(role = Role.Checkbox) { onRememberChange(!remember) },
		verticalAlignment = Alignment.CenterVertically
	) {
		Checkbox(checked = remember, onCheckedChange = null, modifier = Modifier.padding(end = Space.S3))
		Text("Remember my choice", style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
	}
	Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
		Button(
			onClick = { onChoice(if (remember) AskChoice.ALWAYS_ALLOW else AskChoice.ALLOW_10_MIN) },
			modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
		) {
			Icon(AppIcons.Check, null, Modifier.size(18.dp))
			Text(if (remember) "Always allow" else "Allow for 10 min", Modifier.padding(start = Space.S2))
		}
		OutlinedButton(
			onClick = { onChoice(if (remember) AskChoice.ALWAYS_DENY else AskChoice.DENY) },
			modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
		) {
			Icon(AppIcons.Close, null, Modifier.size(18.dp), tint = MaterialTheme.status.bad)
			Text(if (remember) "Always deny" else "Deny", Modifier.padding(start = Space.S2), color = MaterialTheme.status.bad)
		}
	}
}

@Composable
private fun AllowedBody(request: AskRequest, phase: AskPhase.Allowed, onReopen: () -> Unit, onClose: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
		Icon(AppIcons.Check, null, Modifier.size(20.dp), tint = MaterialTheme.status.ok)
		Text(
			if (phase.always) "Always allowed" else "Allowed for 10 min",
			style = MaterialTheme.typography.titleMedium,
			color = colors.onSurface
		)
	}
	if (phase.canReopen) {
		Text(
			"${request.appLabel}'s first try was refused. Open it again to retry.",
			style = MaterialTheme.typography.bodyLarge,
			color = colors.onSurface
		)
	}
	Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
		if (phase.canReopen) {
			Button(onClick = onReopen, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
				Icon(AppIcons.OpenOut, null, Modifier.size(18.dp))
				Text("Reopen ${request.appLabel}", Modifier.padding(start = Space.S2))
			}
		}
		TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Done") }
	}
}
