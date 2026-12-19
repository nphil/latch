package net.nateshome.rootmanager.feature.bridge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay

/** The Hardware bridge destination: what the bridge serves, for which browsers, and what happened to the devices plugged in lately. */
object BridgeDestinations {
	/** The id the app registers this destination under; also the deep link `bridge`. */
	const val ID = "bridge"

	@Composable
	fun Content(env: BridgeEnvironment, modifier: Modifier = Modifier) {
		val vm = viewModel<BridgeViewModel>(key = "rm-bridge", factory = BridgeViewModel.factory(env))
		val state by vm.state.collectAsState()
		// Setup and Vector change outside this screen: read again on every return, and keep the list live while it is open.
		LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
		val lifecycle = LocalLifecycleOwner.current.lifecycle
		LaunchedEffect(lifecycle) {
			lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				while (true) {
					delay(POLL_MS)
					vm.reload()
				}
			}
		}
		BridgeScreen(
			state,
			BridgeActions(
				onRefresh = vm::refresh,
				onType = vm::setType,
				onBrowser = vm::setBrowser,
				onAdd = vm::add,
				onRemove = vm::remove,
				onTurnOnHooks = vm::turnOnHooks,
				onOpenSetup = env.onOpenSetup,
				onDismissMessage = vm::consumeMessage
			),
			modifier = modifier
		)
	}

	private const val POLL_MS = 4_000L
}
