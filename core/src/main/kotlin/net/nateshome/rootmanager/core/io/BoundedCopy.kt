package net.nateshome.rootmanager.core.io

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Byte caps for files the user picks from a document provider, which may hand over any amount of data. */
object PickLimits {
    const val BACKUP: Long = 1L * 1024 * 1024
    const val ZIP: Long = 512L * 1024 * 1024
    const val IMAGE: Long = 256L * 1024 * 1024
}

/** The stream ran past its cap. The message is written for the person who picked the file. */
class TooLargeException(val limit: Long) : IOException("That file is too large (limit ${limit.megabytes()})")

private fun Long.megabytes(): String = if (this >= 1024 * 1024) "${this / (1024 * 1024)} MiB" else "$this bytes"

/** Copies at most [limit] bytes; throws [TooLargeException] as soon as one more byte arrives. Returns the byte count. */
fun InputStream.copyToLimited(out: OutputStream, limit: Long): Long {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val n = read(buffer)
        if (n < 0) return total
        total += n
        if (total > limit) throw TooLargeException(limit)
        out.write(buffer, 0, n)
    }
}

/** Reads the whole stream into memory, never holding more than [limit] bytes. */
fun InputStream.readBytesLimited(limit: Long): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    copyToLimited(out, limit)
    return out.toByteArray()
}

/** Streams into [dest] with a cap; on any failure the partly written file is deleted. */
fun InputStream.copyToFileLimited(dest: File, limit: Long): Long {
    try {
        return dest.outputStream().use { copyToLimited(it, limit) }
    } catch (e: Throwable) {
        dest.delete()
        throw e
    }
}
