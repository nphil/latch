package net.nateshome.rootmanager.feature.discover

import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.fake.FakeData

/** Nothing here is real repository data. */
object Fixtures {
	const val NOW = FakeData.NOW_MILLIS

	/** A small repository in MMRL's format, with one duplicate, one entry without an id and one unreadable entry. */
	val repoJson = """
		{
		  "name": "Fixture Repo",
		  "website": "https://fixture.example/",
		  "support": "https://fixture.example/support",
		  "donate": "https://fixture.example/donate",
		  "submission": "https://fixture.example/submit",
		  "metadata": { "version": 1, "timestamp": 1796000000.0 },
		  "modules": [
		    {
		      "id": "stevenblock", "name": "StevenBlock", "version": "v2.1", "versionCode": 2100,
		      "author": "mikropsoft", "description": "hBlock + 1 add-on, 495,870 domains blocked",
		      "license": "GPL-3.0", "verified": true, "categories": ["Adblock", "Network"],
		      "icon": "https://fixture.example/i/sb.png", "cover": "https://fixture.example/c/sb.png",
		      "screenshots": ["https://fixture.example/s/1.png", "http://insecure.example/2.png"],
		      "readme": "https://github.com/mikropsoft/StevenBlock",
		      "homepage": "https://fixture.example/sb", "support": "https://fixture.example/sb/help", "donate": "https://fixture.example/sb/donate",
		      "track": { "type": "GIT", "added": 1700000000.0, "source": "https://github.com/mikropsoft/StevenBlock.git", "antifeatures": ["Ads", "Tracking"] },
		      "minApi": 29, "maxApi": 36,
		      "manager": { "magisk": { "min": 24000, "require": ["zygisk_lsposed"] } },
		      "arch": ["arm64-v8a"],
		      "features": { "service": true, "webroot": true, "action": false },
		      "versions": [
		        { "timestamp": 1795000000.0, "version": "v2.0", "versionCode": 2000, "zipUrl": "https://fixture.example/sb-2.0.zip", "size": 120000, "changelog": "https://fixture.example/cl-2.0.md" },
		        { "timestamp": 1796000000.0, "version": "v2.1", "versionCode": 2100, "zipUrl": "https://fixture.example/sb-2.1.zip", "size": 125000, "changelog": "https://fixture.example/cl-2.1.md" }
		      ]
		    },
		    {
		      "id": "encore", "name": "Encore Tweaks", "version": "5.2.2", "versionCode": 1571, "author": "Rem01Gaming",
		      "root": { "magisk": ">= 24.0" },
		      "track": { "type": "GIT", "added": 1690000000.0 },
		      "versions": [ { "timestamp": 1790000000.0, "version": "5.2.2", "versionCode": 1571, "zipUrl": "https://fixture.example/encore.zip" } ]
		    },
		    { "id": "stevenblock", "name": "Duplicate of StevenBlock", "versionCode": 1 },
		    { "name": "No id" },
		    { "id": "broken", "versionCode": "not a number" }
		  ],
		  "blacklist": [
		    { "id": "badmod", "source": "https://fixture.example/why", "notes": "Steals data", "antifeatures": ["Tracking"] },
		    { "id": "", "source": "x" }
		  ]
		}
	""".trimIndent()

	fun version(name: String, code: Long, size: Long? = 120_000, seconds: Double = 1_795_000_000.0, log: String = "https://fixture.example/cl-$name.md") =
		VersionItem(seconds, name, code, "https://fixture.example/$name.zip", size, log)

	val stevenblock = OnlineModule(
		id = "stevenblock", name = "StevenBlock", version = "v2.1", versionCode = 2100, author = "mikropsoft",
		description = "hBlock + 1 add-on, 495,870 domains blocked", license = "GPL-3.0", verified = true,
		categories = listOf("Adblock", "Network"), homepage = "https://fixture.example/sb", support = "https://fixture.example/sb/help",
		donate = "https://fixture.example/sb/donate", readme = "https://fixture.example/sb/README.md",
		screenshots = listOf("https://fixture.example/s/1.png", "https://fixture.example/s/2.png"),
		track = TrackJson("GIT", 1_700_000_000.0, "https://github.com/mikropsoft/StevenBlock", listOf("Ads", "Tracking")),
		minApi = 29, maxApi = 36,
		manager = ModuleManager(magisk = ModuleManagerSolution(min = 24000, require = listOf("zygisk_lsposed"))),
		features = ModuleFeatures(service = true, webroot = true),
		versions = listOf(
			version("v2.0", 2000, 120_000, 1_795_000_000.0),
			version("v2.1", 2100, 125_000, 1_796_000_000.0),
			version("v1.9", 1900, 118_000, 1_790_000_000.0, log = "")
		)
	)

