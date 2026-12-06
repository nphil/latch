package net.nateshome.rootmanager.feature.engines

import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.registry.EngineCatalog
import net.nateshome.rootmanager.core.registry.PluginEntry
import net.nateshome.rootmanager.core.xposed.XposedFramework
import okhttp3.OkHttpClient
import java.io.File

/** Where releases come from and how a downloaded one is checked. A fake stands in for it in tests. */
interface UpdateSource {
	suspend fun feed(entry: PluginEntry): Feed

	/** Downloads [release] and verifies it (signer pin or published checksum). */
	suspend fun download(entry: PluginEntry, release: Release, onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }): DownloadResult
}

/**
 * The real [UpdateSource]: GitHub through [client], files and the feed cache under [cacheDir].
 * [channel] is read at every feed load, so the app can keep the user's choice in its settings and
 * the next refresh follows it; the saved answer serves both channels.
 */
class ReleaseService(
	client: OkHttpClient,
	cacheDir: File,
	signers: ApkSigners,
	private val channel: () -> UpdateChannel = { UpdateChannel.STABLE },
	clockMillis: () -> Long = System::currentTimeMillis
) : UpdateSource {
	private val feed = ReleaseFeed(client, File(cacheDir, "feeds"), clockMillis)
	private val downloader = ReleaseDownloader(client, File(cacheDir, "downloads"), signers)

	override suspend fun feed(entry: PluginEntry): Feed = feed.load(entry, channel())

	override suspend fun download(entry: PluginEntry, release: Release, onProgress: (Long, Long) -> Unit): DownloadResult =
		downloader.download(entry, release, onProgress)
}

/**
 * What the Engines destination needs from the app. [framework] is null when no Xposed framework
 * adapter is active. [pickImage] lets the user choose a boot or init_boot image and returns an
 * absolute path to a readable copy (null: cancelled). [authenticate] asks for the device lock
 * before a boot image write. [health] reads the framework's SELinux and dex wrapper state
 * (`ShellHealthProbe(shell)::read`); null leaves those rows out.
 */
class EnginesEnvironment(
	val engine: RootEngine,
	val framework: XposedFramework?,
	val catalog: EngineCatalog,
	val updates: UpdateSource,
	val audit: AuditLog,
	val pickImage: suspend () -> String? = { null },
	val authenticate: suspend () -> Boolean = { true },
	val health: suspend () -> FrameworkHealth? = { null },
	val clockMillis: () -> Long = System::currentTimeMillis
)
