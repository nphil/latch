package net.nateshome.rootmanager.app

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import net.nateshome.rootmanager.ui.theme.Motion
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import net.nateshome.rootmanager.ui.components.LocalPaneSizeStore
import net.nateshome.rootmanager.ui.components.LocalShowLabels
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
import net.nateshome.rootmanager.feature.engines.EnginesDestinations
import net.nateshome.rootmanager.feature.bridge.BridgeDestinations
import net.nateshome.rootmanager.feature.hide.HideDestinations
import net.nateshome.rootmanager.feature.modules.ModulesDestinations
import net.nateshome.rootmanager.feature.root.RootDestinations
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.saveable.rememberSaveable
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionTab
import net.nateshome.rootmanager.ui.components.SectionTabs
import net.nateshome.rootmanager.ui.components.Space
import androidx.compose.foundation.layout.widthIn
import net.nateshome.rootmanager.ui.components.Tokens
import net.nateshome.rootmanager.ui.icons.AppIcons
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
	val settings by graph.settings.flow.collectAsState(initial = graph.startup)
	CompositionLocalProvider(LocalShowLabels provides settings.showLabels, LocalPaneSizeStore provides graph.paneSizes) {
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
}

@Composable
private fun Screen(graph: AppGraph, route: Route, fill: Modifier) {
	val nav = graph.navigator
	when (route.dest) {
		Dest.HOME -> HomePage(graph, fill)
		Dest.ROOT -> key(route) { RootDestinations.Content(graph.rootEnv, fill, initialUid = route.arg?.toIntOrNull()) }
		Dest.DENYLIST -> RootDestinations.DenyList(graph.rootEnv, nav::back, fill)
		Dest.MODULES, Dest.DISCOVER -> key(route) { ModulesHub(graph, route, fill) }
		Dest.SOURCES -> DiscoverDestinations.Sources(graph.discover, nav::back, fill)
		Dest.XPOSED_STORE -> DiscoverDestinations.XposedStore(graph.discover, nav::back, fill)
		Dest.SCOPE -> XposedDestinations.ScopePicker(graph.xposedEnv, route.arg.orEmpty(), nav::back, fill)
		Dest.XPOSED_LOGS -> XposedDestinations.Logs(graph.xposedEnv, nav::back, fill)
		Dest.XPOSED_SETTINGS -> XposedDestinations.Settings(graph.xposedEnv, nav::back, fill)
		Dest.ENGINE_LOGS -> RootDestinations.Logs(graph.rootEnv, nav::back, fill)
		Dest.ENGINE_SETTINGS -> RootDestinations.EngineSettings(graph.rootEnv, nav::back, fill)
		Dest.ENGINES -> EnginesDestinations.Content(graph.enginesEnv, fill)
		Dest.HIDE -> HideDestinations.Content(graph.hideEnv, fill)
		Dest.BRIDGE -> BridgeDestinations.Content(graph.bridgeEnv, fill)
		Dest.SETUP -> SetupPage(graph, fill)
		Dest.AUDIT -> AuditPage(graph, fill)
		Dest.ASK_PREVIEW -> AskPreview(fill)
		else -> SettingsPage(graph, fill)
	}
}

/** The three segments of the Modules tab. */
private enum class ModulesSegment(val id: String, val label: String) {
	INSTALLED("installed", "Installed"), UPDATES("updates", "Updates"), BROWSE("browse", "Browse");

	companion object {
		fun of(id: String?) = entries.firstOrNull { it.id == id }
	}
}

/**
 * Modules: Installed, Updates and Browse as segments under one title. The open segment survives rotation and
 * is where a deep link or Home's update row lands; switching fades through. Install sits on Installed,
 * Sources and the Xposed store on Browse.
 */
