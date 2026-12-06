/*
 * Saving files a page produces (`ksu_download`): name cleaning and chunk spooling.
 *
 * Derived from the KernelSU manager's Download.kt and BlobDownloadHandler.kt
 * (https://github.com/tiann/KernelSU), Copyright (C) KernelSU contributors, licensed GPL-3.0.
 * Adapted for this app: a finished spool is saved at once, so the internal blob URL is never served.
 */
package net.nateshome.rootmanager.feature.webui

import java.io.File
import java.io.OutputStream
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object DownloadNames {
    private const val DEFAULT_NAME = "download.bin"

    /** A plain file name: no folders, never `.` or `..`, no control characters. */
    fun sanitize(requested: String?): String {
        val candidate = requested.orEmpty()
            .filter { it.code >= 0x20 && it.code != 0x7f }
            .trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        if (candidate.isEmpty() || candidate == "." || candidate == "..") return DEFAULT_NAME
        return candidate.take(200)
    }

    fun mimeFor(fileName: String, requested: String?): String =
        requested?.takeIf { it.isNotBlank() && '/' in it } ?: MimeTypes.guessOrNull(fileName) ?: "application/octet-stream"
}

/** A download whose pieces arrive from the page one base64 chunk at a time. */
class ChunkedDownloads(private val cacheDir: File, private val maxBytes: Long = MAX_BYTES, private val maxOpen: Int = MAX_OPEN) {
    class Finished(val file: File, val fileName: String, val mimeType: String)

    private class Pending(val fileName: String, val mimeType: String, val file: File, val out: OutputStream) {
        var written = 0L
        var completed = false
    }

    private val pending = ConcurrentHashMap<String, Pending>()

    /** Opens a spool and returns its id, or null when too many are open or the file cannot be created. */
    fun start(fileName: String?, mimeType: String?): String? {
        if (pending.size >= maxOpen) return null
        val name = DownloadNames.sanitize(fileName)
        return try {
            val file = File.createTempFile("rm-webui-", ".part", cacheDir)
            val id = UUID.randomUUID().toString()
            pending[id] = Pending(name, DownloadNames.mimeFor(name, mimeType), file, file.outputStream().buffered(64 * 1024))
            id
        } catch (_: Exception) {
            null
        }
    }

    fun write(id: String, base64Chunk: String): Boolean {
        val download = pending[id] ?: return false
        return try {
            val bytes = Base64.getDecoder().decode(base64Chunk)
            synchronized(download) {
                if (download.completed || download.written + bytes.size > maxBytes) {
                    cancel(id)
                    return false
                }
                download.out.write(bytes)
                download.written += bytes.size
            }
            true
        } catch (_: Exception) {
            cancel(id)
            false
        }
    }

    /** Closes the spool and hands over the file; the caller deletes it. Null when unknown or unreadable. */
    fun finish(id: String): Finished? {
        val download = pending.remove(id) ?: return null
        return try {
            synchronized(download) {
                if (download.completed) return null
                download.completed = true
                download.out.close()
            }
            Finished(download.file, download.fileName, download.mimeType)
        } catch (_: Exception) {
            download.file.delete()
            null
        }
    }

    fun cancel(id: String) {
        pending.remove(id)?.let {
            runCatching { it.out.close() }
            it.file.delete()
        }
    }

    fun cancelAll() = pending.keys.toList().forEach(::cancel)

    companion object {
        const val MAX_BYTES = 512L * 1024 * 1024
        const val MAX_OPEN = 8
    }
}
