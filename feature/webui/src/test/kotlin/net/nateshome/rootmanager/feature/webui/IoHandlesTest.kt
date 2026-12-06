package net.nateshome.rootmanager.feature.webui

import net.nateshome.rootmanager.core.shell.FakeShell
import net.nateshome.rootmanager.core.shell.ShellResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Base64

/** Files in memory, with a log of the calls made. */
class MemoryBlobs : RootBlobs {
    val files = HashMap<String, ByteArray>()
    val calls = ArrayList<String>()

    override fun read(path: String, offset: Long, length: Int): ByteArray {
        calls += "read $offset $length"
        val data = files[path] ?: throw FileNotFoundException(path)
        if (offset >= data.size) return ByteArray(0)
        return data.copyOfRange(offset.toInt(), minOf(data.size.toLong(), offset + length).toInt())
    }

    override fun write(path: String, offset: Long, data: ByteArray) {
        calls += "write $offset ${data.size}"
        val old = files[path] ?: ByteArray(0)
        val out = old.copyOf(maxOf(old.size.toLong(), offset + data.size).toInt())
        data.copyInto(out, offset.toInt())
        files[path] = out
    }

    override fun append(path: String, data: ByteArray) {
        calls += "append ${data.size}"
        files[path] = (files[path] ?: ByteArray(0)) + data
    }

    override fun truncate(path: String, length: Long) {
        calls += "truncate $length"
        files[path] = (files[path] ?: ByteArray(0)).copyOf(length.toInt())
    }

    override fun create(path: String) {
        calls += "create"
        files.getOrPut(path) { ByteArray(0) }
    }

    override fun size(path: String): Long = files[path]?.size?.toLong() ?: -1
}

class IoHandlesTest {
    private val blobs = MemoryBlobs()
    private val path = "/data/local/tmp/f.bin"

    @Test fun randomAccessNumbersAreBigEndianLikeJava() {
        val f = RandomAccessHandle(blobs, path, "rw")
        f.writeInt(0x01020304)
        f.writeLong(0x1112131415161718L)
        f.writeShort(0x0a0b)
        f.writeBoolean(true)
        assertArrayEquals(
            byteArrayOf(1, 2, 3, 4, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0x18, 0x0a, 0x0b, 1),
            blobs.files[path],
        )
        f.seek(0)
        assertEquals(0x01020304, f.readInt())
        assertEquals(0x1112131415161718L, f.readLong())
        assertEquals(0x0a0b.toShort(), f.readShort())
        assertTrue(f.readBoolean())
        assertEquals(15L, f.getFilePointer())
        assertEquals(15L, f.length())
    }

    @Test fun floatsDoublesAndStringsRoundTrip() {
        val f = RandomAccessHandle(blobs, path, "rw")
        f.writeFloat(1.5f)
        f.writeDouble(-2.25)
        f.writeUTF("héllo ✓")
        f.writeByte(200)
        f.seek(0)
        assertEquals(1.5f, f.readFloat(), 0f)
        assertEquals(-2.25, f.readDouble(), 0.0)
        assertEquals("héllo ✓", f.readUTF())
        assertEquals(200, f.read())
        assertEquals(-1, f.read())
    }

    @Test fun readingPastTheEndIsAnEofErrorForTypedReads() {
        val f = RandomAccessHandle(blobs, path, "rw")
        f.write(byteArrayOf(1, 2, 3))
        f.seek(0)
        assertThrows(EOFException::class.java) { f.readInt() }
        f.seek(0)
        assertArrayEquals(byteArrayOf(1, 2, 3), f.readBytes(10))
        assertArrayEquals(ByteArray(0), f.readBytes(10))
    }

    @Test fun readLineHandlesAllLineEndings() {
        blobs.files[path] = "one\ntwo\r\nthree\rfour".toByteArray()
        val f = RandomAccessHandle(blobs, path, "r")
        assertEquals("one", f.readLine())
        assertEquals("two", f.readLine())
        assertEquals("three", f.readLine())
        assertEquals("four", f.readLine())
        assertNull(f.readLine())
    }

