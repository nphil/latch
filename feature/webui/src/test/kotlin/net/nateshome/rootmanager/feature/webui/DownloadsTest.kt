package net.nateshome.rootmanager.feature.webui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

class DownloadsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun b64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

    @Test fun fileNamesCannotEscapeTheDownloadsFolder() {
        assertEquals("a.txt", DownloadNames.sanitize("a.txt"))
        assertEquals("passwd", DownloadNames.sanitize("../../etc/passwd"))
        assertEquals("evil.sh", DownloadNames.sanitize("C:\\x\\evil.sh"))
        assertEquals("a b.txt", DownloadNames.sanitize("  a b.txt "))
        for (bad in listOf(null, "", "  ", ".", "..", "dir/", "a/..", "\u0000", "\n")) assertEquals("download.bin", DownloadNames.sanitize(bad))
        assertEquals("ab.txt", DownloadNames.sanitize("a\u0000b.txt"))
        assertEquals(200, DownloadNames.sanitize("x".repeat(500)).length)
    }

    @Test fun mimeTypeFallsBackToTheExtension() {
        assertEquals("image/png", DownloadNames.mimeFor("a.png", null))
        assertEquals("application/x-custom", DownloadNames.mimeFor("a.png", "application/x-custom"))
        assertEquals("image/png", DownloadNames.mimeFor("a.png", "garbage"))
        assertEquals("application/octet-stream", DownloadNames.mimeFor("a.zzz", ""))
    }

    @Test fun chunksAreAssembledInOrder() {
        val spool = ChunkedDownloads(tmp.root)
        val id = spool.start("../out.txt", "text/plain")!!
        assertTrue(spool.write(id, b64("hello ")))
        assertTrue(spool.write(id, b64("world")))
        val done = spool.finish(id)!!
        assertEquals("out.txt", done.fileName)
        assertEquals("hello world", done.file.readText())
        assertNull(spool.finish(id))
        assertFalse(spool.write(id, b64("late")))
    }

    @Test fun sizeAndCountLimitsApply() {
        val small = ChunkedDownloads(tmp.root, maxBytes = 5, maxOpen = 2)
        val a = small.start("a", null)!!
        assertFalse(small.write(a, b64("123456")))
        assertFalse(small.write(a, b64("1")))
        val b = small.start("b", null)!!
        val c = small.start("c", null)!!
        assertNull(small.start("d", null))
        small.cancel(b)
        assertTrue(small.start("e", null) != null)
        small.cancelAll()
        assertEquals(0, tmp.root.listFiles()!!.size)
        assertNull(small.finish(c))
    }

    @Test fun invalidBase64CancelsTheDownload() {
        val spool = ChunkedDownloads(tmp.root)
        val id = spool.start("a", null)!!
        assertFalse(spool.write(id, "***"))
        assertNull(spool.finish(id))
        assertEquals(0, tmp.root.listFiles()!!.size)
    }
}
