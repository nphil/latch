package net.nateshome.rootmanager.core.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AuditLogTest {
    private val dir: File = Files.createTempDirectory("audit").toFile()
    private val file = File(dir, "sub/audit.jsonl")

    @After fun cleanup() {
        dir.deleteRecursively()
    }

    private fun entry(i: Int) = AuditEntry(i.toLong(), "root", "grant.allow", "uid:$i")

    @Test fun appendsAndReadsInOrder() = runBlocking {
        val log = AuditLog(file, cap = 10)
        for (i in 1..3) log.append(entry(i))
        assertEquals(listOf(1L, 2L, 3L), log.entries().map { it.timeMillis })
        assertEquals(AuditEntry(1, "root", "grant.allow", "uid:1"), log.entries().first())
    }

    @Test fun neverReturnsMoreThanCapAndKeepsNewest() = runBlocking {
        val log = AuditLog(file, cap = 1000)
        for (i in 1..2500) log.append(entry(i))
        val e = log.entries()
        assertEquals(1000, e.size)
        assertEquals(1501L, e.first().timeMillis)
        assertEquals(2500L, e.last().timeMillis)
    }

    @Test fun fileStaysBounded() = runBlocking {
        val log = AuditLog(file, cap = 50)
        for (i in 1..1000) log.append(entry(i))
        assertTrue(file.readLines().size < 100)
    }

    @Test fun survivesReopenAndContinuesCounting() = runBlocking {
        AuditLog(file, cap = 5).also { l -> for (i in 1..7) l.append(entry(i)) }
        val reopened = AuditLog(file, cap = 5)
        for (i in 8..12) reopened.append(entry(i))
        assertEquals((8L..12L).toList(), reopened.entries().map { it.timeMillis })
        assertTrue(file.readLines().size < 10)
    }

    @Test fun corruptLinesAreSkipped() = runBlocking {
        file.parentFile.mkdirs()
        file.writeText("not json\n")
        val log = AuditLog(file, cap = 10)
        log.append(entry(1))
        assertEquals(listOf(1L), log.entries().map { it.timeMillis })
    }

    @Test fun textWithNewlinesAndQuotesRoundTrips() = runBlocking {
        val log = AuditLog(file, cap = 10)
        val e = AuditEntry(1, "modules", "action", "a\"b", "line1\nline2", ok = false)
        log.append(e)
        assertEquals(listOf(e), log.entries())
    }

    @Test fun missingFileIsEmpty() = runBlocking {
        assertTrue(AuditLog(File(dir, "none.jsonl")).entries().isEmpty())
    }
}
