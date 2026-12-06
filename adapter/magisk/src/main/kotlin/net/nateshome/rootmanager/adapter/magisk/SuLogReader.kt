package net.nateshome.rootmanager.adapter.magisk

import android.database.sqlite.SQLiteDatabase
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.SuAction
import net.nateshome.rootmanager.core.engine.SuLogEntry
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell
import java.io.File
import java.util.Base64

/**
 * Reads the history the official Magisk app records in its private `sulogs.db` (table `logs`).
 *
 * Why this way: the tablet has no `sqlite3` binary, our app cannot open another app's private files,
 * and opening the live database through root could write to it (WAL recovery, locks). So one root
 * shell command prints the database together with its `-wal` and `-shm` files (a write-ahead log
 * holds the newest rows) as base64, bounded by [MAX_FILE_BYTES]. We decode them into a fresh
 * app-private folder, open that copy read-only with Android's own SQLite, and delete the folder.
 * Nothing is ever written to the original, no file ownership or SELinux label has to be fixed, and
 * the root shell stays a plain text pipe. The three files are read one after another, so a row
 * written in between can be missed; the next refresh sees it.
 *
 * The command text of a request can hold credentials, so only a short redacted preview is kept in
 * memory ([preview]); it is never stored, exported or put in a notification.
 */
internal class SuLogReader(private val shell: RootShell, private val workDir: File) {

    suspend fun read(): Outcome<List<SuLogEntry>> {
        val r = shell.run(COPY_COMMAND)
        if (r.exitCode == EXIT_NO_LOG) return Outcome.err(OpError.Unavailable("Recorder"))
        if (!r.isSuccess) return unreadable()
        val files = decode(r.stdout) ?: return unreadable()
        if (SUFFIXES.first() !in files) return unreadable()
        val dir = File(workDir, "sulog-${System.nanoTime()}")
        return try {
            check(dir.mkdirs())
            for ((suffix, bytes) in files) File(dir, DB_NAME + suffix).writeBytes(bytes)
            Outcome.ok(query(File(dir, DB_NAME)))
        } catch (_: Exception) {
            unreadable()
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun unreadable() = Outcome.Err(OpError.CommandFailed(1, "History could not be read"))

    private fun query(db: File): List<SuLogEntry> {
        val out = ArrayList<SuLogEntry>()
        SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
            d.rawQuery(
                "SELECT time,fromUid,fromPid,toUid,action,packageName,appName,context,gids," +
                    "substr(command,1,$COMMAND_READ_CHARS) FROM logs ORDER BY time DESC, id DESC LIMIT $MAX_ROWS",
                null,
            ).use { c ->
                while (c.moveToNext()) {
                    out += SuLogEntry(
                        timeMillis = c.getLong(0),
                        fromUid = c.getInt(1),
                        fromPid = c.getInt(2),
                        toUid = c.getInt(3),
                        action = when (c.getInt(4)) {
                            1 -> SuAction.DENY
                            2 -> SuAction.ALLOW
                            3 -> SuAction.RESTRICT
                            else -> SuAction.ASK
                        },
                        packageName = c.getString(5).orEmpty(),
                        appName = c.getString(6).orEmpty(),
                        command = preview(c.getString(9).orEmpty()),
                        seContext = c.getString(7).orEmpty(),
                        gids = c.getString(8).orEmpty(),
                    )
                }
            }
        }
        return out
    }

    /** Splits the marker-separated base64 output into file bytes keyed by suffix ("", "-wal", "-shm"). */
    private fun decode(lines: List<String>): Map<String, ByteArray>? {
        val parts = LinkedHashMap<String, StringBuilder>()
        var cur: StringBuilder? = null
        for (l in lines) {
            if (l.startsWith("#")) {
                val suffix = l.substring(1)
                if (suffix !in SUFFIXES) return null
                cur = StringBuilder().also { parts[suffix] = it }
            } else if (l.isNotBlank()) {
                (cur ?: return null).append(l.trim())
            }
        }
        return try {
            parts.mapValues { Base64.getMimeDecoder().decode(it.value.toString()) }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    companion object {
        const val MAX_ROWS = 500
        private const val COMMAND_READ_CHARS = 400
        private const val PREVIEW_CHARS = 80
        private const val MAX_FILE_BYTES = 16L * 1024 * 1024
        const val EXIT_NO_LOG = 66
        const val DB_NAME = "sulogs.db"
        private const val DB_PATH = "/data/user_de/0/com.topjohnwu.magisk/databases/$DB_NAME"
        private val SUFFIXES = listOf("", "-wal", "-shm")

        /**
         * One quoted-path command: prints `#<suffix>` then the file as base64, for each file present.
         * It runs in init's mount namespace (`nsenter -t 1 -m`): Android's app data isolation hides
         * other apps' `/data/user_de` folders from a root shell started inside an app's namespace.
         */
        val COPY_COMMAND: String = run {
            val f = Quote.arg(DB_PATH)
            val body = "f=$f; [ -f \"\$f\" ] || exit $EXIT_NO_LOG; " +
                "for s in '' -wal -shm; do p=\"\$f\$s\"; [ -f \"\$p\" ] || continue; " +
                "[ \"\$(stat -c %s \"\$p\")\" -le $MAX_FILE_BYTES ] || exit 67; " +
                "echo \"#\$s\"; base64 \"\$p\" || exit 68; done"
            "nsenter -t 1 -m -- sh -c " + Quote.arg(body)
        }

        private val SECRET_KEY = Regex("(?i)(pass|pwd|token|secret|key|auth|cookie|cred|bearer)")
        private val SECRET_FLAG = Regex("(?i)^--?(p|pw|pass\\w*|pwd|token|secret|key|auth\\w*|cookie|bearer)$")

        /**
         * A one-line, shortened command with secret-looking values hidden: `key=value` where the key
         * names a secret, the word after a flag like `--password`, and the word after `Bearer`.
         */
        fun preview(command: String): String {
            val words = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val out = ArrayList<String>(words.size)
            var hideNext = false
            for (w in words) {
                val eq = w.indexOf('=')
                out += when {
                    hideNext -> "***"
                    eq > 0 && SECRET_KEY.containsMatchIn(w.substring(0, eq)) -> w.substring(0, eq + 1) + "***"
                    else -> w
                }
                hideNext = !hideNext && (SECRET_FLAG.matches(w) || w.equals("Bearer", ignoreCase = true))
            }
            val text = out.joinToString(" ")
            return if (text.length > PREVIEW_CHARS) text.take(PREVIEW_CHARS) + "…" else text
        }
    }
}
