package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import net.nateshome.rootmanager.ui.components.StatusKind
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
	val onShowChangelog: (VersionItem) -> Unit = {},
	val onHideChangelog: () -> Unit = {},
	val onIgnore: (id: String, ignored: Boolean) -> Unit = { _, _ -> },
	val onRequestInstall: (VersionItem) -> Unit = {},
	val onCancelInstall: () -> Unit = {},
	val onConfirmInstall: () -> Unit = {},
	val onHandOff: () -> Unit = {},
	val onQueueAdd: (CatalogEntry, VersionItem) -> Unit = { _, _ -> },
	val onQueueRemove: (String) -> Unit = {},
	val onUpdateAll: () -> Unit = {},
	val onUpdateOne: (String) -> Unit = {},
	val onInstallAdded: () -> Unit = {},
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
			onHandOff = vm::handOff,
			onQueueAdd = vm::queueAdd,
			onQueueRemove = vm::queueRemove,
			onUpdateAll = vm::updateAll,
			onUpdateOne = vm::updateOne,
			onInstallAdded = vm::installAdded,
			onDismissMessage = vm::dismissMessage
		)
		val xactions = XposedActions(xvm::setQuery, xvm::setSort, xvm::select, xvm::install, { xvm.load(true) }, xvm::openUrl)
		DiscoverContent(tab, { tab = it }, browse, repos, page, queue, xposed, message, actions, xactions, modifier)
	}
}

/** The tab strip and the tab shown. Stateless; [DiscoverDestinations.Content] feeds it. */
@Composable
internal fun DiscoverContent(
	tab: DiscoverTab,
	onTab: (DiscoverTab) -> Unit,
	browse: BrowseUi,
	repos: ReposUi,
	page: ModulePageUi?,
	queue: QueueUi,
	xposed: XposedStoreUi,
	message: String?,
	actions: DiscoverActions,
	xactions: XposedActions,
	modifier: Modifier = Modifier
) {
	// At very large text four labels do not fit; the glyphs alone still say which tab is which.
	val labels = LocalDensity.current.fontScale < 1.5f
	Column(modifier.fillMaxSize()) {
		PrimaryTabRow(selectedTabIndex = tab.ordinal) {
			for (t in DiscoverTab.entries) {
				Tab(
					selected = t == tab, onClick = { onTab(t) }, Modifier.heightIn(min = 56.dp),
					icon = {
						if (t == DiscoverTab.UPDATES && queue.updates.isNotEmpty()) {
							BadgedBox(badge = { Badge { Text(queue.updates.size.toString()) } }) { Icon(t.glyph(), t.label()) }
						} else {
							Icon(t.glyph(), t.label())
						}
					},
					text = if (labels) ({ Text(t.label(), maxLines = 1) }) else null
				)
			}
		}
		if (message != null) Banner(message, StatusKind.Info, Modifier.fillMaxWidth(), onDismiss = actions.onDismissMessage)
		when (tab) {
			DiscoverTab.BROWSE -> BrowseScreen(browse, page, actions, onGoRepos = { onTab(DiscoverTab.REPOS) })
			DiscoverTab.REPOS -> ReposScreen(repos, actions)
			DiscoverTab.UPDATES -> QueueScreen(queue, actions, onOpen = actions.onOpen)
			DiscoverTab.XPOSED -> XposedStoreScreen(xposed, xactions)
		}
	}
}

private fun DiscoverTab.glyph(): ImageVector = when (this) {
	DiscoverTab.BROWSE -> AppIcons.Discover
	DiscoverTab.REPOS -> Glyphs.Repo
	DiscoverTab.UPDATES -> AppIcons.Download
	DiscoverTab.XPOSED -> AppIcons.Hooks
}

private fun DiscoverTab.label(): String = when (this) {
	DiscoverTab.BROWSE -> "Browse"
	DiscoverTab.REPOS -> "Repos"
	DiscoverTab.UPDATES -> "Updates"
	DiscoverTab.XPOSED -> "Xposed"
}
