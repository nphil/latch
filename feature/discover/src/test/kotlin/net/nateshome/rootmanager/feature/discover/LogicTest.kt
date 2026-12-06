package net.nateshome.rootmanager.feature.discover

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.shell.FakeShell
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CompatTest {
	private fun check(m: OnlineModule, device: DeviceInfo = Fixtures.device, root: RootInfo = Fixtures.root, have: Set<String> = emptySet()) =
		Compat.check(m, device, root, have)

	@Test fun fineWhenEverythingFits() {
		val r = check(Fixtures.stevenblock, have = setOf("zygisk_lsposed"))
		assertFalse(r.hasIssues)
		assertEquals(listOf(Requirement("zygisk_lsposed", true)), r.requirements)
		assertTrue(r.missing.isEmpty())
	}

	@Test fun missingRequirementIsListed() {
		val r = check(Fixtures.stevenblock)
		assertEquals(listOf("zygisk_lsposed"), r.missing.map { it.id })
	}

	@Test fun rootTooOld() {
		val r = check(Fixtures.stevenblock, root = RootInfo("magisk", "23.0", 23000))
		assertTrue(r.issues.single() is CompatIssue.RootTooOld)
	}

	@Test fun androidRange() {
		assertTrue(check(Fixtures.stevenblock, DeviceInfo("x", listOf("arm64-v8a"), 28)).issues.any { it is CompatIssue.AndroidTooOld })
		assertTrue(check(Fixtures.stevenblock, DeviceInfo("x", listOf("arm64-v8a"), 37)).issues.any { it is CompatIssue.AndroidTooNew })
	}

	@Test fun architectureMustBeListed() {
		val m = Fixtures.stevenblock.copy(arch = listOf("arm64-v8a"))
		assertFalse(check(m).issues.any { it is CompatIssue.ArchNotListed })
		val r = check(m, DeviceInfo("x", listOf("x86_64"), 36))
		assertTrue(r.issues.any { it is CompatIssue.ArchNotListed })
	}

	@Test fun oldRootFieldIsAVersionConstraint() {
		assertFalse(check(Fixtures.encore, root = RootInfo("magisk", "27.0", 27000)).hasIssues)
		assertTrue(check(Fixtures.encore, root = RootInfo("magisk", "23.0", 23000)).issues.single() is CompatIssue.RootConstraint)
	}

	@Test fun versionConstraints() {
		assertEquals(true, VersionConstraint.satisfies("27.0", ">= 24.0"))
		assertEquals(false, VersionConstraint.satisfies("23.0", ">= 24.0"))
		assertEquals(true, VersionConstraint.satisfies("v1.2.3", "< 2"))
		assertNull(VersionConstraint.satisfies("canary", ">= 1"))
		assertEquals(0, VersionConstraint.compare(listOf(1, 2), listOf(1, 2, 0)))
		assertTrue(VersionConstraint.compare(listOf(1, 10), listOf(1, 9)) > 0)
	}
}

class CatalogTest {
	private val entries = Fixtures.entries()
	private fun ids(query: String = "", prefs: ViewPrefs = ViewPrefs()) = Catalog.view(entries, query, prefs).map { it.id }

	@Test fun aModuleInTwoReposAppearsOnceFromTheNewerOne() {
		val encore = entries.single { it.id == "encore" }
		assertEquals(Fixtures.repoA.url, encore.repoUrl)
		assertEquals(entries.size, entries.map { it.id }.toSet().size)
	}

	@Test fun disabledReposAreLeftOutUnlessChosen() {
		assertTrue(Catalog.entries(Fixtures.states, emptyList(), emptyMap()).none { it.repoUrl == Fixtures.repoC.url })
		val only = Catalog.entries(Fixtures.states, emptyList(), emptyMap(), Fixtures.repoB.url)
		assertEquals(setOf("qs_icon_fix", "encore"), only.map { it.id }.toSet())
	}

	@Test fun installedAndUpdateFlags() {
		val sb = entries.single { it.id == "stevenblock" }
		assertTrue(sb.isInstalled)
		assertTrue(sb.hasUpdate)
		assertFalse(entries.single { it.id == "encore" }.hasUpdate)
		assertEquals("Totally Fine Booster", entries.single { it.id == "badmod" }.module.name)
		assertEquals("Steals data", entries.single { it.id == "badmod" }.blacklisted?.notes)
	}

	@Test fun searchLooksInEveryFieldCaseInsensitive() {
		assertEquals(setOf("stevenblock", "ad_shield"), ids("adblock").toSet())
		assertEquals(listOf("zygisk_vector"), ids("jingmatrix"))
		assertEquals(listOf("encore"), ids("PERFORMANCE"))
	}

	@Test fun prefixesLimitTheField() {
		assertEquals(listOf("stevenblock"), ids("id:stevenblock"))
		assertEquals(listOf("zygisk_vector"), ids("author:jing"))
		assertEquals(listOf("encore"), ids("category:performance"))
		// "vector" is in the name, not in any author
		assertTrue(ids("author:vector").isEmpty())
	}

