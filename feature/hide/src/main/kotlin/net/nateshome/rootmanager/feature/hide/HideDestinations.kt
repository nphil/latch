package net.nateshome.rootmanager.feature.hide

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.components.ResizableListDetailScaffold

/** The Hide root destination: install and update the hiding modules, choose apps, check an app. */
object HideDestinations {
	/** The id the app registers this destination under; also the deep link `hide`. */
	const val ID = "hide"

	@Composable
	fun Content(env: HideEnvironment, modifier: Modifier = Modifier) {
		val vm = viewModel<HideViewModel>(key = "rm-hide", factory = HideViewModel.factory(env))
		val state by vm.state.collectAsState()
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

/**
 * The layout alone, so screenshots can show any state. The list and the page beside it sit in the app's
 * resizable two-pane layout (same width, handle and remembered size as Root and Modules); on a phone it
 * shows one pane at a time. [HideState.page] stays the truth: the pane navigator follows it, and a back
 * gesture that pops the navigator is handed to [HideActions.onBack], which may refuse (a running console).
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun HideContent(state: HideState, modifier: Modifier, actions: HideActions) {
	val navigator = rememberListDetailPaneScaffoldNavigator<HidePage>(
		initialDestinationHistory = listOfNotNull(
			ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.List),
			state.page.takeIf { it != HidePage.OVERVIEW }?.let { ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.Detail, it) }
		)
	)
	val shown = navigator.currentDestination?.takeIf { it.pane == ListDetailPaneScaffoldRole.Detail }?.contentKey ?: HidePage.OVERVIEW
	// The screen moved on its own (a tap, the fingerprint console, a refused back): bring the panes along.
	LaunchedEffect(state.page, shown) {
		if (state.page == shown) return@LaunchedEffect
		if (state.page == HidePage.OVERVIEW) navigator.navigateBack() else navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, state.page)
	}
	// The pane layout moved first (the system back): tell the screen.
	LaunchedEffect(shown) {
		if (shown == HidePage.OVERVIEW && state.page != HidePage.OVERVIEW) actions.onBack()
	}
	ResizableListDetailScaffold(
		navigator = navigator,
		modifier = modifier,
		listPane = { AnimatedPane { HideOverviewScreen(state, actions, Modifier.fillMaxSize()) } },
		detailPane = {
			AnimatedPane {
				val twoPane = navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] != PaneAdaptedValue.Hidden
				Detail(state, actions, back = if (twoPane) null else actions.onBack, Modifier.fillMaxSize())
			}
		}
	)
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