@Composable
private fun ModulesHub(graph: AppGraph, route: Route, modifier: Modifier) {
	val nav = graph.navigator
	val start = if (route.dest == Dest.DISCOVER) ModulesSegment.of(route.arg) ?: ModulesSegment.BROWSE else ModulesSegment.INSTALLED
	var selected by rememberSaveable { mutableStateOf(start.id) }
	val segment = ModulesSegment.of(selected) ?: ModulesSegment.INSTALLED
	val updates by graph.feed.updates.collectAsState()
	val install = ModulesDestinations.rememberInstallFromFile(graph.modules)
	Column(modifier) {
		// Full width with the list's own S4 inset, so the title starts where the list does and the actions end at the screen's end.
		Column(Modifier.fillMaxWidth().padding(horizontal = Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			ScreenHeader("Modules", actions = {
				when (segment) {
					ModulesSegment.INSTALLED -> if (install != null) HeaderAction(AppIcons.AddApp, "Install", install)
					ModulesSegment.BROWSE -> {
						HeaderAction(AppIcons.Sources, "Sources") { nav.open(Dest.SOURCES) }
						HeaderAction(AppIcons.Xposed, "Xposed store") { nav.open(Dest.XPOSED_STORE) }
					}
					ModulesSegment.UPDATES -> {}
				}
			})
			SectionTabs(
				ModulesSegment.entries.map { SectionTab(it.id, it.label, if (it == ModulesSegment.UPDATES && updates.isNotEmpty()) updates.size.toString() else null) },
				selected, { selected = it },
				Modifier.widthIn(max = Tokens.ContentMaxWidth)
			)
		}
		AnimatedContent(segment, Modifier.weight(1f).fillMaxWidth(), transitionSpec = { Motion.fadeThrough() }, label = "modules-segment") { seg ->
			when (seg) {
				ModulesSegment.INSTALLED -> ModulesDestinations.Installed(graph.modules, Modifier.fillMaxSize(), initialKey = route.arg.takeIf { route.dest == Dest.MODULES })
				ModulesSegment.UPDATES -> DiscoverDestinations.Updates(graph.discover, Modifier.fillMaxSize(), onShowBrowse = { selected = ModulesSegment.BROWSE.id })
				ModulesSegment.BROWSE -> DiscoverDestinations.Browse(graph.discover, Modifier.fillMaxSize(), onOpenSources = { nav.open(Dest.SOURCES) })
			}
		}
	}
}

@Composable
private fun HomePage(graph: AppGraph, modifier: Modifier) {
	val vm: HomeViewModel = viewModel(factory = HomeViewModel.factory(graph))
	val ui by vm.ui.collectAsState()
	// The first drawn frame that carries Home's content: saved values, or placeholders on the very first run.
	LaunchedEffect(Unit) {
		withFrameNanos { }
		StartupTrace.mark("home first frame (${if (ui.progress.pending.isEmpty()) "values" else "placeholders"})")
	}
	val message by vm.message.collectAsState()
	LifecycleResumeEffect(vm) {
		vm.refresh()
		onPauseOrDispose {}
	}
	val nav = graph.navigator
	HomeScreen(
		ui.state, modifier,
		actions = HomeActions(
			onOpenEngines = { nav.open(Dest.ENGINES) },
			onOpenModules = { nav.selectTab(Dest.MODULES) },
			onOpenUpdates = { nav.open(Dest.DISCOVER, "updates") },
			onOpenRoot = { nav.selectTab(Dest.ROOT) },
			onOpenSetup = { nav.open(Dest.SETUP) },
			onReboot = vm::reboot,
			onRefresh = vm::refresh,
			onRemoveManagerHook = vm::removeManagerHook
		),
		message = message,
		onDismissMessage = vm::dismissMessage,
		progress = ui.progress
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
			onShowLabels = vm::setShowLabels,
			onUpdateChannel = vm::setUpdateChannel,
			onRequireAuth = vm::setRequireAuth,
			onRootUseNotice = vm::setRootUseNotice,
			onDnsOverHttps = vm::setDnsOverHttps,
			onRandomizeNames = vm::setRandomizeNames,
			onPickDownloadFolder = vm::pickDownloadFolder,
			onResetDownloadFolder = vm::resetDownloadFolder,
			onRequestNotifications = vm::requestNotifications,
			onOpenSetup = { nav.open(Dest.SETUP) },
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
