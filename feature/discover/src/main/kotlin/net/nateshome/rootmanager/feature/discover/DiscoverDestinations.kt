package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import net.nateshome.rootmanager.ui.components.HeaderAction
import net.nateshome.rootmanager.ui.components.ScreenHeader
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

/**
 * The module catalogue pieces of the app shell. [Updates] and [Browse] are header-less: the app supplies the
 * header and the Installed / Updates / Browse tabs. [Sources] and [XposedStore] are pages of their own with a
 * back arrow. All four share one view model, so a pick made in one shows in the others.
 */
object DiscoverDestinations {
	@Composable
	private fun actions(vm: DiscoverViewModel, onOpen: (String?) -> Unit = vm::open) = remember(vm) {
		DiscoverActions(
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
			onOpen = onOpen,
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
	}

	@Composable
	private fun discoverModel(env: DiscoverEnvironment): DiscoverViewModel = viewModel(key = "discover", factory = DiscoverViewModel.factory(env))

	@Composable
	private fun xposedModel(env: DiscoverEnvironment): XposedStoreViewModel = viewModel(key = "discover-xposed", factory = XposedStoreViewModel.factory(env))

	/** Modules with newer versions, update all, the hand-made queue and muted modules; header-less. [onShowBrowse] is called when a row's "Open module" should show the module page in Browse. */
	@Composable
	fun Updates(env: DiscoverEnvironment, modifier: Modifier = Modifier, onShowBrowse: () -> Unit = {}) {
		val vm = discoverModel(env)
		val queue by vm.queue.collectAsState()
		val message by vm.message.collectAsState()
		val showBrowse by androidx.compose.runtime.rememberUpdatedState(onShowBrowse)
		val actions = actions(vm) { id -> vm.open(id); if (id != null) showBrowse() }
		UpdatesContent(queue, message, actions, modifier)
	}

	/** Search and browse across the repositories; the module page is the detail pane. Header-less. [onOpenSources] opens the repositories page. */
	@Composable
	fun Browse(env: DiscoverEnvironment, modifier: Modifier = Modifier, onOpenSources: () -> Unit = {}) {
		val vm = discoverModel(env)
		val browse by vm.browse.collectAsState()
		val page by vm.page.collectAsState()
		val message by vm.message.collectAsState()
		BrowseContent(browse, page, message, actions(vm), onOpenSources, modifier)
	}

	/** The repositories: add, refresh, enable, remove; a repository's page is the detail pane. A page of its own with [onBack]. */
	@Composable
	fun Sources(env: DiscoverEnvironment, onBack: () -> Unit, modifier: Modifier = Modifier) {
		val vm = discoverModel(env)
		val repos by vm.repos.collectAsState()
		val message by vm.message.collectAsState()
		SourcesContent(repos, message, actions(vm), onBack, modifier)
	}

	/** The public Xposed module catalogue. A page of its own with [onBack]. */
	@Composable
	fun XposedStore(env: DiscoverEnvironment, onBack: () -> Unit, modifier: Modifier = Modifier) {
		val vm = discoverModel(env)
		val xvm = xposedModel(env)
		val xposed by xvm.state.collectAsState()
		val message by vm.message.collectAsState()
		LaunchedEffect(Unit) { xvm.ensureLoaded() }
		val xactions = remember(xvm) { XposedActions(xvm::setQuery, xvm::setSort, xvm::select, xvm::install, { xvm.load(true) }, xvm::openUrl, xvm::chooseApps) }
		XposedStoreContent(xposed, message, actions(vm).onDismissMessage, xactions, onBack, modifier)
	}
}

/** Shows [message] as a snackbar over [content]. */
@Composable
private fun WithSnackbar(message: Notice?, onDismiss: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
	val snackbar = remember { SnackbarHostState() }
	LaunchedEffect(message) {
		if (message != null) {
			val result = snackbar.showSnackbar(message.text, message.actionLabel, duration = SnackbarDuration.Short)
			if (result == SnackbarResult.ActionPerformed) message.onAction()
			onDismiss()
		}
	}
	Box(modifier.fillMaxSize()) {
		content()
		SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Space.S4))
	}
}

/**
 * A page of its own: a header with a back arrow and [actions], hidden on a narrow screen while a detail is open
 * (the detail has its own back), over [content].
 */
@Composable
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private fun Page(
	title: String,
	onBack: () -> Unit,
	detailOpen: Boolean,
	message: Notice?,
	onDismiss: () -> Unit,
	modifier: Modifier,
	headerActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
	content: @Composable () -> Unit
) {
	val wide = calculatePaneScaffoldDirective(currentWindowAdaptiveInfo()).maxHorizontalPartitions > 1
	WithSnackbar(message, onDismiss, modifier) {
		Column(Modifier.fillMaxSize()) {
			if (wide || !detailOpen) ScreenHeader(title, Modifier.padding(horizontal = Space.S4), onBack = onBack, actions = headerActions)
			Box(Modifier.weight(1f)) { content() }
		}
	}
}

@Composable
internal fun UpdatesContent(queue: QueueUi, message: Notice?, actions: DiscoverActions, modifier: Modifier = Modifier) =
	WithSnackbar(message, actions.onDismissMessage, modifier) { QueueScreen(queue, actions) }

@Composable
internal fun BrowseContent(browse: BrowseUi, page: ModulePageUi?, message: Notice?, actions: DiscoverActions, onOpenSources: () -> Unit, modifier: Modifier = Modifier) =
	WithSnackbar(message, actions.onDismissMessage, modifier) { BrowseScreen(browse, page, actions, onGoRepos = onOpenSources) }

@Composable
internal fun SourcesContent(repos: ReposUi, message: Notice?, actions: DiscoverActions, onBack: () -> Unit, modifier: Modifier = Modifier) =
	Page("Sources", onBack, repos.selectedUrl != null, message, actions.onDismissMessage, modifier) { ReposScreen(repos, actions) }

@Composable
internal fun XposedStoreContent(
	xposed: XposedStoreUi, message: Notice?, onDismiss: () -> Unit, actions: XposedActions, onBack: () -> Unit, modifier: Modifier = Modifier
) = Page(
	"Xposed store", onBack, xposed.selectedPackage != null, message, onDismiss, modifier,
	headerActions = {
		HeaderAction(AppIcons.Refresh, "Refresh", actions.onReload, enabled = !xposed.loading)
		XposedSortMenu(xposed.sort, actions)
	}
) { XposedStoreScreen(xposed, actions) }
