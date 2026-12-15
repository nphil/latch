package net.nateshome.rootmanager.feature.hide

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.shell.RootShell

/**
 * Updates for the hiding modules, for the app to merge into its own Updates list.
 *
 * [updates] maps an installed module id (`hma_oss_zygisk`, `playintegrityfork` or `playintegrityfix`)
 * to an [Update] whose `url` is the release asset. Call [refresh] with the app's normal update check.
 * A module waiting in `modules_update` counts as already installed, and a module that is not
 * installed has no update (the Hide root screen offers its install instead). [assetFor] gives the
 * published sha256 of an update's `url` so the app's verified download can check it.
 */
class HideUpdates(
	shell: RootShell,
	private val feed: HideReleaseFeed,
	private val catalog: HideCatalog = HideCatalog.bundled(),
	dataRoot: String = "/data"
) {
	private val probe = ModuleProbe(shell, dataRoot)
	private val lock = Mutex()
	private val _updates = MutableStateFlow<Map<String, Update>>(emptyMap())
	private val _latest = MutableStateFlow<Map<String, HideFeed>>(emptyMap())

	val updates: Flow<Map<String, Update>> = _updates.asStateFlow()

	/** The newest release (or the feed's error) per catalog key, `hma` and `pif`, as of the last [refresh]. */
	val feeds: StateFlow<Map<String, HideFeed>> = _latest.asStateFlow()

	val current: Map<String, Update> get() = _updates.value

	/** Looks at the device and the release lists again; returns the updates. */
	suspend fun refresh(): Map<String, Update> = lock.withLock {
		val states = probe.probe(catalog).modules
		val feeds = catalog.modules.associate { it.key to feed.load(it) }
		_latest.value = feeds
		val found = buildMap {
			for (s in states) {
				val id = s.moduleId ?: continue
				val latest = feeds[s.entry.key]?.latest ?: continue
				if (HideVersions.isNewer(latest.version, s.version)) put(id, Update(s.version, latest.version, latest.url))
			}
		}
		_updates.value = found
		found
	}

	/** The release behind an update url, with its published digest (null: none published). */
	fun assetFor(url: String): HideRelease? = _latest.value.values.firstNotNullOfOrNull { f -> f.releases.firstOrNull { it.url == url } }
}
