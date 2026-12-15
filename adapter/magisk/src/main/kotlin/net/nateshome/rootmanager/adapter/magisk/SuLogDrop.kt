package net.nateshome.rootmanager.adapter.magisk

import net.nateshome.rootmanager.core.engine.SuLogEntry
import java.io.File

/**
 * Reads the copy of the recorder's history that the helper module leaves in this app's own cache folder
 * ([dropDir], files `sulogs.db`, `-wal`, `-shm` and a `seq` marker written last). It needs no root: a root
 * request of our own would itself be recorded, which would wake the helper's watcher again.
 * The files are copied to [workDir] and opened there read-only. Returns null when there is no copy or the
 * marker is older than [MAX_AGE_MILLIS] (the helper is not running); it never falls back to root.
 */
class SuLogDrop(private val dropDir: File, private val workDir: File, private val clockMillis: () -> Long = System::currentTimeMillis) {

    fun read(): List<SuLogEntry>? {
        val seq = File(dropDir, "seq")
        val written = runCatching { seq.readText().trim().substringBefore(' ').toLong() }.getOrNull() ?: return null
        if (clockMillis() - written * 1000 !in 0..MAX_AGE_MILLIS) return null
        val dir = File(workDir, "drop-${System.nanoTime()}")
        return try {
            check(dir.mkdirs())
            var found = false
            for (suffix in listOf("", "-wal", "-shm")) {
                val from = File(dropDir, SuLogReader.DB_NAME + suffix)
                if (!from.isFile) continue
                from.copyTo(File(dir, SuLogReader.DB_NAME + suffix))
                if (suffix.isEmpty()) found = true
            }
            if (found) SuLogReader.query(File(dir, SuLogReader.DB_NAME)) else null
        } catch (_: Exception) {
            null
        } finally {
            dir.deleteRecursively()
        }
    }

    companion object {
        /** The helper broadcasts right after writing the marker; a minute is far more than the receiver needs. */
        const val MAX_AGE_MILLIS = 60_000L
    }
}
