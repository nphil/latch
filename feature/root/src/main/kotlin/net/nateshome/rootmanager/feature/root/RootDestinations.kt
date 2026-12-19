package net.nateshome.rootmanager.feature.root

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import net.nateshome.rootmanager.core.apps.AppSigners
import net.nateshome.rootmanager.core.apps.InstalledApps
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import net.nateshome.rootmanager.ui.theme.Motion
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.ui.shell.Destinations

/**
 * What the Root destination needs from the app. [saveText] stores a log (name, text) where the
 * user picks; [authenticate] asks for the device lock before root is allowed or revoked.
 */
class RootEnvironment(
	val engine: RootEngine,
	val audit: AuditLog,
	val apps: InstalledApps,
	/** Signing-certificate digests, to check a uid still belongs to the app that was shown. */
	val signers: AppSigners,
	val saveText: (name: String, text: String) -> Unit = { _, _ -> },
	val authenticate: suspend () -> Boolean = { true },
	val clockMillis: () -> Long = System::currentTimeMillis,
	/** Uids whose root-use notice is off (this app's own setting), and how to change one. */
	val noticeOff: Flow<Set<Int>> = emptyFlow(),
	val setNotice: suspend (uid: Int, on: Boolean) -> Unit = { _, _ -> },
	/** Opens the Hide root screens; null hides the entry on the Root list. */
	val onOpenHide: (() -> Unit)? = null,
	/** Opens the Hardware bridge screen; null hides the entry on the Root list. */
	val onOpenBridge: (() -> Unit)? = null,
	/** An app's launcher icon by package; null shows the neutral glyph tile. */
	val icon: suspend (packageName: String) -> ImageBitmap? = { null },
	/** The Root list as last read (null on the first run): the tab opens on it and refreshes in place. */
	val initial: RootSnapshot? = null,
	/** Called with each fresh read so the app can keep it for the next start. */
	val onSnapshot: (RootSnapshot) -> Unit = {}
)

/** A screen inside the Root tab, for deep links. DenyList, engine settings and logs are standalone: see [RootDestinations]. */
enum class RootSection { ROOT, PICKER }

/** The Root tab of the app shell, plus the standalone screens other places open. */
object RootDestinations {
	/** Id of the shell destination this entry serves. */
	const val ID: String = Destinations.ROOT

	/**
	 * Root list and detail (list-detail panes), with the app picker one step in. System Back from the
	 * picker returns to the list; from the list it is left to the app.
	 */
	@Composable
	fun Content(
		env: RootEnvironment,
		modifier: Modifier = Modifier,
		initialUid: Int? = null,
		initialScreen: RootSection = RootSection.ROOT
	) {
		CompositionLocalProvider(LocalAppIcon provides env.icon) { Sections(env, modifier, initialUid, initialScreen) }
	}

	/** Root engine settings (Zygisk, access, notifications). [onBack] is the app's navigator; no Back is handled here. */
	@Composable
	fun EngineSettings(env: RootEnvironment, onBack: () -> Unit, modifier: Modifier = Modifier) {
		val vm = viewModel<SettingsViewModel>(key = "rm-root-settings", factory = SettingsViewModel.factory(env.engine, env.audit, env.clockMillis))
		val state by vm.state.collectAsState()
		EngineSettingsScreen(
			state, modifier.fillMaxSize(),
			SettingsActions(
				vm::setZygisk, vm::setRootAccess, vm::setMultiuser, vm::setMountNamespace,
				vm::setRestrictNew, vm::setSuNotification, vm::createHosts, vm::reboot, vm::refresh, onBack
			)
		)
	}

	/** Superuser and engine logs. [onBack] is the app's navigator; no Back is handled here. */
	@Composable
	fun Logs(env: RootEnvironment, onBack: () -> Unit, modifier: Modifier = Modifier) {
		val vm = viewModel<LogsViewModel>(key = "rm-root-logs", factory = LogsViewModel.factory(env.engine, env.audit, env.clockMillis))
		val state by vm.state.collectAsState()
		LogsScreen(
			state, modifier.fillMaxSize(),
			LogsActions(vm::select, { env.saveText(vm.exportName(), vm.exportText()) }, vm::clear, vm::refresh, onBack)
		)
	}