	val encore = OnlineModule(
		id = "encore", name = "Encore Tweaks", version = "5.2.2", versionCode = 1571, author = "Rem01Gaming",
		description = "Special performance module for your device.", license = "Apache-2.0",
		categories = listOf("Performance"), root = ModuleRoot(magisk = ">= 24.0"),
		track = TrackJson("GIT", 1_690_000_000.0), features = ModuleFeatures(service = true),
		versions = listOf(version("5.2.2", 1571, 2_400_000, 1_790_000_000.0))
	)

	val vector = OnlineModule(
		id = "zygisk_vector", name = "Vector", version = "v2.2", versionCode = 3100, author = "JingMatrix",
		description = "A modern, Xposed-compatible framework for Android application hooking.", license = "GPL-3.0", verified = true,
		categories = listOf("Framework"), manager = ModuleManager(magisk = ModuleManagerSolution(min = 26000)),
		track = TrackJson("GIT", 1_680_000_000.0), features = ModuleFeatures(zygisk = true),
		versions = listOf(version("v2.2", 3100, 4_900_000, 1_796_100_000.0))
	)

	val qs = OnlineModule(
		id = "qs_icon_fix", name = "QS Icon Fix", version = "1.0", versionCode = 1, author = "Sample Author",
		description = "Redraws the Extra dim and Mic access Quick Settings icons.", license = "MIT", categories = listOf("Theming"),
		track = TrackJson("GIT", 1_650_000_000.0), versions = listOf(version("1.0", 1, 60_000, 1_650_000_000.0))
	)

	val badmod = OnlineModule(
		id = "badmod", name = "Totally Fine Booster", version = "3.0", versionCode = 30, author = "Nobody",
		description = "Makes everything faster.", track = TrackJson("GIT", 1_700_000_000.0, antifeatures = listOf("Tracking")),
		versions = listOf(version("3.0", 30, 900_000, 1_795_500_000.0))
	)

	val abMod = OnlineModule(
		id = "ad_shield", name = "Ad Shield", version = "0.9", versionCode = 9, author = "Pat", description = "Blocks ads in apps.",
		categories = listOf("Adblock"), track = TrackJson("GIT", 1_701_000_000.0), versions = listOf(version("0.9", 9, 300_000, 1_794_000_000.0))
	)

	val repoA = Repo("https://fixture.example/repo/", "Fixture Repo", true, "https://fixture.example/", "https://fixture.example/donate", "https://fixture.example/support", 5, NOW - 3_600_000)
	val repoB = Repo("https://second.example/repo/", "Second Repo", true, null, null, null, 2, NOW - 3 * 86_400_000L)
	val repoC = Repo("https://down.example/repo/", "Down Repo", false)

	val states = listOf(
		RepoState(repoA, RepoIndex("Fixture Repo", listOf(stevenblock, encore, vector, abMod, badmod))),
		RepoState(repoB, RepoIndex("Second Repo", listOf(qs, encore.copy(versionCode = 1500))), stale = true, error = "Server answered 503"),
		RepoState(repoC, null, error = "Not a repository file")
	)

	val installed = listOf(
		Module("stevenblock", "StevenBlock", "v2.0", 2000, "mikropsoft", "hosts", true, updateJson = "https://fixture.example/sb.json"),
		Module("encore", "Encore Tweaks", "5.2.2", 1571, "Rem01Gaming"),
		Module("zygisk_vector", "Vector", "v2.1", 3000, "JingMatrix")
	)

	val blacklist = mapOf("badmod" to BlacklistEntry("badmod", "https://fixture.example/why", "Steals data", listOf("Tracking")))

	fun entries(repoUrl: String? = null) = Catalog.entries(states, installed, blacklist, repoUrl)

	fun entry(id: String) = entries().first { it.id == id }

	const val readme = """
# StevenBlock

Unified **hosts** file with *base extensions*. See [the project](https://fixture.example/sb) for details.

## Install

1. Flash the zip
2. Reboot

- Blocks ads and trackers
- Works with `zygisk`

> Needs a recent root tool.

```
hosts: 495,870 domains
```
"""

	val device = DeviceInfo("Pixel 9", listOf("arm64-v8a", "armeabi-v7a"), 36)
	val root = RootInfo("magisk", "31.1", 31100, true)

