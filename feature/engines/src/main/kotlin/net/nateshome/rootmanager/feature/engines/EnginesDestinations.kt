package net.nateshome.rootmanager.feature.engines

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import net.nateshome.rootmanager.ui.theme.Motion

/** The Engines destination: release feeds, verified downloads, install flows and the confirm screen. */
object EnginesDestinations {
	/** The id the app registers this destination under. */
	const val ID = "engines"

	@Composable
	fun Content(
		env: EnginesEnvironment,
		modifier: Modifier = Modifier,
		onOpenXposedLogs: (() -> Unit)? = null,
		onOpenXposedSettings: (() -> Unit)? = null
	) {
		val vm = viewModel<EnginesViewModel>(key = "rm-engines", factory = EnginesViewModel.factory(env))
		val state by vm.state.collectAsState()
		// Back is swallowed while a flow runs, and steps back through the pages otherwise.
		BackHandler(enabled = state.page != Page.Overview) { vm.back() }
		val now = env.clockMillis()
		val resolver = LocalContext.current.contentResolver
		val scope = rememberCoroutineScope()
		val console = state.page as? Page.Console
		val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
			val text = console?.lines?.joinToString("\n").orEmpty()
			if (uri != null) scope.launch(Dispatchers.IO) { resolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
		}
		val offsetPx = Motion.rememberAxisOffset()
		// Overview > package > confirm or console: each step slides in, Back slides out; same-step updates do not animate.
		AnimatedContent(
			state.page, Modifier.fillMaxSize(),
			transitionSpec = { with(Motion) { drill({ it.depth() }, offsetPx) } },
			contentKey = { it::class },
			label = "engines page"
		) { page -> when (page) {
			Page.Overview -> EnginesScreen(
				state.cards, now, Modifier.fillMaxSize(),
				OverviewActions(
					onUpdate = { vm.openPackage(it.id, update = true) },
					onManage = { vm.openPackage(it.id, update = false) },
					onRefresh = vm::refresh,
					onReboot = { vm.reboot(soft = false) },
					onOpenFrameworkLogs = onOpenXposedLogs,
					onOpenFrameworkSettings = onOpenXposedSettings
				)
			)
			is Page.Package -> PackageScreen(
				page, Modifier.fillMaxSize(),
				PackageActions(
					onBack = vm::back,
					onRetry = vm::retryDownload,
					onChoose = vm::chooseRelease,
					onChoices = vm::setChoices,
					onPatch = vm::patchImage,
					onWrite = vm::requestWrite,
					onFixEnvironment = vm::fixEnvironment,
					onInstallModule = vm::installUpdate,
					onAcceptUnverified = vm::acceptUnverified
				)
			)
			is Page.ConfirmWrite -> BootWriteScreen(page, Modifier.fillMaxSize(), onCancel = vm::cancelWrite, onConfirm = vm::confirmWrite)
			is Page.Console -> ConsoleScreen(page, Modifier.fillMaxSize(), ConsoleActions(onDone = vm::back, onReboot = vm::reboot, onSaveLog = { saver.launch(logName(page)) }, onRetry = vm::retry))
		} }
	}
}

private fun Page.depth(): Int = when (this) {
	Page.Overview -> 0
	is Page.Package -> 1
	else -> 2
}

/** Suggested file name for Save log. */
private fun logName(page: Page): String {
	val title = (page as? Page.Console)?.title.orEmpty().replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_')
	return "${title.ifEmpty { "engine" }}.log"
}