	/** The per-process DenyList (advanced). [onBack] is the app's navigator; no Back is handled here. */
	@Composable
	fun DenyList(env: RootEnvironment, onBack: () -> Unit, modifier: Modifier = Modifier) {
		CompositionLocalProvider(LocalAppIcon provides env.icon) {
			val vm = viewModel<DenyListViewModel>(key = "rm-root-deny", factory = DenyListViewModel.factory(env.engine, env.audit, env.apps, env.clockMillis))
			val state by vm.state.collectAsState()
			DenyListScreen(
				state, modifier.fillMaxSize(),
				DenyActions(vm::setQuery, vm::setShowSystem, vm::setShowCore, vm::setSort, vm::setReverse, vm::setApp, vm::setProcess, vm::refresh, onBack)
			)
		}
	}

	@Composable
	private fun Sections(env: RootEnvironment, modifier: Modifier, initialUid: Int?, initialScreen: RootSection) {
		var section by rememberSaveable { mutableStateOf(initialScreen) }
		var openUid by rememberSaveable { mutableStateOf(initialUid) }
		LaunchedEffect(section) { if (section != RootSection.ROOT) openUid = null }
		BackHandler(enabled = section != RootSection.ROOT) { section = RootSection.ROOT }
		val back = { section = RootSection.ROOT }
		val offsetPx = Motion.rememberAxisOffset()
		// The list slides out as the picker slides in; Back reverses it.
		AnimatedContent(
			section, modifier,
			transitionSpec = { with(Motion) { drill({ if (it == RootSection.ROOT) 0 else 1 }, offsetPx) } },
			label = "root section"
		) { shown -> when (shown) {
			RootSection.ROOT -> {
				val vm = viewModel<RootViewModel>(key = "rm-root", factory = RootViewModel.factory(env.engine, env.audit, env.apps, env.signers, env.clockMillis, env.authenticate, env.noticeOff, env.setNotice, env.initial, env.onSnapshot))
				val state by vm.state.collectAsState()
				val confirm by vm.confirm.collectAsState()
				val message by vm.message.collectAsState()
				MessageDialog(message, vm::consumeMessage)
				RootScreen(
					state, Modifier.fillMaxSize(), initialSelectedUid = openUid, confirm = confirm, actions =
					RootActions(
						onAllow = vm::setAllowed, onRestrict = vm::setRestricted, onExpiry = vm::setExpiry,
						onLogging = vm::setLogging, onUseNotice = vm::setUseNotice, onRevoke = vm::revoke,
						onAllowRefused = vm::requestAllowRefused, onConfirmAllow = vm::confirmAllow, onCancelAllow = vm::cancelConfirm, onClearRefused = vm::clearRefused,
						onAdd = { section = RootSection.PICKER },
						onOpenHide = env.onOpenHide,
						onOpenBridge = env.onOpenBridge,
						onRefresh = vm::refresh
					)
				)
			}
			RootSection.PICKER -> {
				val vm = viewModel<GrantPickerViewModel>(key = "rm-root-picker", factory = GrantPickerViewModel.factory(env.engine, env.audit, env.apps, env.signers, env.clockMillis, env.authenticate))
				val state by vm.state.collectAsState()
				val confirm by vm.confirm.collectAsState()
				val message by vm.message.collectAsState()
				MessageDialog(message, vm::consumeMessage)
				GrantPickerScreen(
					state, Modifier.fillMaxSize(),
					PickerActions(vm::setQuery, vm::setShowSystem, vm::pick, { vm.confirmGrant(back) }, vm::cancel, back),
					confirm
				)
			}
		} }
	}
}
