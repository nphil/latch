package net.nateshome.rootmanager.feature.engines

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel

/** The Engines destination: release feeds, verified downloads, install flows and the confirm screen. */
object EnginesDestinations {
	/** The id the app registers this destination under. */
	const val ID = "engines"

	@Composable
	fun Content(env: EnginesEnvironment, modifier: Modifier = Modifier) {
		val vm = viewModel<EnginesViewModel>(key = "rm-engines", factory = EnginesViewModel.factory(env))
		val state by vm.state.collectAsState()
		// Back is swallowed while a flow runs, and steps back through the pages otherwise.
		BackHandler(enabled = state.page != Page.Overview) { vm.back() }
		val now = env.clockMillis()
		when (val page = state.page) {
			Page.Overview -> EnginesScreen(
				state.cards, now, modifier,
				OverviewActions(
					onUpdate = { vm.openPackage(it.id, update = true) },
					onManage = { vm.openPackage(it.id, update = false) },
					onRefresh = vm::refresh
				)
			)
			is Page.Package -> PackageScreen(
				page, modifier,
				PackageActions(
					onBack = vm::back,
					onRetry = vm::retryDownload,
					onChoose = vm::chooseRelease,
					onChoices = vm::setChoices,
					onPatch = vm::patchImage,
					onWrite = vm::requestWrite,
					onFixEnvironment = vm::fixEnvironment,
					onInstallModule = vm::installUpdate
				)
			)
			is Page.ConfirmWrite -> BootWriteScreen(page, modifier, onCancel = vm::cancelWrite, onConfirm = vm::confirmWrite)
			is Page.Console -> ConsoleScreen(page, modifier, ConsoleActions(onDone = vm::back, onReboot = vm::reboot))
		}
	}
}
