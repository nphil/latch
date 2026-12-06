package net.nateshome.rootmanager.feature.discover

import net.nateshome.rootmanager.core.fake.FakeData
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import java.util.TimeZone

/** Discover on fake repository data: repositories, browse, search, module page, update queue and Xposed. */
abstract class DiscoverScreens(private val device: String) : ScreenshotTest(device) {
	private val wide get() = device != "phone"

	@Before fun fixedWorld() {
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
		Locale.setDefault(Locale.US)
	}

	private fun screen(
		group: String, name: String, dark: Boolean, tab: DiscoverTab,
		browse: BrowseUi = Fixtures.browse(), page: ModulePageUi? = null, repos: ReposUi = Fixtures.repos(if (wide) Fixtures.repoA.url else null),
		queue: QueueUi = Fixtures.queue(selected = if (wide) "stevenblock" else null), xposed: XposedStoreUi = Fixtures.xposed(), message: Notice? = null
	) = shoot(group, name, dark) {
		DiscoverContent(tab, {}, browse, repos, page, queue, xposed, message, DiscoverActions(), XposedActions())
	}

	// Phone shows the list or the page; wide screens show both, so they always get a selection.
	private fun browseShot(name: String, dark: Boolean, query: String = "", prefs: ViewPrefs = ViewPrefs()) {
		val selected = if (wide) "stevenblock" else null
		screen("browse", name, dark, DiscoverTab.BROWSE, Fixtures.browse(query, prefs, selected), if (wide) Fixtures.page() else null)
	}

	private fun pageShot(name: String, dark: Boolean, id: String = "stevenblock", ignored: Boolean = false) =
		screen("page", name, dark, DiscoverTab.BROWSE, Fixtures.browse(selected = id), Fixtures.page(id, ignored = ignored))

	@Test fun repos_light() = screen("repos", "repos", false, DiscoverTab.REPOS)
	@Test fun repos_dark() = screen("repos", "repos", true, DiscoverTab.REPOS)
	@Test fun reposEmpty_light() = screen("repos", "empty", false, DiscoverTab.REPOS, repos = ReposUi(suggestions = SuggestedRepos.list, nowMillis = Fixtures.NOW))
	@Test fun reposEmpty_dark() = screen("repos", "empty", true, DiscoverTab.REPOS, repos = ReposUi(suggestions = SuggestedRepos.list, nowMillis = Fixtures.NOW))

	@Test fun browse_light() = browseShot("browse", false)
	@Test fun browse_dark() = browseShot("browse", true)
	@Test fun browseDetailed_light() = browseShot("detailed", false, prefs = ViewPrefs(detailed = true))
	@Test fun browseDetailed_dark() = browseShot("detailed", true, prefs = ViewPrefs(detailed = true))
	@Test fun browseEmpty_light() = screen("browse", "norepos", false, DiscoverTab.BROWSE, BrowseUi())

	@Test fun search_light() = browseShot("search", false, query = "adblock")
	@Test fun search_dark() = browseShot("search", true, query = "adblock")
	@Test fun searchNothing_light() = screen("search", "nothing", false, DiscoverTab.BROWSE, Fixtures.browse("zzz"))

	@Test fun page_light() = pageShot("page", false)
	@Test fun page_dark() = pageShot("page", true)
	@Test fun pageMuted_light() = pageShot("muted", false, ignored = true)
	@Test fun pageInstalling_light() = screen("page", "installing", false, DiscoverTab.BROWSE, Fixtures.browse(selected = "stevenblock"), Fixtures.page("stevenblock", install = InstallUi.Started(Fixtures.version("v2.1", 2100))), message = Notice("Installing StevenBlock", "View"))
	@Test fun pageBlocked_light() = pageShot("blocked", false, id = "badmod")
	@Test fun pageBlocked_dark() = pageShot("blocked", true, id = "badmod")

	@Test fun queue_light() = screen("queue", "queue", false, DiscoverTab.UPDATES)
	@Test fun queue_dark() = screen("queue", "queue", true, DiscoverTab.UPDATES)
	@Test fun queueRunning_light() = screen("queue", "running", false, DiscoverTab.UPDATES, queue = Fixtures.queue(running = true, selected = if (wide) "stevenblock" else null))
	@Test fun queueRunning_dark() = screen("queue", "running", true, DiscoverTab.UPDATES, queue = Fixtures.queue(running = true, selected = if (wide) "stevenblock" else null))
	@Test fun queueEmpty_light() = screen("queue", "empty", false, DiscoverTab.UPDATES, queue = QueueUi(lastCheckedMillis = FakeData.NOW_MILLIS - 60_000, nowMillis = Fixtures.NOW))

	@Test fun xposed_light() = screen("xposed", "xposed", false, DiscoverTab.XPOSED, xposed = Fixtures.xposed(if (wide) "com.example.hooks" else null))
	@Test fun xposed_dark() = screen("xposed", "xposed", true, DiscoverTab.XPOSED, xposed = Fixtures.xposed(if (wide) "com.example.hooks" else null))
	// Wide screens with nothing picked: the same placeholder in every tab.
	@Test fun pick_browse() { if (wide) screen("pick", "browse", false, DiscoverTab.BROWSE, Fixtures.browse()) }
	@Test fun pick_repos() { if (wide) screen("pick", "repos", false, DiscoverTab.REPOS, repos = Fixtures.repos()) }
	@Test fun pick_updates() { if (wide) screen("pick", "updates", false, DiscoverTab.UPDATES, queue = Fixtures.queue()) }
	@Test fun pick_xposed() { if (wide) screen("pick", "xposed", false, DiscoverTab.XPOSED, xposed = Fixtures.xposed()) }

	// Phone detail screens of Repos and Updates.
	@Test fun repoDetail_light() { if (!wide) screen("repos", "detail", false, DiscoverTab.REPOS, repos = Fixtures.repos(Fixtures.repoA.url)) }
	@Test fun updateDetail_light() { if (!wide) screen("queue", "detail", false, DiscoverTab.UPDATES, queue = Fixtures.queue(selected = "stevenblock")) }
	@Test fun xposedDone_dark() = screen("xposed", "done", true, DiscoverTab.XPOSED, xposed = Fixtures.xposed("com.example.hooks").copy(busy = mapOf("com.example.hooks" to XInstall.Done)))
	@Test fun xposedDetail_light() = screen("xposed", "detail", false, DiscoverTab.XPOSED, xposed = Fixtures.xposed("com.example.hooks"))
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneDiscoverScreens : DiscoverScreens("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class TabletLandscapeDiscoverScreens : DiscoverScreens("tablet-landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_PORTRAIT)
class TabletPortraitDiscoverScreens : DiscoverScreens("tablet-portrait")
