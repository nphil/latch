package net.nateshome.rootmanager.app

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import net.nateshome.rootmanager.ui.theme.Motion
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import net.nateshome.rootmanager.app.audit.AuditScreen
import net.nateshome.rootmanager.app.home.HomeActions
import net.nateshome.rootmanager.app.home.HomeScreen
import net.nateshome.rootmanager.app.home.HomeViewModel
import net.nateshome.rootmanager.app.settings.SettingsActions
import net.nateshome.rootmanager.app.settings.SettingsScreen
import net.nateshome.rootmanager.app.settings.SettingsViewModel
import net.nateshome.rootmanager.app.setup.AndroidDeviceFacts
import net.nateshome.rootmanager.app.setup.SetupActions
import net.nateshome.rootmanager.app.setup.SetupLinks
import net.nateshome.rootmanager.app.setup.SetupScreen
import net.nateshome.rootmanager.app.setup.SetupViewModel
import net.nateshome.rootmanager.core.Brand
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.feature.discover.DiscoverDestinations
import net.nateshome.rootmanager.feature.discover.DiscoverTab
import net.nateshome.rootmanager.feature.engines.EnginesDestinations
import net.nateshome.rootmanager.feature.hide.HideDestinations
import net.nateshome.rootmanager.feature.modules.ModulesDestinations
import net.nateshome.rootmanager.feature.root.RootDestinations
import net.nateshome.rootmanager.feature.root.RootSection
import net.nateshome.rootmanager.feature.xposed.XposedDestinations
import net.nateshome.rootmanager.ui.screens.AskPhase
import net.nateshome.rootmanager.ui.screens.AskRequest
import net.nateshome.rootmanager.ui.screens.AskWindow
import net.nateshome.rootmanager.ui.shell.AdaptiveShell
import net.nateshome.rootmanager.ui.shell.Destinations

/** The app's top level: the adaptive shell with a screen per destination; the place comes from [AppGraph.navigator]. */
@Composable
fun AppRoot(graph: AppGraph) {
	val nav = graph.navigator
	val route = nav.route
	val seek = remember { SeekableTransitionState(route) }
	// A normal navigation animates to the new route; a predictive back gesture below drives it by hand.
	LaunchedEffect(route) { if (seek.targetState != route) seek.animateTo(route) }
	val transition = rememberTransition(seek, label = "route")
	PredictiveBackHandler(enabled = nav.canGoBack) { progress ->
		val previous = nav.previous ?: return@PredictiveBackHandler
		try {
			progress.collect { seek.seekTo(it.progress, previous) }
			seek.animateTo(previous)
			nav.back()
		} catch (e: CancellationException) {
			withContext(NonCancellable) { seek.animateTo(route) }
			throw e
		}
	}
	val offsetPx = Motion.rememberAxisOffset()
	val states = rememberSaveableStateHolder()
	AdaptiveShell(Destinations.all, nav.tab, onSelect = nav::selectTab, Modifier.fillMaxSize()) {
		transition.AnimatedContent(
			Modifier.fillMaxSize(),
			transitionSpec = {
				val from = initialState
				val to = targetState
				if (nav.switchedTab) Motion.fadeThrough() else with(Motion) { drill({ Dest.depth(it.dest) }, offsetPx) }
			},
			contentKey = { it.dest + "/" + it.arg }
		) { r ->
			// Each place keeps its scroll position and selection while another is on top of it.
			states.SaveableStateProvider(r.dest + "/" + r.arg) { Screen(graph, r, Modifier.fillMaxSize()) }
		}
	}
}

@Composable
private fun Screen(graph: AppGraph, route: Route, fill: Modifier) {
	val nav = graph.navigator
	when (route.dest) {
		Dest.HOME -> HomePage(graph, fill)
		Dest.ROOT, Dest.DENYLIST -> key(route) {
			RootDestinations.Content(
				graph.rootEnv, fill,
				initialUid = route.arg?.toIntOrNull(),
				initialScreen = if (route.dest == Dest.DENYLIST) RootSection.DENYLIST else RootSection.ROOT
			)
		}
		Dest.MODULES -> key(route) { ModulesDestinations.Content(graph.modules, fill, initialKey = route.arg) }
		Dest.SCOPE -> XposedDestinations.ScopePicker(graph.xposedEnv, route.arg.orEmpty(), nav::back, fill)
		Dest.XPOSED_LOGS -> XposedDestinations.Logs(graph.xposedEnv, nav::back, fill)
		Dest.XPOSED_SETTINGS -> XposedDestinations.Settings(graph.xposedEnv, nav::back, fill)
		Dest.DISCOVER -> DiscoverDestinations.Content(graph.discover, fill, initialTab = discoverTab(route.arg))
		Dest.ENGINES -> EnginesDestinations.Content(
			graph.enginesEnv, fill,
			onOpenXposedLogs = { nav.open(Dest.XPOSED_LOGS) },
			onOpenXposedSettings = { nav.open(Dest.XPOSED_SETTINGS) }
		)
		Dest.HIDE -> HideDestinations.Content(graph.hideEnv, fill)
		Dest.SETUP -> SetupPage(graph, fill)
		Dest.AUDIT -> AuditPage(graph, fill)
		Dest.ASK_PREVIEW -> AskPreview(fill)
		else -> SettingsPage(graph, fill)
	}
}

