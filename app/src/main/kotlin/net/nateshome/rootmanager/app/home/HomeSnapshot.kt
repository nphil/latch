package net.nateshome.rootmanager.app.home

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.engine.GrantCounts
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.xposed.FrameworkStatus
import java.io.File

/** A value and the time (epoch milliseconds) it was read from the device. */
@Serializable
data class Stamped<T>(val value: T, val at: Long)

/** What the engine read said: its status, and whether root was granted to this app at all. */
@Serializable
data class EngineRead(val status: EngineStatus, val rootGranted: Boolean)

/**
 * The last Home the app drew from real reads, kept in a small file so the next start shows it at once and
 * refreshes in place. A missing part was never read. Open-ended: unknown keys are ignored, a file from another
 * schema or another engine is dropped (see [HomeSnapshotStore.decode]).
 */
@Serializable
data class HomeSnapshot(
	val schema: Int = SCHEMA,
	val engineName: String,
	val frameworkName: String,
	val engine: Stamped<EngineRead>? = null,
	val engineUpdate: Stamped<Update?>? = null,
	val framework: Stamped<FrameworkStatus?>? = null,
	val modules: Stamped<List<Module>>? = null,
	val grants: Stamped<GrantCounts?>? = null,
	val moduleUpdateCount: Int = 0,
	val attention: List<Attention> = emptyList()
) {
	companion object {
		const val SCHEMA = 1
	}
}

/**
 * Home's snapshot file. [cached] is read once, when the store is made (a few hundred bytes), so the screen's
 * first state needs no further file access. [save] writes a temporary file and renames it, so a kill mid-write
 * leaves the old snapshot.
 */
class HomeSnapshotStore(private val file: File) {
	val cached: HomeSnapshot? = runCatching { decode(file.readText()) }.getOrNull()

	suspend fun save(snapshot: HomeSnapshot) = withContext(Dispatchers.IO) {
		runCatching {
			val tmp = File(file.parentFile, file.name + ".tmp")
			tmp.writeText(encode(snapshot))
			if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
		}
		Unit
	}

	companion object {
		private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

		fun encode(s: HomeSnapshot): String = json.encodeToString(HomeSnapshot.serializer(), s)

		/** The snapshot in [text], or null when it is unreadable or from another schema. */
		fun decode(text: String): HomeSnapshot? =
			runCatching { json.decodeFromString(HomeSnapshot.serializer(), text) }.getOrNull()?.takeIf { it.schema == HomeSnapshot.SCHEMA }
	}
}
