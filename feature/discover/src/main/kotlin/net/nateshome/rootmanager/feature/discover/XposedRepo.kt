package net.nateshome.rootmanager.feature.discover

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonArray
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import java.io.File
import java.util.UUID

/*
 * The public Xposed module repository (modules.lsposed.org). Shapes follow the file the Vector
 * manager reads: every field but `name` may be missing, and each entry already carries its
 * newest release with the APK asset.
 */

@Serializable
data class XAsset(
	val name: String? = null,
	val contentType: String? = null,
	val downloadUrl: String? = null,
	val size: Long = 0
) {
	/** An installable APK, judged by file name as well as type (some authors upload as octet-stream). */
	val isApk: Boolean
		get() = downloadUrl != null && (contentType == "application/vnd.android.package-archive" || name?.endsWith(".apk", ignoreCase = true) == true)
}

@Serializable
data class XRelease(
	val name: String? = null,
	val tagName: String? = null,
	val url: String? = null,
	val descriptionHTML: String? = null,
	val publishedAt: String? = null,
	val isPrerelease: Boolean? = null,
	val releaseAssets: List<XAsset>? = null
) {
	val apks: List<XAsset> get() = releaseAssets.orEmpty().filter { it.isApk }
}

@Serializable
data class XModuleEntry(
	/** Package name. */
	val name: String,
	/** Human title (the repository calls the app label `description`). */
	val description: String? = null,
	val summary: String? = null,
	val url: String? = null,
	val homepageUrl: String? = null,
	val sourceUrl: String? = null,
	val hide: Boolean? = null,
	val readmeHTML: String? = null,
	val scope: List<String>? = null,
	val stargazerCount: Int? = null,
	val createdAt: String? = null,
	val updatedAt: String? = null,
	val latestRelease: String? = null,
	val latestReleaseTime: String? = null,
	val releases: List<XRelease>? = null
) {
	val title: String get() = description?.takeIf { it.isNotBlank() } ?: name

	/** Newest release that has an APK. The list is newest first. */
	val release: XRelease? get() = releases.orEmpty().firstOrNull { it.apks.isNotEmpty() && it.isPrerelease != true }
		?: releases.orEmpty().firstOrNull { it.apks.isNotEmpty() }

	val apk: XAsset? get() = release?.apks?.firstOrNull()
	val version: String get() = release?.name ?: latestRelease.orEmpty()
	val sourcePage: String get() = url ?: "https://github.com/Xposed-Modules-Repo/$name"
}

/** Reads the repository file and turns release notes from HTML to plain text. */
object XposedRepoJson {
	/** Parses the array; an entry that cannot be read, is hidden or has no APK is left out. */
	fun parse(text: String): Outcome<List<XModuleEntry>> {
		val array = try {
			RepoJson.json.parseToJsonElement(text).jsonArray
		} catch (e: Exception) {
			return Outcome.Err(OpError.BadOutput("Not a module repository file"))
		}
		val seen = HashSet<String>()
		val list = array.mapNotNull {
			try {
				RepoJson.json.decodeFromJsonElement(XModuleEntry.serializer(), it)
			} catch (e: Exception) {
				null
			}
		}.filter { it.hide != true && it.apk != null && seen.add(it.name) }
		return Outcome.Ok(list)
	}
}

/** Plain text from the little HTML the repository carries (release notes, readme). */
object Html {
	fun toText(html: String): String = html
		.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "")
		.replace(Regex("(?i)<br\\s*/?>|</p>|</li>|</h[1-6]>|</div>"), "\n")
		.replace(Regex("(?i)<li[^>]*>"), "- ")
		.replace(Regex("<[^>]+>"), "")
		.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
		.replace("&#39;", "'").replace("&amp;", "&")
		.lines().joinToString("\n") { it.trim() }
		.replace(Regex("\n{3,}"), "\n\n").trim()
}

/** Fetches the public catalogue: mirrors in order, then the disk copy. */
class XposedRepoClient(
	private val client: OkHttpClient,
	private val mirrors: List<String> = MIRRORS
) {
	suspend fun load(force: Boolean = false): Outcome<List<XModuleEntry>> {
		var failure: OpError = OpError.Failed("No mirror answered")
		for (base in mirrors) {
			val r = Http.text(
				client, base + "modules.json", Http.MAX_INDEX_BYTES,
				cacheControl = if (force) CacheControl.FORCE_NETWORK else null, staleOk = false
			)
			when (r) {
				is Outcome.Ok -> return XposedRepoJson.parse(r.value.text)
				is Outcome.Err -> failure = r.error
			}
		}
		// Every mirror failed: the last copy on disk beats an error screen.
		for (base in mirrors) {
			val cached = Http.text(client, base + "modules.json", Http.MAX_INDEX_BYTES, cacheOnly = true)
			if (cached is Outcome.Ok) return XposedRepoJson.parse(cached.value.text)
		}
		return Outcome.Err(failure)
	}

	companion object {
		// The full list is served by the backup host; the main host answers 403 for it.
		val MIRRORS = listOf("https://backup.modules.lsposed.org/", "https://modules.lsposed.org/")
	}
}

/**
 * Installs an APK through root `pm install`. The file is copied to [workDir] first (the package
 * manager cannot read an app's private cache), every path is quoted, and the copy is removed.
 */
class XposedApkInstaller(
	private val shell: RootShell,
	private val workDir: String = "/data/local/tmp",
	private val nameFactory: () -> String = { "rm-" + UUID.randomUUID().toString().take(8) + ".apk" }
) {
	suspend fun install(apk: File): Outcome<Unit> {
		if (!shell.isRootAvailable()) return Outcome.Err(OpError.NoRoot())
		val (src, q) = try {
			Quote.path(apk.absolutePath) to Quote.path("$workDir/${nameFactory()}")
		} catch (e: IllegalArgumentException) {
			return Outcome.Err(OpError.InvalidInput(e.message ?: "Invalid path"))
		}
		try {
			val copy = shell.run("cp $src $q && chmod 644 $q")
			if (!copy.isSuccess) return Outcome.Err(OpError.CommandFailed(copy.exitCode, copy.err))
			val pm = shell.run("pm install -r $q")
			val said = pm.out + "\n" + pm.err
			return if (pm.isSuccess && said.contains("Success")) {
				Outcome.unit
			} else {
				Outcome.Err(OpError.Failed(said.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("Failure") || it.startsWith("Error") } ?: "Install failed (exit ${pm.exitCode})"))
			}
		} finally {
			shell.run("rm -f $q")
		}
	}
}
