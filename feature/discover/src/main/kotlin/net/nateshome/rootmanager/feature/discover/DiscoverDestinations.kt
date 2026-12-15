package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionTab
import net.nateshome.rootmanager.ui.components.SectionTabs
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons

/** Everything the screens can ask for. The defaults do nothing so a screenshot test sets only what it shows. */
class DiscoverActions(
	val onQuery: (String) -> Unit = {},
	val onRepoFilter: (String?) -> Unit = {},
	val onView: ((ViewPrefs) -> ViewPrefs) -> Unit = {},
	val onRefresh: (force: Boolean) -> Unit = {},
	val onAddRepo: (String) -> Unit = {},
	val onRemoveRepo: (String) -> Unit = {},
	val onRepoEnabled: (String, Boolean) -> Unit = { _, _ -> },
	val onRefreshRepo: (String) -> Unit = {},
	val onOpenCatalogue: () -> Unit = {},
	val onCloseCatalogue: () -> Unit = {},
	val onBlacklistAlerts: (Boolean) -> Unit = {},
	val onOpenUrl: (String) -> Unit = {},
	val onOpen: (String?) -> Unit = {},
	val onSelectRepo: (String?) -> Unit = {},
	val onSelectUpdate: (String?) -> Unit = {},
	val onShowChangelog: (VersionItem) -> Unit = {},
	val onHideChangelog: () -> Unit = {},
	val onIgnore: (id: String, ignored: Boolean) -> Unit = { _, _ -> },
	val onRequestInstall: (VersionItem) -> Unit = {},
	val onCancelInstall: () -> Unit = {},
	val onConfirmInstall: () -> Unit = {},
	val onRetryInstall: () -> Unit = {},
	val onHandOff: () -> Unit = {},
	val onQueueAdd: (CatalogEntry, VersionItem) -> Unit = { _, _ -> },
	val onQueueRemove: (String) -> Unit = {},
	val onUpdateAll: () -> Unit = {},
	val onUpdateOne: (String) -> Unit = {},
	val onConfirmDigest: (String) -> Unit = {},
	val onInstallAdded: () -> Unit = {},
	val onApproveSource: (String) -> Unit = {},
	val onDismissMessage: () -> Unit = {}
)

/** The Discover place of the app shell. */
object DiscoverDestinations {
	/** The shell destination id this screen fills. `ui` has no constant for it yet. */
	const val ID = "discover"

	@Composable
	fun Content(env: DiscoverEnvironment, modifier: Modifier = Modifier, initialTab: DiscoverTab = DiscoverTab.BROWSE) {
		val vm: DiscoverViewModel = viewModel(key = "discover", factory = DiscoverViewModel.factory(env))
		val xvm: XposedStoreViewModel = viewModel(key = "discover-xposed", factory = XposedStoreViewModel.factory(env))
		val browse by vm.browse.collectAsState()
		val repos by vm.repos.collectAsState()
		val page by vm.page.collectAsState()
		val queue by vm.queue.collectAsState()
		val message by vm.message.collectAsState()
		val xposed by xvm.state.collectAsState()
		var tab by rememberSaveable { mutableStateOf(initialTab) }
		LaunchedEffect(tab) { if (tab == DiscoverTab.XPOSED) xvm.ensureLoaded() }

		val actions = DiscoverActions(
			onQuery = vm::setQuery,
			onRepoFilter = vm::setRepoFilter,
			onView = vm::updateView,
			onRefresh = vm::refresh,
			onAddRepo = vm::addRepo,
			onRemoveRepo = vm::removeRepo,
			onRepoEnabled = vm::setRepoEnabled,
			onRefreshRepo = vm::refreshRepo,
			onOpenCatalogue = vm::openCatalogue,
			onCloseCatalogue = vm::closeCatalogue,
			onBlacklistAlerts = vm::setBlacklistAlerts,
			onOpenUrl = vm::openUrl,
			onSelectRepo = vm::selectRepo,
			onSelectUpdate = vm::selectUpdate,
			onOpen = {
				vm.open(it)
				if (it != null) tab = DiscoverTab.BROWSE
			},
			onShowChangelog = vm::showChangelog,
			onHideChangelog = vm::hideChangelog,
			onIgnore = vm::setIgnored,
			onRequestInstall = vm::requestInstall,
			onCancelInstall = vm::cancelInstall,
			onConfirmInstall = vm::confirmInstall,
			onRetryInstall = vm::retryInstall,
			onHandOff = vm::handOff,
			onQueueAdd = vm::queueAdd,
			onQueueRemove = vm::queueRemove,
			onUpdateAll = vm::updateAll,
			onUpdateOne = vm::updateOne,
			onConfirmDigest = vm::confirmDigest,
			onInstallAdded = vm::installAdded,
			onApproveSource = vm::approveSource,
			onDismissMessage = vm::dismissMessage
		)
		val xactions = XposedActions(xvm::setQuery, xvm::setSort, xvm::select, xvm::install, { xvm.load(true) }, xvm::openUrl, xvm::chooseApps)
		DiscoverContent(tab, { tab = it }, browse, repos, page, queue, xposed, message, actions, xactions, modifier)
	}
}

