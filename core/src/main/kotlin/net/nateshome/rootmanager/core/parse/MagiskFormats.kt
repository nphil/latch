package net.nateshome.rootmanager.core.parse

import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.LogLevel
import net.nateshome.rootmanager.core.engine.LogLine
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.RefusedAttempt
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Parsers for the text Magisk prints, kept here so the adapter and the tests share one reading.
 * Lines starting with `#` are comments (fixtures use them) and are skipped everywhere.
 */
object SqliteRows {
    /** `magisk --sqlite` rows: `col=val|col=val` per line. */
    fun parse(text: String): List<Map<String, String>> = text.lineSequence()
        .map { it.trimEnd('\r') }
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line ->
            val row = LinkedHashMap<String, String>()
            for (cell in line.split('|')) {
                val eq = cell.indexOf('=')
                if (eq > 0) row[cell.substring(0, eq)] = cell.substring(eq + 1)
            }
            row
        }
        .filter { it.isNotEmpty() }
        .toList()
}

object MagiskFormats {
    /** `pm list packages -U` lines (`package:<name> uid:<n>`) to uid -> sorted package names. */
    fun packagesByUid(text: String): Map<Int, List<String>> {
        val out = HashMap<Int, MutableList<String>>()
        for (line in text.lineSequence()) {
            val m = packageLine.matchEntire(line.trim()) ?: continue
            out.getOrPut(m.groupValues[2].toInt()) { mutableListOf() } += m.groupValues[1]
        }
        return out.mapValues { it.value.sorted() }
    }

    /** Policy rows to grants; rows without a uid are dropped. Packages come from [packages]. */
    fun grants(rows: List<Map<String, String>>, packages: Map<Int, List<String>> = emptyMap()): List<Grant> =
        rows.mapNotNull { row ->
            val uid = row["uid"]?.toIntOrNull() ?: return@mapNotNull null
            Grant(
                uid = uid,
                packages = packages[uid].orEmpty(),
                policy = Policy.fromRaw(row["policy"]?.toIntOrNull() ?: Policy.QUERY.raw),
                until = row["until"]?.toLongOrNull() ?: 0,
                logging = row["logging"] != "0",
                notify = row["notification"] != "0",
            )
        }

    /** Settings rows (`key=..|value=..`) to key -> int; non-numeric values are dropped. */
    fun settings(rows: List<Map<String, String>>): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for (row in rows) {
            val key = row["key"] ?: continue
            val value = row["value"]?.toIntOrNull() ?: continue
            out[key] = value
        }
        return out
    }

    /** `magisk --denylist ls`: `package|process` per line. */
    fun denyList(text: String): List<DenyEntry> = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) DenyEntry(parts[0], parts[1]) else null
        }
        .toList()

    /** `magisk --denylist status` output; null when the text says neither. */
    fun denylistEnforced(text: String): Boolean? = when {
        text.contains("not enforced", ignoreCase = true) -> false
        text.contains("enforced", ignoreCase = true) -> true
        else -> null
    }

    /** `magisk -v` output (`31.1:MAGISK:R`) to the version (`31.1`). */
    fun versionName(text: String): String = text.trim().substringBefore(':')

    // Magisk log: "MM-DD HH:MM:SS.mmm  PID  TID L : message" (logcat adds a tag before the colon).
    private val logLine = Regex("""(\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d{3})\s+(\d+)\s+(\d+)\s+([VDIWEF])\s+(?:[^:\s]*\s*:\s?)?(.*)""")
    private val packageLine = Regex("""package:(\S+)\s+uid:(\d+)""")
    private val refusedMessage = Regex("""su: request rejected \((\d+)\)""")

    /** Parses a log dump; lines that do not start a record continue the previous one. */
    fun logLines(text: String): List<LogLine> {
        val out = ArrayList<LogLine>()
        for (raw in text.lineSequence()) {
            val line = raw.trimEnd('\r')
            if (line.isBlank()) continue
            val m = logLine.matchEntire(line)
            if (m != null) {
                out += LogLine(
                    timestamp = m.groupValues[1].replace(Regex("\\s+"), " "),
                    pid = m.groupValues[2].toInt(),
                    tid = m.groupValues[3].toInt(),
                    level = LogLevel.fromLetter(m.groupValues[4][0]),
                    message = m.groupValues[5],
                )
            } else if (out.isNotEmpty()) {
                val last = out.last()
                out[out.lastIndex] = last.copy(message = last.message + "\n" + line)
            }
        }
        return out
    }

    /**
     * The uid in a `su: request rejected (<uid>)` line, else null. The log has no year,
     * so [year] and [zone] place the timestamp.
     */
    fun refusedAttempt(line: String, year: Int, zone: ZoneId = ZoneId.systemDefault()): RefusedAttempt? {
        val parsed = logLines(line).singleOrNull() ?: return null
        val uid = refusedMessage.find(parsed.message)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return RefusedAttempt(uid, timestampMillis(parsed.timestamp, year, zone) ?: return null)
    }

    /** `MM-DD HH:MM:SS.mmm` to epoch millis, or null when it is not a real date. */
    fun timestampMillis(timestamp: String, year: Int, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val m = timestampRegex.matchEntire(timestamp) ?: return null
        val (mo, d, h, mi, s, ms) = m.destructured
        return try {
            LocalDateTime.of(year, mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), s.toInt(), ms.toInt() * 1_000_000)
                .atZone(zone).toInstant().toEpochMilli()
        } catch (_: java.time.DateTimeException) {
            null
        }
    }

    private val timestampRegex = Regex("""(\d{2})-(\d{2}) (\d{2}):(\d{2}):(\d{2})\.(\d{3})""")
}
