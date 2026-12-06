/*
 * The object returned by `ksu.io()` and the objects it hands out.
 *
 * Derived from the KernelSU manager's webui/file/ (KsuIO.kt, FileInterface.kt,
 * FileInputStreamInterface.kt, FileOutputStreamInterface.kt, RandomAccessFileInterface.kt;
 * https://github.com/tiann/KernelSU), Copyright (C) KernelSU contributors, licensed GPL-3.0.
 * Adapted for this app: root access goes through [BridgeContext] instead of libsu streams, and
 * every call is refused once the page has left the module's origin.
 */
package net.nateshome.rootmanager.feature.webui

import android.webkit.JavascriptInterface
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class KsuIo(private val context: BridgeContext) {
    private val blobs: RootBlobs = ShellBlobs(context)
    internal val inputs = ConcurrentHashMap<String, InputHandle>()
    internal val outputs = ConcurrentHashMap<String, OutputHandle>()
    internal val randomFiles = ConcurrentHashMap<String, RandomAccessHandle>()

    private val inputStreams = FileInputStreamInterface()
    private val outputStreams = FileOutputStreamInterface()
    private val randomAccess = RandomAccessFileInterface()

    @JavascriptInterface
    fun version(): Int = IO_VERSION

    @JavascriptInterface
    fun File(path: String): FileInterface = FileInterface(path)

    @JavascriptInterface
    fun FileInputStream(): FileInputStreamInterface = inputStreams

    @JavascriptInterface
    fun FileOutputStream(): FileOutputStreamInterface = outputStreams

    @JavascriptInterface
    fun RandomAccessFile(): RandomAccessFileInterface = randomAccess

    private fun canOpen(): Boolean = inputs.size + outputs.size + randomFiles.size < MAX_OPEN_HANDLES

    /** Flushes and drops every open handle (page closed). */
    fun destroy() {
        outputs.values.forEach { runCatching { it.close() } }
        inputs.clear()
        outputs.clear()
        randomFiles.clear()
    }

    private inline fun <T> guarded(default: T, block: () -> T): T =
        if (!context.bridgeAllowed) default else runCatching(block).getOrDefault(default)

    private fun newId() = UUID.randomUUID().toString()

    inner class FileInterface(private val path: String) {
        private fun ok(command: () -> String): Boolean = guarded(false) { context.runRoot(command()).isSuccess }
        private fun out(command: () -> String): String? = guarded(null) { context.runRoot(command()).takeIf { it.isSuccess }?.out }

        @JavascriptInterface fun exists(): Boolean = ok { FsCommands.test('e', path) }
        @JavascriptInterface fun isFile(): Boolean = ok { FsCommands.test('f', path) }
        @JavascriptInterface fun isDirectory(): Boolean = ok { FsCommands.test('d', path) }
        @JavascriptInterface fun canRead(): Boolean = ok { FsCommands.test('r', path) }
        @JavascriptInterface fun canWrite(): Boolean = ok { FsCommands.test('w', path) }
        @JavascriptInterface fun canExecute(): Boolean = ok { FsCommands.test('x', path) }
        @JavascriptInterface fun createNewFile(): Boolean = ok { FsCommands.createNewFile(path) }
        @JavascriptInterface fun delete(): Boolean = ok { FsCommands.delete(path) }
        @JavascriptInterface fun deleteRecursive(): Boolean = ok { FsCommands.deleteRecursive(path) }
        @JavascriptInterface fun mkdir(): Boolean = ok { FsCommands.mkdir(path) }
        @JavascriptInterface fun mkdirs(): Boolean = ok { FsCommands.mkdirs(path) }
        @JavascriptInterface fun renameTo(destPath: String): Boolean = ok { FsCommands.renameTo(path, destPath) }

        @JavascriptInterface
        fun list(): String = names().let { JsonArray(it.map(::JsonPrimitive)).toString() }

        @JavascriptInterface
        fun listFiles(): String {
            val base = path.trimEnd('/')
            return JsonArray(names().map { JsonPrimitive("$base/$it") }).toString()
        }

        private fun names(): List<String> = out { FsCommands.list(path) }?.lines()?.filter { it.isNotEmpty() }.orEmpty()

        @JavascriptInterface fun length(): Long = out { FsCommands.length(path) }?.trim()?.toLongOrNull() ?: -1L
        @JavascriptInterface fun lastModified(): Long = out { FsCommands.lastModified(path) }?.trim()?.toLongOrNull()?.times(1000) ?: -1L
        @JavascriptInterface fun setLastModified(time: Long): Boolean = ok { FsCommands.setLastModified(path, time) }
        @JavascriptInterface fun getAbsolutePath(): String = path
        @JavascriptInterface fun getCanonicalPath(): String = out { FsCommands.canonical(path) }?.trim()?.takeIf { it.isNotEmpty() } ?: path
        @JavascriptInterface fun getParent(): String? = FsCommands.parentOf(path)
        @JavascriptInterface fun getPath(): String = path
        @JavascriptInterface fun getName(): String = FsCommands.nameOf(path)
        @JavascriptInterface fun isHidden(): Boolean = FsCommands.nameOf(path).startsWith(".")
        @JavascriptInterface fun isBlock(): Boolean = ok { FsCommands.test('b', path) }
        @JavascriptInterface fun isCharacter(): Boolean = ok { FsCommands.test('c', path) }
        @JavascriptInterface fun isSymlink(): Boolean = ok { FsCommands.test('L', path) }
        @JavascriptInterface fun createNewSymlink(target: String): Boolean = ok { FsCommands.createNewSymlink(path, target) }
        @JavascriptInterface fun createNewLink(existing: String): Boolean = ok { FsCommands.createNewLink(path, existing) }
        @JavascriptInterface fun clear(): Boolean = ok { FsCommands.clear(path) }
        @JavascriptInterface fun setReadOnly(): Boolean = ok { FsCommands.setReadOnly(path) }
        @JavascriptInterface fun setReadable(readable: Boolean, ownerOnly: Boolean): Boolean = ok { FsCommands.setPermission(path, 'r', readable, ownerOnly) }
        @JavascriptInterface fun setWritable(writable: Boolean, ownerOnly: Boolean): Boolean = ok { FsCommands.setPermission(path, 'w', writable, ownerOnly) }
        @JavascriptInterface fun setExecutable(executable: Boolean, ownerOnly: Boolean): Boolean = ok { FsCommands.setPermission(path, 'x', executable, ownerOnly) }
        @JavascriptInterface fun getFreeSpace(): Long = out { FsCommands.space(path, 'f') }?.let(FsCommands::parseSpace) ?: -1L
        @JavascriptInterface fun getTotalSpace(): Long = out { FsCommands.space(path, 'b') }?.let(FsCommands::parseSpace) ?: -1L
        @JavascriptInterface fun getUsableSpace(): Long = out { FsCommands.space(path, 'a') }?.let(FsCommands::parseSpace) ?: -1L

        @JavascriptInterface
        fun newInputStream(): String = guarded("") {
            if (!canOpen()) return@guarded ""
            val id = newId()
            inputs[id] = InputHandle(blobs, BlobCommands.requireAbsolute(path))
            id
        }

        @JavascriptInterface
        fun newOutputStream(append: Boolean): String = guarded("") {
            if (!canOpen()) return@guarded ""
            val id = newId()
            outputs[id] = OutputHandle(blobs, BlobCommands.requireAbsolute(path), append)
            id
        }

        @JavascriptInterface
        fun newOutputStream(): String = newOutputStream(false)

        @JavascriptInterface
        override fun toString(): String = path
    }

    inner class FileInputStreamInterface {
        @JavascriptInterface
        fun open(path: String): String = guarded("") {
            if (!canOpen() || blobs.size(path) < 0) return@guarded ""
            val id = newId()
            inputs[id] = InputHandle(blobs, BlobCommands.requireAbsolute(path))
            id
        }

        @JavascriptInterface fun read(id: String): String = read(id, DEFAULT_CHUNK_SIZE)

        @JavascriptInterface
        fun read(id: String, maxBytes: Int): String = guarded("") {
            val bytes = inputs[id]?.read(maxBytes) ?: return@guarded ""
            Base64.getEncoder().encodeToString(bytes)
        }

        @JavascriptInterface
        fun available(id: String): Int = guarded(0) { inputs[id]?.available() ?: 0 }

        @JavascriptInterface
        fun close(id: String): Boolean = guarded(false) { inputs.remove(id) != null }
    }

    inner class FileOutputStreamInterface {
        @JavascriptInterface
        fun open(path: String, append: Boolean): String = guarded("") {
            if (!canOpen()) return@guarded ""
            val handle = OutputHandle(blobs, BlobCommands.requireAbsolute(path), append)
            val id = newId()
            outputs[id] = handle
            id
        }

        @JavascriptInterface fun open(path: String): String = open(path, false)

        @JavascriptInterface
        fun writeByte(id: String, b: Int): Boolean = guarded(false) {
            outputs[id]?.write(byteArrayOf(b.toByte())) ?: return@guarded false
            true
        }

        @JavascriptInterface
        fun write(id: String, base64: String): Boolean = guarded(false) {
            val handle = outputs[id] ?: return@guarded false
            handle.write(Base64.getDecoder().decode(base64))
            true
        }

        @JavascriptInterface
        fun flush(id: String): Boolean = guarded(false) {
            outputs[id]?.flush() ?: return@guarded false
            true
        }

        @JavascriptInterface
        fun close(id: String): Boolean = guarded(false) {
            val handle = outputs.remove(id) ?: return@guarded false
            handle.close()
            true
        }
    }

    inner class RandomAccessFileInterface {
        @JavascriptInterface
        fun open(path: String, mode: String): String = guarded("") {
            if (!canOpen()) return@guarded ""
            val id = newId()
            randomFiles[id] = RandomAccessHandle(blobs, BlobCommands.requireAbsolute(path), mode)
            id
        }

        private inline fun <T> raf(id: String, default: T, block: (RandomAccessHandle) -> T): T =
            guarded(default) { randomFiles[id]?.let(block) ?: default }

        @JavascriptInterface fun read(id: String): Int = raf(id, -1) { it.read() }

        @JavascriptInterface
        fun readBytes(id: String, len: Int): String = raf(id, "") {
            val bytes = it.readBytes(len)
            if (bytes.isEmpty()) "" else Base64.getEncoder().encodeToString(bytes)
        }

        @JavascriptInterface fun readBoolean(id: String): Boolean = raf(id, false) { it.readBoolean() }
        @JavascriptInterface fun readByte(id: String): Byte = raf(id, 0) { it.readByte() }
        @JavascriptInterface fun readInt(id: String): Int = raf(id, 0) { it.readInt() }
        @JavascriptInterface fun readLong(id: String): Long = raf(id, 0L) { it.readLong() }
        @JavascriptInterface fun readShort(id: String): Short = raf(id, 0) { it.readShort() }
        @JavascriptInterface fun readFloat(id: String): Float = raf(id, 0f) { it.readFloat() }
        @JavascriptInterface fun readDouble(id: String): Double = raf(id, 0.0) { it.readDouble() }
        @JavascriptInterface fun readUTF(id: String): String = raf(id, "") { it.readUTF() }
        @JavascriptInterface fun readLine(id: String): String? = raf<String?>(id, null) { it.readLine() }

        @JavascriptInterface fun write(id: String, b: Int) { raf(id, Unit) { it.writeByte(b) } }
        @JavascriptInterface fun writeBase64(id: String, data: String) { raf(id, Unit) { it.write(Base64.getDecoder().decode(data)) } }
        @JavascriptInterface fun writeBoolean(id: String, v: Boolean) { raf(id, Unit) { it.writeBoolean(v) } }
        @JavascriptInterface fun writeByte(id: String, v: Int) { raf(id, Unit) { it.writeByte(v) } }
        @JavascriptInterface fun writeInt(id: String, v: Int) { raf(id, Unit) { it.writeInt(v) } }
        @JavascriptInterface fun writeLong(id: String, v: Long) { raf(id, Unit) { it.writeLong(v) } }
        @JavascriptInterface fun writeShort(id: String, v: Int) { raf(id, Unit) { it.writeShort(v) } }
        @JavascriptInterface fun writeFloat(id: String, v: Float) { raf(id, Unit) { it.writeFloat(v) } }
        @JavascriptInterface fun writeDouble(id: String, v: Double) { raf(id, Unit) { it.writeDouble(v) } }
        @JavascriptInterface fun writeUTF(id: String, str: String) { raf(id, Unit) { it.writeUTF(str) } }

        @JavascriptInterface
        fun seek(id: String, pos: Long): Boolean = guarded(false) {
            val handle = randomFiles[id] ?: return@guarded false
            handle.seek(pos)
            true
        }

        @JavascriptInterface fun getFilePointer(id: String): Long = raf(id, -1L) { it.getFilePointer() }
        @JavascriptInterface fun length(id: String): Long = raf(id, -1L) { it.length() }

        @JavascriptInterface
        fun setLength(id: String, newLength: Long): Boolean = guarded(false) {
            val handle = randomFiles[id] ?: return@guarded false
            handle.setLength(newLength)
            true
        }

        @JavascriptInterface
        fun close(id: String): Boolean = guarded(false) { randomFiles.remove(id) != null }
    }

    companion object {
        const val IO_VERSION = 1
        const val MAX_OPEN_HANDLES = 50
    }
}
