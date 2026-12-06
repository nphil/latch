package net.nateshome.rootmanager.feature.engines

import kotlinx.coroutines.Dispatchers
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.core.registry.EngineCatalog
import net.nateshome.rootmanager.core.registry.PluginEntry
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File

const val NOW = FakeData.NOW_MILLIS

/** A view model's scope that runs inline: the fakes never really suspend. */
val Inline = Dispatchers.Unconfined

val catalog: EngineCatalog = EngineCatalog.bundled()
val magiskEntry: PluginEntry = catalog.entry("magisk")!!
val vectorEntry: PluginEntry = catalog.entry("vector")!!

fun newAudit(dir: File) = AuditLog(File(dir, "audit.jsonl"))

/** A release of [entry] with an asset that passes the repository and name checks. */
fun releaseOf(entry: PluginEntry, version: String, digest: String? = null, size: Long = 1024): Release {
	val name = if (entry.id == "magisk") "Magisk-v$version.apk" else "Vector-v$version-Release.zip"
	return Release(
		tag = "v$version",
		version = version,
		title = "${entry.name} $version",
		publishedAt = "2026-11-30T10:00:00Z",
		notes = "",
		asset = ReleaseAsset(name, "https://github.com/${entry.repo}/releases/download/v$version/$name", size, digest)
	)
}

fun fresh(vararg releases: Release) = Feed.Fresh(releases.toList(), NOW)

/** An [UpdateSource] with canned feeds; downloads "succeed" at once and are recorded. */
class FakeUpdates(
	var feeds: Map<String, Feed> = mapOf("magisk" to fresh(releaseOf(magiskEntry, "31.1")), "vector" to fresh(releaseOf(vectorEntry, "2.2"))),
	var verification: Verification = Verification("ab".repeat(32), signerPinned = true, digestChecked = false),
	var failure: String? = null
) : UpdateSource {
	val downloads = mutableListOf<String>()
	val discarded = mutableListOf<String>()

	override suspend fun feed(entry: PluginEntry): Feed = feeds[entry.id] ?: Feed.Offline("No connection")

	override suspend fun download(entry: PluginEntry, release: Release, onProgress: (Long, Long) -> Unit): DownloadResult {
		downloads += "${entry.id}:${release.version}"
		failure?.let { return DownloadResult.Failed(it) }
		return DownloadResult.Ok(File("/cache/${release.asset.name}"), release, verification)
	}

	override suspend fun discard(file: String) {
		discarded += file
	}
}

/** An [ImageExporter] that records what it was handed and whether the staged file still existed then. */
class FakeExporter(override val stagingDir: File, var place: String? = "Downloads") : ImageExporter {
	class Export(val name: String, val path: String, val bytes: Int)

	val exports = mutableListOf<Export>()

	override suspend fun export(file: File, displayName: String): String? {
		exports += Export(displayName, file.path, file.length().toInt())
		return place
	}
}

fun environment(
	dir: File,
	engine: FakeEngine = FakeEngine(),
	framework: FakeFramework? = FakeFramework(),
	updates: UpdateSource = FakeUpdates(),
	pickImage: suspend () -> String? = { null },
	authenticate: suspend () -> Boolean = { true },
	health: suspend () -> FrameworkHealth? = { null },
	exporter: ImageExporter? = null
) = EnginesEnvironment(engine, framework, catalog, updates, newAudit(dir), pickImage, authenticate, health, exporter) { NOW }

/** A fake HTTP layer: [handler] answers every request the client makes. */
fun fakeClient(handler: (Request) -> Response): OkHttpClient =
	OkHttpClient.Builder().addInterceptor(Interceptor { chain -> handler(chain.request()) }).build()

fun Request.answer(code: Int, body: String = "", vararg headers: Pair<String, String>): Response =
	answer(code, body.toByteArray(), *headers)

fun Request.answer(code: Int, body: ByteArray, vararg headers: Pair<String, String>): Response =
	Response.Builder().request(this).protocol(Protocol.HTTP_1_1).code(code).message("fake")
		.body(body.toResponseBody()).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