	fun page(id: String = "stevenblock", install: InstallUi = InstallUi.Idle, ignored: Boolean = false, queued: Boolean = false): ModulePageUi {
		val e = entry(id)
		return ModulePageUi(
			e, Compat.check(e.module, device, root, installed.map { it.id }.toSet()),
			readme = DocState.Ready(Markdown.parse(readme)), ignored = ignored, queued = queued, install = install, nowMillis = NOW
		)
	}

	fun browse(query: String = "", prefs: ViewPrefs = ViewPrefs(), selected: String? = null, stale: String? = "3 d ago"): BrowseUi {
		val all = entries()
		return BrowseUi(
			entries = Catalog.view(all, query, prefs), total = all.size, query = query, repoChoices = states.map { it.repo },
			prefs = prefs, staleAge = stale, failedRepos = 1, selectedId = selected
		)
	}

	fun repos(selected: String? = null) = ReposUi(
		repos = states, suggestions = SuggestedRepos.list.take(1), blacklistAlerts = true, nowMillis = NOW,
		catalogue = CatalogueUi.Closed, selectedUrl = selected
	)

	fun queue(running: Boolean = false, selected: String? = null): QueueUi {
		val up = QueueRow("stevenblock", "StevenBlock", "v2.0", version("v2.1", 2100, 125_000), QueueKind.UPDATE, "Fixture Repo",
			progress = if (running) ItemProgress.Downloading(60_000, 125_000) else null)
		val vec = QueueRow("zygisk_vector", "Vector", "v2.1 (3000-abc)", version("v2.2", 3100, 4_900_000), QueueKind.UPDATE,
			progress = if (running) ItemProgress.Done("ab12".repeat(16)) else null)
		val hma = QueueRow("hma_oss_zygisk", "HMA-OSS", "v3.0", version("v3.1", 0, 90_000), QueueKind.UPDATE, "HMA-OSS/HMA-OSS",
			progress = ItemProgress.NeedsConfirm("cd34".repeat(16)))
		return QueueUi(
			flagged = listOf(Flagged("badmod", "Totally Fine Booster", "Steals data")),
			updates = if (running) listOf(up, vec, hma) else listOf(up, vec),
			muted = listOf(QueueRow("encore", "Encore Tweaks", "5.2.2", version("5.3.0", 1600, 2_500_000), QueueKind.UPDATE, "Fixture Repo")),
			added = listOf(QueueRow("ad_shield", "Ad Shield", "", version("0.9", 9, 300_000), QueueKind.ADDED, progress = if (running) ItemProgress.Failed("Server answered 404") else null)),
			running = running, lastCheckedMillis = NOW - 600_000, nowMillis = NOW,
			selectedId = selected,
			changelog = if (selected == null) DocState.None else DocState.Ready(Markdown.parse("## v2.1\n\n- Faster list updates\n- Fixes a crash on boot"))
		)
	}

	val xposedEntries = listOf(
		XModuleEntry(
			"com.example.hooks", "Example Hooks", "Tweaks for the status bar.", stargazerCount = 1280, latestRelease = "12-1.2",
			latestReleaseTime = "2026-11-30T10:00:00Z", scope = listOf("com.android.systemui", "android"),
			releases = listOf(
				XRelease("1.2", "12-1.2", descriptionHTML = "<p>Fixes the <b>clock</b>.</p><ul><li>New icons</li></ul>",
					releaseAssets = listOf(XAsset("hooks.apk", "application/vnd.android.package-archive", "https://fixture.example/hooks.apk", 2_000_000)))
			)
		),
		XModuleEntry(
			"com.example.camera", "Camera Boost", "Better photos.", stargazerCount = 90, latestRelease = "3-0.3",
			latestReleaseTime = "2026-10-12T10:00:00Z",
			releases = listOf(XRelease("0.3", "3-0.3", releaseAssets = listOf(XAsset("camera.apk", "application/octet-stream", "https://fixture.example/camera.apk", 900_000))))
		),
		XModuleEntry(
			"com.example.nav", "Nav Colors", "Colours the navigation bar.", stargazerCount = 12, latestRelease = "2-0.2",
			latestReleaseTime = "2026-09-01T10:00:00Z",
			releases = listOf(XRelease("0.2", "2-0.2", releaseAssets = listOf(XAsset("nav.apk", "application/vnd.android.package-archive", "https://fixture.example/nav.apk", 300_000))))
		)
	)

	fun xposed(selected: String? = null) = XposedStoreUi(
		rows = xposedEntries.map { XRow(it, it.name == "com.example.camera") }, loaded = true, selectedPackage = selected, installedKnown = true
	)
}