	@Test fun sortsByNameAndReverses() {
		val none = ViewPrefs(pins = emptySet())
		val byName = ids(prefs = none.copy(sort = SortBy.NAME))
		assertEquals(byName.sorted(), byName.sortedBy { id -> entries.first { it.id == id }.module.name.lowercase() }.sorted())
		assertEquals("ad_shield", byName.first())
		assertEquals(byName.reversed(), ids(prefs = none.copy(sort = SortBy.NAME, reverse = true)))
	}

	@Test fun sortsBySizeLargestFirst() {
		val sizes = Catalog.view(entries, "", ViewPrefs(sort = SortBy.SIZE, pins = emptySet())).map { it.module.sizeBytes ?: 0L }
		assertEquals(sizes.sortedDescending(), sizes)
	}

	@Test fun pinsGoFirst() {
		val first = ids(prefs = ViewPrefs(sort = SortBy.NAME, pins = setOf(Pin.UPDATABLE)))
		assertEquals(setOf("stevenblock", "zygisk_vector"), first.take(2).toSet())
		val installed = ids(prefs = ViewPrefs(sort = SortBy.NAME, pins = setOf(Pin.INSTALLED)))
		assertEquals(setOf("stevenblock", "zygisk_vector", "encore"), installed.take(3).toSet())
	}

	@Test fun categoriesMostCommonFirst() {
		assertEquals("Adblock", Catalog.categories(entries).first())
	}
}

class MarkdownTest {
	@Test fun headingsListsQuotesAndCode() {
		val b = Markdown.parse(Fixtures.readme)
		assertTrue(b.first() is MdBlock.Heading)
		assertEquals(1, (b.first() as MdBlock.Heading).level)
		assertEquals(2, b.filterIsInstance<MdBlock.Numbered>().size)
		assertEquals(2, b.filterIsInstance<MdBlock.Bullet>().size)
		assertEquals(1, b.filterIsInstance<MdBlock.Quote>().size)
		assertEquals("hosts: 495,870 domains", b.filterIsInstance<MdBlock.Code>().single().text.trim())
	}

	@Test fun inlineStyleAndLinks() {
		val spans = Markdown.inline("a **bold** and *it* and `code` and [site](https://x.example/)")
		assertTrue(spans.any { it.bold && it.text == "bold" })
		assertTrue(spans.any { it.italic && it.text == "it" })
		assertTrue(spans.any { it.code && it.text == "code" })
		assertEquals("https://x.example/", spans.single { it.link != null }.link)
		assertEquals("site", spans.single { it.link != null }.text)
	}

	@Test fun htmlTagsAreDropped() {
		val text = Markdown.inline("hello <script>alert(1)</script><b>there</b>").joinToString("") { it.text }
		assertFalse("<" in text)
	}

	@Test fun hugeInputIsCut() {
		val big = "word ".repeat(100_000)
		assertTrue(Markdown.parse(big).sumOf { (it as? MdBlock.Paragraph)?.spans?.sumOf { s -> s.text.length } ?: 0 } <= Markdown.MAX_CHARS)
	}

	@Test fun githubPagesBecomeRawFiles() {
		assertEquals("https://raw.githubusercontent.com/o/r/main/docs/a.md", ReadmeUrl.toRaw("https://github.com/o/r/blob/main/docs/a.md"))
		assertEquals("https://raw.githubusercontent.com/o/r/HEAD/README.md", ReadmeUrl.toRaw("https://github.com/o/r"))
		assertEquals("https://x.example/README.md", ReadmeUrl.toRaw("https://x.example/README.md"))
		assertTrue(ReadmeUrl.looksLikeHtml("  <!DOCTYPE html><html>"))
		assertFalse(ReadmeUrl.looksLikeHtml("# Title"))
	}
}

class XposedTest {
	@get:Rule val tmp = TemporaryFolder()

	private val json = """
		[
		  {"name":"com.example.hooks","description":"Example Hooks","summary":"Tweaks","stargazerCount":5,"scope":["android"],
		   "releases":[
		     {"name":"1.3-beta","tagName":"4-1.3","isPrerelease":true,"releaseAssets":[{"name":"b.apk","contentType":"application/vnd.android.package-archive","downloadUrl":"https://x.example/b.apk","size":10}]},
		     {"name":"1.2","tagName":"3-1.2","releaseAssets":[{"name":"notes.txt","contentType":"text/plain","downloadUrl":"https://x.example/n.txt","size":1},{"name":"a.apk","contentType":"application/vnd.android.package-archive","downloadUrl":"https://x.example/a.apk","size":2000}]}
		   ]},
		  {"name":"com.example.hooks","description":"Duplicate"},
		  {"description":"No package name"},
		  {"name":"com.example.empty"}
		]
	""".trimIndent()

	@Test fun parsesAndPicksTheLatestStableApk() {
		val list = (XposedRepoJson.parse(json) as Outcome.Ok).value
		// the duplicate, the entry without a package name and the one with no APK are left out
		assertEquals(listOf("com.example.hooks"), list.map { it.name })
		val m = list.first()
		assertEquals("Example Hooks", m.title)
		assertEquals("1.2", m.version)
		assertEquals("https://x.example/a.apk", m.apk?.downloadUrl)
		assertTrue(XposedRepoJson.parse("nope") is Outcome.Err)
	}