/** The tab strip and the tab shown. Stateless; [DiscoverDestinations.Content] feeds it. */
@Composable
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal fun DiscoverContent(
	tab: DiscoverTab,
	onTab: (DiscoverTab) -> Unit,
	browse: BrowseUi,
	repos: ReposUi,
	page: ModulePageUi?,
	queue: QueueUi,
	xposed: XposedStoreUi,
	message: Notice?,
	actions: DiscoverActions,
	xactions: XposedActions,
	modifier: Modifier = Modifier
) {
	// Wide screens keep the header over both panes; a narrow screen hides it while a detail is open.
	val wide = calculatePaneScaffoldDirective(currentWindowAdaptiveInfo()).maxHorizontalPartitions > 1
	val detailOpen = when (tab) {
		DiscoverTab.BROWSE -> browse.selectedId != null
		DiscoverTab.REPOS -> repos.selectedUrl != null
		DiscoverTab.UPDATES -> queue.selectedId != null
		DiscoverTab.XPOSED -> xposed.selectedPackage != null
	}
	val snackbar = remember { SnackbarHostState() }
	LaunchedEffect(message) {
		if (message != null) {
			val result = snackbar.showSnackbar(message.text, message.actionLabel, duration = SnackbarDuration.Short)
			if (result == SnackbarResult.ActionPerformed) message.onAction()
			actions.onDismissMessage()
		}
	}
	Box(modifier.fillMaxSize()) {
	Column(Modifier.fillMaxSize()) {
		AnimatedVisibility(wide || !detailOpen) {
			Column {
				ScreenHeader("Discover", Modifier.padding(horizontal = Space.S4), actions = {
					when (tab) {
						DiscoverTab.BROWSE -> {
							HeaderAction(AppIcons.Refresh, "Refresh", { actions.onRefresh(true) })
							ViewMenu(browse.prefs, actions)
						}
						DiscoverTab.REPOS -> {}
						DiscoverTab.UPDATES -> HeaderAction(AppIcons.Refresh, "Check now", { actions.onRefresh(true) }, enabled = !queue.checking)
						DiscoverTab.XPOSED -> {
							HeaderAction(AppIcons.Refresh, "Reload", xactions.onReload, enabled = !xposed.loading)
							XposedSortMenu(xposed.sort, xactions)
						}
					}
				})
				SectionTabs(
					DiscoverTab.entries.map { t -> SectionTab(t.name, t.label(), badge = if (t == DiscoverTab.UPDATES && queue.updates.isNotEmpty()) queue.updates.size.toString() else null) },
					tab.name, { id -> onTab(DiscoverTab.valueOf(id)) }
				)
			}
		}
		// Only the content changes between tabs: a short fade through, header and tabs stay put.
		AnimatedContent(
			tab, Modifier.weight(1f).fillMaxWidth(),
			transitionSpec = {
				(fadeIn(tween(140, delayMillis = 60)) + scaleIn(tween(200), initialScale = 0.96f)) togetherWith fadeOut(tween(60))
			},
			label = "discover tab"
		) { t ->
			when (t) {
				DiscoverTab.BROWSE -> BrowseScreen(browse, page, actions, onGoRepos = { onTab(DiscoverTab.REPOS) })
				DiscoverTab.REPOS -> ReposScreen(repos, actions)
				DiscoverTab.UPDATES -> QueueScreen(queue, actions)
				DiscoverTab.XPOSED -> XposedStoreScreen(xposed, xactions)
			}
		}
	}
	SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Space.S4))
	}
}

private fun DiscoverTab.label(): String = when (this) {
	DiscoverTab.BROWSE -> "Browse"
	DiscoverTab.REPOS -> "Repos"
	DiscoverTab.UPDATES -> "Updates"
	DiscoverTab.XPOSED -> "Xposed"
}