private fun discoverTab(arg: String?): DiscoverTab = DiscoverTab.entries.firstOrNull { it.name.equals(arg, ignoreCase = true) } ?: DiscoverTab.BROWSE

@Composable
private fun HomePage(graph: AppGraph, modifier: Modifier) {
	val vm: HomeViewModel = viewModel(factory = HomeViewModel.factory(graph))
	val state by vm.state.collectAsState()
	val message by vm.message.collectAsState()
	LifecycleResumeEffect(vm) {
		vm.refresh()
		onPauseOrDispose {}
	}
	val nav = graph.navigator
	HomeScreen(
		state, modifier,
		actions = HomeActions(
			onOpenEngines = { nav.open(Dest.ENGINES) },
			onOpenModules = { nav.selectTab(Dest.MODULES) },
			onOpenUpdates = { nav.open(Dest.DISCOVER, "updates") },
			onOpenRoot = { nav.selectTab(Dest.ROOT) },
			onOpenHide = { nav.open(Dest.HIDE) },
			onOpenSetup = { nav.open(Dest.SETUP) },
			onReboot = vm::reboot,
			onRefresh = vm::refresh,
			onRemoveManagerHook = vm::removeManagerHook
		),
		message = message,
		onDismissMessage = vm::dismissMessage
	)
}

@Composable
private fun SettingsPage(graph: AppGraph, modifier: Modifier) {
	val context = LocalContext.current
	val facts = remember { AndroidDeviceFacts(context) }
	val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(graph, facts))
	val settings by vm.settings.collectAsState()
	val notifications by vm.notificationsGranted.collectAsState()
	val message by vm.message.collectAsState()
	LifecycleResumeEffect(vm) {
		vm.refreshNotifications()
		onPauseOrDispose {}
	}
	val nav = graph.navigator
	SettingsScreen(
		settings,
		vm.info(notifications, message),
		modifier,
		SettingsActions(
			onThemeMode = vm::setTheme,
			onDynamicColor = vm::setDynamicColor,
			onUpdateChannel = vm::setUpdateChannel,
			onRequireAuth = vm::setRequireAuth,
			onRootUseNotice = vm::setRootUseNotice,
			onDnsOverHttps = vm::setDnsOverHttps,
			onRandomizeNames = vm::setRandomizeNames,
			onPickDownloadFolder = vm::pickDownloadFolder,
			onResetDownloadFolder = vm::resetDownloadFolder,
			onRequestNotifications = vm::requestNotifications,
			onOpenRepositories = { nav.open(Dest.DISCOVER, "repos") },
			onOpenEngines = { nav.open(Dest.ENGINES) },
			onOpenSetup = { nav.open(Dest.SETUP) },
			onOpenHide = { nav.open(Dest.HIDE) },
			onOpenAudit = { nav.open(Dest.AUDIT) },
			onBackup = vm::backup,
			onRestore = vm::restore,
			onOpenLanguage = {
				context.startActivity(
					Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
				)
			},
			onOpenChangelog = { graph.openUrl("${Brand.repoUrl}/releases") },
			onOpenCredits = { graph.openUrl("${Brand.repoUrl}#credits") }
		)
	)
}

@Composable
private fun SetupPage(graph: AppGraph, modifier: Modifier) {
	val context = LocalContext.current
	val vm: SetupViewModel = viewModel(factory = SetupViewModel.factory(graph))
	val state by vm.state.collectAsState()
	val extras by vm.extras.collectAsState()
	LifecycleResumeEffect(vm) {
		vm.refresh()
		onPauseOrDispose {}
	}
	SetupScreen(
		state, modifier, extras,
		SetupActions(
			onFix = vm::fix,
			onOpenSettings = { check -> context.startActivity(SetupLinks.intent(context, check.id)) },
			onRefresh = vm::refresh,
			onBack = graph.navigator::back
		)
	)
}

@Composable
private fun AuditPage(graph: AppGraph, modifier: Modifier) {
	val entries by androidx.compose.runtime.produceState<List<AuditEntry>>(emptyList()) { value = graph.audit.entries() }
	var filter by remember { mutableStateOf<String?>(null) }
	AuditScreen(entries, filter, { filter = it }, graph.navigator::back, modifier)
}

/** The Ask window as it looks, on a sample app. Nothing here changes any grant. */
@Composable
private fun AskPreview(modifier: Modifier) {
	Surface(modifier, color = MaterialTheme.colorScheme.surface) {
		Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
			AskWindow(
				AskRequest("Sample app", "com.example.sample", 10123), AskPhase.Asking(secondsLeft = 24),
				remember = true, onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {}
			)
		}
	}
}