	@Test fun htmlNotesBecomePlainText() {
		val t = Html.toText("<p>Fixes <b>clock</b> &amp; more</p><ul><li>One</li><li>Two</li></ul><script>x()</script>")
		assertTrue("Fixes clock & more" in t)
		assertTrue("- One" in t)
		assertFalse("x()" in t)
	}

	@Test fun mirrorFailureFallsThroughToTheNextMirror() = runBlocking {
		val bad = MockWebServer().apply { enqueue(MockResponse().setResponseCode(500)); start() }
		val good = MockWebServer().apply { enqueue(MockResponse().setBody(json)); start() }
		try {
			val client = XposedRepoClient(OkHttpClient(), listOf(bad.url("/").toString(), good.url("/").toString()))
			assertEquals(1, (client.load() as Outcome.Ok).value.size)
			assertEquals(1, bad.requestCount)
		} finally {
			bad.shutdown(); good.shutdown()
		}
	}

	@Test fun installStreamsTheAppFileIntoPmAndCopiesNothing() = runBlocking {
		val apk = tmp.newFile("it's a module.apk").also { it.writeBytes(ByteArray(1234)) }
		val shell = FakeShell()
		val quoted = "'" + apk.absolutePath.replace("'", "'\\''") + "'"
		shell.reply("pm install -r -S 1234 < $quoted", "Success")
		val r = XposedApkInstaller(shell).install(apk)
		assertTrue(r is Outcome.Ok)
		assertEquals(1, shell.commands.size)
		assertTrue(shell.unmatched.isEmpty())
		// no copy into a folder the ADB shell can write, and no second path for root to reopen
		assertTrue(shell.commands.none { "/data/local/tmp" in it || it.startsWith("cp ") || it.contains("chmod") })
	}

	@Test fun failedInstallReportsPmsReason() = runBlocking {
		val apk = tmp.newFile("a.apk").also { it.writeBytes(ByteArray(10)) }
		val shell = FakeShell()
		shell.reply("pm install -r -S 10 < '${apk.absolutePath}'", "Failure [INSTALL_FAILED_VERSION_DOWNGRADE]", exitCode = 1)
		val r = XposedApkInstaller(shell).install(apk)
		assertTrue((r as Outcome.Err).error.message.contains("INSTALL_FAILED_VERSION_DOWNGRADE"))
	}

	@Test fun anEmptyApkIsRefusedBeforeAnyCommand() = runBlocking {
		val shell = FakeShell()
		assertTrue(XposedApkInstaller(shell).install(tmp.newFile("e.apk")) is Outcome.Err)
		assertTrue(shell.commands.isEmpty())
	}

	@Test fun noRootMeansNothingRuns() = runBlocking {
		val shell = FakeShell(rootAvailable = false)
		val r = XposedApkInstaller(shell).install(tmp.newFile("a.apk"))
		assertTrue((r as Outcome.Err).error is OpError.NoRoot)
		assertTrue(shell.commands.isEmpty())
	}

	@Test fun aPathWithDotDotIsRefusedBeforeAnyCommand() = runBlocking {
		val shell = FakeShell()
		val bad = XposedApkInstaller(shell).install(java.io.File("/tmp/../etc/a.apk"))
		assertTrue(bad is Outcome.Err)
		assertTrue(shell.commands.isEmpty())
	}

	private val entry = XModuleEntry(name = "com.example.mod", releases = listOf(XRelease(name = "1.2.3", tagName = "93-1.2.3", releaseAssets = listOf(XAsset("a.apk", downloadUrl = "https://x/a.apk")))))
	private fun id(pkg: String = "com.example.mod", version: String = "1.2.3", code: Long = 93, signers: Set<String> = setOf("ab")) = ApkIdentity(pkg, version, code, signers)

	@Test fun anApkOfTheSelectedPackageAndVersionPasses() {
		assertNull(XposedApkCheck.verify(entry, entry.release, id()))
		assertNull(XposedApkCheck.verify(entry, entry.release, id(version = "v1.2.3")))
	}

	@Test fun anApkOfAnotherPackageIsRefused() {
		assertTrue(XposedApkCheck.verify(entry, entry.release, id(pkg = "com.evil"))!!.contains("com.evil"))
	}

	@Test fun anUnsignedOrUnreadableApkIsRefused() {
		assertTrue(XposedApkCheck.verify(entry, entry.release, id(signers = emptySet())) != null)
		assertTrue(XposedApkCheck.verify(entry, entry.release, null) != null)
	}

	@Test fun aDifferentVersionIsRefusedButPrefixesDoNot() {
		assertTrue(XposedApkCheck.verify(entry, entry.release, id(version = "9.9", code = 5)) != null)
		// "1.2" is not the selected "1.2.3", and "93" is the selected tag's code
		assertTrue(XposedApkCheck.verify(entry, entry.release, id(version = "1.2", code = 5)) != null)
		assertNull(XposedApkCheck.verify(entry, entry.release, id(version = "x", code = 93)))
	}
}
