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

/** Which piece a screenshot shows. */
enum class Piece { BROWSE, REPOS, UPDATES, XPOSED }

/** The Discover pieces on fake repository data: repositories, browse, search, module page, update queue and Xposed. */
abstract class DiscoverScreens(private val device: String) : ScreenshotTest(device) {
	private val wide get() = device != "phone"

	@Before fun fixedWorld() {
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
		Locale.setDefault(Locale.US)
	}

	private fun screen(
		group: String, name: String, dark: Boolean, tab: Piece,
		browse: BrowseUi = Fixtures.browse(), page: ModulePageUi? = null, repos: ReposUi = Fixtures.repos(if (wide) Fixtures.repoA.url else null),
		queue: QueueUi = Fixtures.queue(selected = if (wide) "stevenblock" else null), xposed: XposedStoreUi = Fixtures.xposed(), message: Notice? = null
	) = shoot(group, name, dark) {
		when (tab) {
			Piece.BROWSE -> BrowseContent(browse, page, message, DiscoverActions(), {})
			Piece.REPOS -> SourcesContent(repos, message, DiscoverActions(), {})
			Piece.UPDATES -> UpdatesContent(queue, message, DiscoverActions())
			Piece.XPOSED -> XposedStoreContent(xposed, message, {}, XposedActions(), {})
		}
	}

	// Phone shows the list or the page; wide screens show both, so they always get a selection.
	private fun browseShot(name: String, dark: Boolean, query: String = "", prefs: ViewPrefs = ViewPrefs()) {
		val selected = if (wide) "stevenblock" else null
		screen("browse", name, dark, Piece.BROWSE, Fixtures.browse(query, prefs, selected), if (wide) Fixtures.page() else null)
	}

	private fun pageShot(name: String, dark: Boolean, id: String = "stevenblock", ignored: Boolean = false) =
		screen("page", name, dark, Piece.BROWSE, Fixtures.browse(selected = id), Fixtures.page(id, ignored = ignored))

	@Test fun repos_light() = screen("repos", "repos", false, Piece.REPOS)
	@Test fun repos_dark() = screen("repos", "repos", true, Piece.REPOS)
	@Test fun reposEmpty_light() = screen("repos", "empty", false, Piece.REPOS, repos = ReposUi(suggestions = SuggestedRepos.list, nowMillis = Fixtures.NOW))
	@Test fun reposEmpty_dark() = screen("repos", "empty", true, Piece.REPOS, repos = ReposUi(suggestions = SuggestedRepos.list, nowMillis = Fixtures.NOW))

	@Test fun browse_light() = browseShot("browse", false)
	@Test fun browse_dark() = browseShot("browse", true)
	@Test fun browseDetailed_light() = browseShot("detailed", false, prefs = ViewPrefs(detailed = true))
	@Test fun browseDetailed_dark() = browseShot("detailed", true, prefs = ViewPrefs(detailed = true))
	@Test fun browseEmpty_light() = screen("browse", "norepos", false, Piece.BROWSE, BrowseUi())

	@Test fun search_light() = browseShot("search", false, query = "adblock")
	@Test fun search_dark() = browseShot("search", true, query = "adblock")
	@Test fun searchNothing_light() = screen("search", "nothing", false, Piece.BROWSE, Fixtures.browse("zzz"))

	@Test fun page_light() = pageShot("page", false)
	@Test fun page_dark() = pageShot("page", true)
	@Test fun pageMuted_light() = pageShot("muted", false, ignored = true)
	@Test fun pageInstalling_light() = screen("page", "installing", false, Piece.BROWSE, Fixtures.browse(selected = "stevenblock"), Fixtures.page("stevenblock", install = InstallUi.Started(Fixtures.version("v2.1", 2100))), message = Notice("Installing StevenBlock", "View"))
	@Test fun pageBlocked_light() = pageShot("blocked", false, id = "badmod")
	@Test fun pageBlocked_dark() = pageShot("blocked", true, id = "badmod")

	@Test fun queue_light() = screen("queue", "queue", false, Piece.UPDATES)
	@Test fun queue_dark() = screen("queue", "queue", true, Piece.UPDATES)
	@Test fun queueRunning_light() = screen("queue", "running", false, Piece.UPDATES, queue = Fixtures.queue(running = true, selected = if (wide) "stevenblock" else null))
	@Test fun queueRunning_dark() = screen("queue", "running", true, Piece.UPDATES, queue = Fixtures.queue(running = true, selected = if (wide) "stevenblock" else null))
	@Test fun queueEmpty_light() = screen("queue", "empty", false, Piece.UPDATES, queue = QueueUi(lastCheckedMillis = FakeData.NOW_MILLIS - 60_000, nowMillis = Fixtures.NOW))

	@Test fun xposed_light() = screen("xposed", "xposed", false, Piece.XPOSED, xposed = Fixtures.xposed(if (wide) "com.example.hooks" else null))
	@Test fun xposed_dark() = screen("xposed", "xposed", true, Piece.XPOSED, xposed = Fixtures.xposed(if (wide) "com.example.hooks" else null))
	// Wide screens with nothing picked: the same placeholder in every tab.
	@Test fun pick_browse() { if (wide) screen("pick", "browse", false, Piece.BROWSE, Fixtures.browse()) }
	@Test fun pick_repos() { if (wide) screen("pick", "repos", false, Piece.REPOS, repos = Fixtures.repos()) }
	@Test fun pick_updates() { if (wide) screen("pick", "updates", false, Piece.UPDATES, queue = Fixtures.queue()) }
	@Test fun pick_xposed() { if (wide) screen("pick", "xposed", false, Piece.XPOSED, xposed = Fixtures.xposed()) }

	// Phone detail screens of Repos and Updates.
	@Test fun repoDetail_light() { if (!wide) screen("repos", "detail", false, Piece.REPOS, repos = Fixtures.repos(Fixtures.repoA.url)) }
	@Test fun updateDetail_light() { if (!wide) screen("queue", "detail", false, Piece.UPDATES, queue = Fixtures.queue(selected = "stevenblock")) }
	@Test fun xposedDone_dark() = screen("xposed", "done", true, Piece.XPOSED, xposed = Fixtures.xposed("com.example.hooks").copy(busy = mapOf("com.example.hooks" to XInstall.Done)))
	@Test fun xposedDetail_light() = screen("xposed", "detail", false, Piece.XPOSED, xposed = Fixtures.xposed("com.example.hooks"))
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
