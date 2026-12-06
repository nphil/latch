package net.nateshome.rootmanager.core.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File

/**
 * One thing the app did as root. [source] is the screen or flow (`root`, `modules`, `engine`),
 * [action] a short verb phrase, [target] what it acted on (uid, module id, package).
 */
@Serializable
data class AuditEntry(
    val timeMillis: Long,
    val source: String,
    val action: String,
    val target: String = "",
    val detail: String = "",
    val ok: Boolean = true,
)

/**
 * Append-only, capped, file-backed log of root actions (one JSON object per line).
 * Only the newest [cap] entries are ever returned. The file is compacted when it reaches
 * twice the cap, so it stays small without rewriting on every append.
 */
class AuditLog(private val file: File, val cap: Int = DEFAULT_CAP) {
    init {
        require(cap > 0) { "cap must be positive" }
    }

    private val mutex = Mutex()
    private var lineCount = -1
    private val live = MutableSharedFlow<AuditEntry>(extraBufferCapacity = 64)

    /** Each entry as it is appended (not replayed). */
    val appended: SharedFlow<AuditEntry> = live.asSharedFlow()

    suspend fun append(entry: AuditEntry) {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                file.parentFile?.mkdirs()
                if (lineCount < 0) lineCount = readLines().size
                file.appendText(json.encodeToString(AuditEntry.serializer(), entry) + "\n")
                lineCount++
                if (lineCount >= cap * 2) {
                    val kept = readLines().takeLast(cap)
                    val tmp = File(file.path + ".tmp")
                    tmp.writeText(kept.joinToString("") { it + "\n" })
                    if (!tmp.renameTo(file)) {
                        file.writeText(tmp.readText())
                        tmp.delete()
                    }
                    lineCount = kept.size
                }
            }
        }
        live.tryEmit(entry)
    }

    /** Newest [cap] entries, oldest first. Unreadable lines are skipped. */
    suspend fun entries(): List<AuditEntry> = mutex.withLock {
        withContext(Dispatchers.IO) {
            readLines().takeLast(cap).mapNotNull {
                try {
                    json.decodeFromString(AuditEntry.serializer(), it)
                } catch (_: SerializationException) {
                    null
                }
            }
        }
    }

    private fun readLines(): List<String> =
        if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()

    companion object {
        const val DEFAULT_CAP = 1000
        private val json = Json { ignoreUnknownKeys = true }
    }
}