    @Test fun readLineStopsAtTheLineNotTheChunk() {
        blobs.files[path] = ("a".repeat(1000) + "\n" + "b\n").toByteArray()
        val f = RandomAccessHandle(blobs, path, "r")
        assertEquals("a".repeat(1000), f.readLine())
        assertEquals("b", f.readLine())
        assertEquals(1003L, f.getFilePointer())
    }

    @Test fun readOnlyHandlesRefuseWrites() {
        blobs.files[path] = byteArrayOf(1)
        val f = RandomAccessHandle(blobs, path, "r")
        assertThrows(IOException::class.java) { f.write(byteArrayOf(2)) }
        assertThrows(IOException::class.java) { f.setLength(0) }
        assertArrayEquals(byteArrayOf(1), blobs.files[path])
    }

    @Test fun modeAndMissingFile() {
        assertThrows(IllegalArgumentException::class.java) { RandomAccessHandle(blobs, path, "w") }
        assertThrows(IllegalArgumentException::class.java) { RandomAccessHandle(blobs, path, "") }
        assertThrows(FileNotFoundException::class.java) { RandomAccessHandle(blobs, "/missing", "r") }
        RandomAccessHandle(blobs, "/new", "rw")
        assertTrue(blobs.files.containsKey("/new"))
    }

    @Test fun seekingAndResizing() {
        val f = RandomAccessHandle(blobs, path, "rw")
        f.write("0123456789".toByteArray())
        f.seek(4)
        f.write("XY".toByteArray())
        assertEquals("0123XY6789", String(blobs.files[path]!!))
        f.setLength(5)
        assertEquals(5L, f.getFilePointer())
        assertEquals("0123X", String(blobs.files[path]!!))
        assertThrows(IOException::class.java) { f.seek(-1) }
    }

    @Test fun bigReadsAndWritesAreSplitIntoBoundedChunks() {
        val data = ByteArray(200_000) { (it * 31).toByte() }
        val f = RandomAccessHandle(blobs, path, "rw")
        f.write(data)
        assertTrue(blobs.calls.all { it.startsWith("create") || it.split(' ')[2].toInt() <= MAX_CHUNK_SIZE })
        assertEquals(4, blobs.calls.count { it.startsWith("write") })
        f.seek(0)
        blobs.calls.clear()
        assertArrayEquals(data, f.readBytes(data.size))
        assertTrue(blobs.calls.all { it.split(' ')[2].toInt() <= MAX_CHUNK_SIZE })
    }

    @Test fun inputStreamReadsInChunksUntilEmpty() {
        blobs.files[path] = ByteArray(20_000) { it.toByte() }
        val input = InputHandle(blobs, path)
        assertEquals(20_000, input.available())
        assertEquals(8192, input.read().size)
        assertEquals(11_808, input.available())
        assertEquals(10_000, input.read(10_000).size)
        assertEquals(1808, input.read(1_000_000).size)
        assertEquals(0, input.read().size)
        assertEquals(0, input.available())
        // A silly size is bounded, never zero or negative.
        blobs.files[path] = ByteArray(100)
        assertEquals(1, InputHandle(blobs, path).read(0).size)
        assertEquals(1, InputHandle(blobs, path).read(-5).size)
    }

    @Test fun outputStreamBuffersUntilFlushOrClose() {
        val out = OutputHandle(blobs, path, append = false)
        assertEquals(listOf("truncate 0"), blobs.calls)
        out.write("ab".toByteArray())
        out.write("cd".toByteArray())
        assertEquals(listOf("truncate 0"), blobs.calls)
        out.flush()
        assertEquals("abcd", String(blobs.files[path]!!))
        out.flush()
        out.close()
        assertEquals(listOf("truncate 0", "append 4"), blobs.calls)
    }

    @Test fun outputStreamFlushesWhenBufferFills() {
        val out = OutputHandle(blobs, path, append = false)
        out.write(ByteArray(MAX_CHUNK_SIZE - 1))
        assertEquals(0, blobs.files[path]!!.size)
        out.write(ByteArray(1))
        assertEquals(MAX_CHUNK_SIZE, blobs.files[path]!!.size)
    }

