package net.nateshome.rootmanager.feature.ask

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.screens.AskChoice
import net.nateshome.rootmanager.ui.screens.AskPhase
import net.nateshome.rootmanager.ui.screens.AskRequest
import net.nateshome.rootmanager.ui.screens.AskWindow

/** What the Ask window shows right now. */
internal data class AskUi(val request: AskRequest, val phase: AskPhase, val remember: Boolean)

/** The window phase for a machine state; null when nothing is on screen. */
internal fun AskState.phase(canReopen: Boolean): AskPhase? = when (stage) {
	Stage.IDLE -> null
	Stage.ASKING, Stage.SAVING -> AskPhase.Asking(secondsLeft, AskRules.TIMEOUT_SECONDS)
	Stage.ALLOWED -> AskPhase.Allowed(always = decision == Decision.ALLOWED_ALWAYS, canReopen = canReopen)
}

/**
 * The app as the window names it: shared-uid apps list every label and package. The ADB shell shows a
 * computer glyph instead of an icon. [via] is the cleaned preview of what started the request, if any.
 */
internal fun AppIdentity.toRequest(icon: Painter?, via: String? = null): AskRequest =
	AskRequest(
		appLabel = label, packageName = packageText, uid = uid,
		icon = if (isAdbShell) null else icon,
		glyph = if (isAdbShell) AppIcons.Computer else null,
		via = via,
	)

/**
 * The Ask window floated over a dimmed screen. The scrim ignores taps: only the buttons and
 * Back decide, so a stray touch beside the window never denies a request.
 */
@Composable
internal fun AskScreen(
	ui: AskUi?,
	onRememberChange: (Boolean) -> Unit,
	onChoice: (AskChoice) -> Unit,
	onReopen: () -> Unit,
	onClose: () -> Unit,
	modifier: Modifier = Modifier,
) {
	Box(
		modifier
			.fillMaxSize()
			.background(Color.Black.copy(alpha = 0.5f))
			.windowInsetsPadding(WindowInsets.safeDrawing)
			.padding(16.dp),
		contentAlignment = Alignment.Center,
	) {
		if (ui != null) {
			AskWindow(ui.request, ui.phase, ui.remember, onRememberChange, onChoice, onReopen, onClose)
		}
	}
}
