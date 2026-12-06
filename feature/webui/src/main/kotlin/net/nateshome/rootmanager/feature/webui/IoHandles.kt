/*
 * Stream and random-access handles behind `ksu.io()`.
 *
 * Derived from the KernelSU manager's FileInputStreamInterface, FileOutputStreamInterface,
 * RandomAccessFileInterface (https://github.com/tiann/KernelSU), Copyright (C) KernelSU
 * contributors, licensed GPL-3.0. Adapted for this app: handles work on [RootBlobs] ranges.
 */
package net.nateshome.rootmanager.feature.webui

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer

const val MAX_CHUNK_SIZE = 64 * 1024
const val DEFAULT_CHUNK_SIZE = 8 * 1024
private const val LINE_CHUNK = 512

/** Sequential reader; each read is one ranged read. */
class InputHandle(private val blobs: RootBlobs, private val path: String) {
    private var offset = 0L

    /** Next chunk of at most [maxBytes] (1..64 KiB), empty at the end. */
    @Synchronized
    fun read(maxBytes: Int = DEFAULT_CHUNK_SIZE): ByteArray {
        val bytes = blobs.read(path, offset, maxBytes.coerceIn(1, MAX_CHUNK_SIZE))
        offset += bytes.size
        return bytes
    }

    @Synchronized
    fun available(): Int = (blobs.size(path) - offset).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
}

/** Buffered sequential writer: the file is only touched when the buffer fills, on flush and on close. */
class OutputHandle(private val blobs: RootBlobs, private val path: String, append: Boolean) {
    private val buffer = ByteArrayOutputStream()

    init {
        if (append) blobs.create(path) else blobs.truncate(path, 0)
    }

    @Synchronized
    fun write(data: ByteArray) {
        buffer.write(data)
        if (buffer.size() >= MAX_CHUNK_SIZE) flush()
    }

    @Synchronized
    fun flush() {
        if (buffer.size() == 0) return
        val data = buffer.toByteArray()
        buffer.reset()
        blobs.append(path, data)
    }

    @Synchronized
    fun close() = flush()
}

/** `java.io.RandomAccessFile` over [RootBlobs]: modes `r`, `rw`, `rws`, `rwd`; big-endian like Java. */
class RandomAccessHandle(private val blobs: RootBlobs, private val path: String, mode: String) {
    private val writable: Boolean = when (mode) {
        "r" -> false
        "rw", "rws", "rwd" -> true
        else -> throw IllegalArgumentException("Invalid mode")
    }
    private var position = 0L

    init {
        if (writable) blobs.create(path) else if (blobs.size(path) < 0) throw java.io.FileNotFoundException(path)
    }

    @Synchronized fun getFilePointer(): Long = position
    @Synchronized fun length(): Long = blobs.size(path).also { if (it < 0) throw IOException("File is gone") }

    @Synchronized
    fun seek(pos: Long) {
        if (pos < 0) throw IOException("Negative seek offset")
        position = pos
    }

    @Synchronized
    fun setLength(newLength: Long) {
        requireWritable()
        blobs.truncate(path, newLength)
        if (position > newLength) position = newLength
    }

    /** One byte (0..255), or -1 at the end. */
    @Synchronized
    fun read(): Int {
        val b = blobs.read(path, position, 1)
        if (b.isEmpty()) return -1
        position++
        return b[0].toInt() and 0xff
    }

    /** Up to [length] bytes; empty at the end. */
    @Synchronized
    fun readBytes(length: Int): ByteArray {
        require(length >= 0) { "Negative length" }
        val out = ByteArrayOutputStream()
        var remaining = length
        while (remaining > 0) {
            val chunk = blobs.read(path, position, minOf(remaining, MAX_CHUNK_SIZE))
            if (chunk.isEmpty()) break
            out.write(chunk)
            position += chunk.size
            remaining -= chunk.size
        }
        return out.toByteArray()
    }

    @Synchronized
    private fun readFully(n: Int): ByteBuffer {
        val bytes = readBytes(n)
        if (bytes.size < n) throw EOFException()
        return ByteBuffer.wrap(bytes)
    }

    @Synchronized fun readBoolean(): Boolean = readFully(1).get().toInt() != 0
    @Synchronized fun readByte(): Byte = readFully(1).get()
    @Synchronized fun readShort(): Short = readFully(2).short
    @Synchronized fun readInt(): Int = readFully(4).int
    @Synchronized fun readLong(): Long = readFully(8).long
    @Synchronized fun readFloat(): Float = readFully(4).float
    @Synchronized fun readDouble(): Double = readFully(8).double

    /** Modified UTF-8 with a two-byte length, as `DataInput.readUTF`. */
    @Synchronized
    fun readUTF(): String {
        val head = readFully(2)
        val length = head.short.toInt() and 0xffff
        val body = readFully(length)
        val joined = ByteArray(2 + length)
        joined[0] = (length shr 8).toByte()
        joined[1] = length.toByte()
        body.get(joined, 2, length)
        return DataInputStream(ByteArrayInputStream(joined)).readUTF()
    }

    /** A line up to `\n`, `\r` or `\r\n` (bytes taken as Latin-1, like `RandomAccessFile.readLine`); null at the end. */
    @Synchronized
    fun readLine(): String? {
        val line = ByteArrayOutputStream()
        var sawAny = false
        while (true) {
            val chunk = blobs.read(path, position, LINE_CHUNK)
            if (chunk.isEmpty()) return if (sawAny) String(line.toByteArray(), Charsets.ISO_8859_1) else null
            sawAny = true
            val end = chunk.indexOfFirst { it == '\n'.code.toByte() || it == '\r'.code.toByte() }
            if (end < 0) {
                line.write(chunk)
                position += chunk.size
                continue
            }
            line.write(chunk, 0, end)
            position += end + 1
            if (chunk[end] == '\r'.code.toByte()) {
                val next = if (end + 1 < chunk.size) chunk[end + 1] else blobs.read(path, position, 1).firstOrNull()
                if (next == '\n'.code.toByte()) position++
            }
            return String(line.toByteArray(), Charsets.ISO_8859_1)
        }
    }

    @Synchronized
    fun write(data: ByteArray) {
        requireWritable()
        var offset = 0
        while (offset < data.size) {
            val n = minOf(MAX_CHUNK_SIZE, data.size - offset)
            blobs.write(path, position, data.copyOfRange(offset, offset + n))
            position += n
            offset += n
        }
    }

    @Synchronized fun writeByte(v: Int) = write(byteArrayOf(v.toByte()))
    @Synchronized fun writeBoolean(v: Boolean) = write(byteArrayOf(if (v) 1 else 0))
    @Synchronized fun writeShort(v: Int) = write(ByteBuffer.allocate(2).putShort(v.toShort()).array())
    @Synchronized fun writeInt(v: Int) = write(ByteBuffer.allocate(4).putInt(v).array())
    @Synchronized fun writeLong(v: Long) = write(ByteBuffer.allocate(8).putLong(v).array())
    @Synchronized fun writeFloat(v: Float) = write(ByteBuffer.allocate(4).putFloat(v).array())
    @Synchronized fun writeDouble(v: Double) = write(ByteBuffer.allocate(8).putDouble(v).array())

    @Synchronized
    fun writeUTF(text: String) {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).writeUTF(text)
        write(out.toByteArray())
    }

    private fun requireWritable() {
        if (!writable) throw IOException("File opened read-only")
    }
}
