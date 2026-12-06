/*
 * Byte-level root file access behind `ksu.io()`.
 *
 * The KernelSU manager uses libsu's SuFile streams here (https://github.com/tiann/KernelSU,
 * manager/.../webui/file/, Copyright (C) KernelSU contributors, GPL-3.0). this app sends every root
 * command through [RootShell], so the same operations are built from small shell commands.
 */
package net.nateshome.rootmanager.feature.webui

import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.ShellResult
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Base64

/** What the bridge objects need from the page session: the gate and a blocking root command. */
interface BridgeContext {
    /** False once the page left the module's origin; every bridge call then does nothing. */
    val bridgeAllowed: Boolean

    /** Runs [command] as root and waits (bridge calls arrive on a background thread). */
    fun runRoot(command: String): ShellResult
}

/** Reads and writes ranges of files as root. All failures are [IOException]. */
interface RootBlobs {
    /** Up to [length] bytes at [offset]; empty at or past the end. */
    fun read(path: String, offset: Long, length: Int): ByteArray

    /** Overwrites bytes at [offset] without truncating; creates the file when missing. */
    fun write(path: String, offset: Long, data: ByteArray)
    fun append(path: String, data: ByteArray)

    /** Sets the length (zero-filled when growing); creates the file when missing. */
    fun truncate(path: String, length: Long)

    /** Creates an empty file unless something is there. */
    fun create(path: String)

    /** Size in bytes; -1 when missing. */
    fun size(path: String): Long
}

object BlobCommands {
    fun read(path: String, offset: Long, length: Int): String {
        require(offset >= 0 && length >= 0) { "Negative range" }
        val p = Quote.arg(requireAbsolute(path))
        return "[ -f $p ] || exit 2; tail -c +${offset + 1} $p | head -c $length | base64 -w0"
    }

    fun write(path: String, offset: Long, data: ByteArray): String {
        require(offset >= 0) { "Negative offset" }
        val p = Quote.arg(requireAbsolute(path))
        return "printf '%s' ${b64(data)} | base64 -d | dd of=$p bs=1 seek=$offset conv=notrunc 2>/dev/null"
    }

    fun append(path: String, data: ByteArray): String =
        "printf '%s' ${b64(data)} | base64 -d >> ${Quote.arg(requireAbsolute(path))}"

    fun truncate(path: String, length: Long): String {
        require(length >= 0) { "Negative length" }
        return "truncate -s $length ${Quote.arg(requireAbsolute(path))}"
    }

    fun create(path: String): String = "p=${Quote.arg(requireAbsolute(path))}; [ -e \"\$p\" ] || : > \"\$p\""

    fun size(path: String): String = "stat -c %s ${Quote.arg(requireAbsolute(path))}"

    // Base64 has no characters that need quoting; the value is still passed through Quote.arg.
    private fun b64(data: ByteArray) = Quote.arg(Base64.getEncoder().encodeToString(data))

    fun requireAbsolute(path: String): String {
        require(path.startsWith("/")) { "Path must be absolute" }
        require('\u0000' !in path) { "Path contains NUL" }
        return path
    }
}

class ShellBlobs(private val context: BridgeContext) : RootBlobs {
    override fun read(path: String, offset: Long, length: Int): ByteArray {
        if (length == 0) return ByteArray(0)
        val r = run(BlobCommands.read(path, offset, length))
        if (r.exitCode == 2) throw FileNotFoundException(path)
        if (!r.isSuccess) throw IOException("read failed")
        val text = r.stdout.joinToString("").trim()
        return if (text.isEmpty()) ByteArray(0) else Base64.getDecoder().decode(text)
    }

    override fun write(path: String, offset: Long, data: ByteArray) {
        if (data.isEmpty()) return
        ensure(run(BlobCommands.write(path, offset, data)), "write")
    }

    override fun append(path: String, data: ByteArray) {
        if (data.isEmpty()) return
        ensure(run(BlobCommands.append(path, data)), "append")
    }

    override fun truncate(path: String, length: Long) = ensure(run(BlobCommands.truncate(path, length)), "truncate")

    override fun create(path: String) = ensure(run(BlobCommands.create(path)), "create")

    override fun size(path: String): Long {
        val r = run(BlobCommands.size(path))
        return if (r.isSuccess) r.out.trim().toLongOrNull() ?: -1 else -1
    }

    private fun run(command: String): ShellResult = context.runRoot(command)

    private fun ensure(r: ShellResult, what: String) {
        if (!r.isSuccess) throw IOException("$what failed")
    }
}
