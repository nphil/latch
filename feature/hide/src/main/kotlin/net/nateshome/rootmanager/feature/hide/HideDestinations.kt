package net.nateshome.rootmanager.feature.hide

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.Motion

/** The wide layout starts here: the overview stays on the left and the list or console opens beside it. */
private val WideFrom = 840.dp

private fun HidePage.depth() = if (this == HidePage.OVERVIEW) 0 else 1

/** The Hide root destination: install and update the hiding modules, choose apps, check an app. */
object HideDestinations {
	/** The id the app registers this destination under; also the deep link `hide`. */
	const val ID = "hide"

	@Composable
	fun Content(env: HideEnvironment, modifier: Modifier = Modifier) {
		val vm = viewModel<HideViewModel>(key = "rm-hide", factory = HideViewModel.factory(env))
		val state by vm.state.collectAsState()
		BackHandler(enabled = state.page != HidePage.OVERVIEW) { vm.back() }
		// HMA-OSS, the DenyList and the modules change outside this app: read them again on every return.
		LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.reload() }
		HideContent(
			state, modifier,
			HideActions(
				onRefresh = vm::refresh,
				onInstall = vm::requestInstall,
				onCancelInstall = vm::cancelInstall,
				onConfirmInstall = vm::confirmInstall,
				onEnforce = vm::setEnforce,
				onOpenEngines = env.onOpenEngines,
				onOpenDenyList = env.onOpenDenyList,
				onOpenApps = { vm.open(HidePage.APPS) },
				onOpenCheck = { vm.open(HidePage.CHECK) },
				onRefreshFingerprint = vm::refreshFingerprint,
				onOpenHma = vm::openHmaApp,
				onHidden = vm::setHidden,
				onCheck = vm::check,
				onUrl = vm::openUrl,
				onDismissMessage = vm::consumeMessage,
				onRetryHidden = vm::retryHidden,
				onDismissAppsMessage = vm::dismissAppsMessage,
				onBack = vm::back
			)
		)
	}
}

/** The layout alone, so screenshots can show any state. */
@Composable
fun HideContent(state: HideState, modifier: Modifier, actions: HideActions) {
	BoxWithConstraints(modifier.fillMaxSize()) {
		if (maxWidth >= WideFrom) {
			Row(Modifier.fillMaxSize()) {
				HideOverviewScreen(state, actions, Modifier.width(460.dp).fillMaxHeight())
				Detail(state, actions, back = null, Modifier.weight(1f).fillMaxHeight())
			}
		} else {
			val offsetPx = Motion.rememberAxisOffset()
			AnimatedContent(
				state.page, Modifier.fillMaxSize(),
				transitionSpec = { with(Motion) { drill({ it.depth() }, offsetPx) } },
				contentKey = { it.depth() },
				label = "hide page"
			) { page ->
				if (page == HidePage.OVERVIEW) HideOverviewScreen(state, actions)
				else Detail(state.copy(page = page), actions, back = actions.onBack, Modifier.fillMaxSize())
			}
		}
	}
}

@Composable
private fun Detail(state: HideState, actions: HideActions, back: (() -> Unit)?, modifier: Modifier) {
	when (state.page) {
		HidePage.OVERVIEW -> EmptyState("Choose Hidden apps or Check an app", modifier = modifier, icon = AppIcons.Hooks)
		HidePage.APPS -> HiddenAppsScreen(state.apps, actions, modifier, back, state.toggling, state.appsMessage)
		HidePage.CHECK -> CheckAppScreen(state.check, actions, modifier, back)
		HidePage.CONSOLE -> FingerprintConsole(state.console, actions, modifier, back)
	}
}
