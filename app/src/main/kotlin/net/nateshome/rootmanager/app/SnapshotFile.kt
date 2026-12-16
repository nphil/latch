package net.nateshome.rootmanager.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * One tab's last known content in a small JSON file: [cached] is read once, when this is made (off the main thread,
 * with the rest of the graph), and [save] replaces the file in the background. An unreadable file is no snapshot.
 */
class SnapshotFile<T : Any>(private val file: File, private val serializer: KSerializer<T>, private val scope: CoroutineScope) {
	val cached: T? = runCatching { json.decodeFromString(serializer, file.readText()) }.getOrNull()

	fun save(value: T) {
		scope.launch(Dispatchers.IO) {
			runCatching {
				val tmp = File(file.parentFile, file.name + ".tmp")
				tmp.writeText(json.encodeToString(serializer, value))
				if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
			}
		}
	}

	private companion object {
		val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
	}
}