    @Test fun appendModeKeepsExistingContent() {
        blobs.files[path] = "old".toByteArray()
        val out = OutputHandle(blobs, path, append = true)
        out.write("new".toByteArray())
        out.close()
        assertEquals("oldnew", String(blobs.files[path]!!))
        val fresh = OutputHandle(blobs, path, append = false)
        fresh.close()
        assertEquals("", String(blobs.files[path]!!))
    }

    // ---- shell-backed blobs ----

    private class Ctx(val shell: FakeShell) : BridgeContext {
        override val bridgeAllowed = true
        override fun runRoot(command: String): ShellResult = kotlinx.coroutines.runBlocking { shell.run(command) }
    }

    @Test fun blobCommandsQuotePathsAndEncodeData() {
        assertEquals("[ -f '/a b/it'\\''s' ] || exit 2; tail -c +11 '/a b/it'\\''s' | head -c 5 | base64 -w0", BlobCommands.read("/a b/it's", 10, 5))
        assertEquals(
            "printf '%s' 'AQID' | base64 -d | dd of='/x' bs=1 seek=7 conv=notrunc 2>/dev/null",
            BlobCommands.write("/x", 7, byteArrayOf(1, 2, 3)),
        )
        assertEquals("printf '%s' 'AQ==' | base64 -d >> '/x'", BlobCommands.append("/x", byteArrayOf(1)))
        assertEquals("truncate -s 0 '/x'", BlobCommands.truncate("/x", 0))
        assertEquals("stat -c %s '/x'", BlobCommands.size("/x"))
        for (relative in listOf("x", "../x", "")) {
            assertThrows(IllegalArgumentException::class.java) { BlobCommands.read(relative, 0, 1) }
            assertThrows(IllegalArgumentException::class.java) { BlobCommands.append(relative, byteArrayOf(1)) }
        }
        assertThrows(IllegalArgumentException::class.java) { BlobCommands.read("/x\u0000", 0, 1) }
        assertThrows(IllegalArgumentException::class.java) { BlobCommands.read("/x", -1, 1) }
    }

    @Test fun shellBlobsDecodeReadsAndReportMissingFiles() {
        val shell = FakeShell()
        shell.reply(BlobCommands.read("/f", 0, 4), Base64.getEncoder().encodeToString(byteArrayOf(9, 8, 7, 6)))
        shell.reply(BlobCommands.read("/empty", 0, 4), "")
        shell.reply(BlobCommands.read("/gone", 0, 4), "", exitCode = 2)
        shell.reply(BlobCommands.read("/bad", 0, 4), "", exitCode = 1)
        val blobs = ShellBlobs(Ctx(shell))
        assertArrayEquals(byteArrayOf(9, 8, 7, 6), blobs.read("/f", 0, 4))
        assertArrayEquals(ByteArray(0), blobs.read("/empty", 0, 4))
        assertThrows(FileNotFoundException::class.java) { blobs.read("/gone", 0, 4) }
        assertThrows(IOException::class.java) { blobs.read("/bad", 0, 4) }
        assertEquals(4, shell.commands.size)
    }

    @Test fun shellBlobsSizeIsMinusOneWhenMissing() {
        val shell = FakeShell()
        shell.reply("stat -c %s '/f'", "123\n")
        val blobs = ShellBlobs(Ctx(shell))
        assertEquals(123L, blobs.size("/f"))
        assertEquals(-1L, blobs.size("/none"))
    }

    @Test fun shellBlobsFailuresBecomeIoErrors() {
        val shell = FakeShell()
        val blobs = ShellBlobs(Ctx(shell))
        assertThrows(IOException::class.java) { blobs.write("/f", 0, byteArrayOf(1)) }
        assertThrows(IOException::class.java) { blobs.append("/f", byteArrayOf(1)) }
        assertThrows(IOException::class.java) { blobs.truncate("/f", 0) }
        blobs.write("/f", 0, ByteArray(0))
        assertEquals(3, shell.commands.size)
    }
}
