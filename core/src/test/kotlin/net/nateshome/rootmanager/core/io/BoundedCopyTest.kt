package net.nateshome.rootmanager.core.io

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BoundedCopyTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A provider that never ends. */
    private class Endless : InputStream() {
        var served = 0L
        override fun read(): Int { served++; return 7 }
        override fun read(b: ByteArray, off: Int, len: Int): Int { served += len; return len }
    }

    @Test fun anEndlessSourceStopsAtTheCapInsteadOfFillingMemory() {
        val src = Endless()
        assertThrows(TooLargeException::class.java) { src.readBytesLimited(PickLimits.BACKUP) }
        assertTrue(src.served < PickLimits.BACKUP + 200 * 1024)
    }

    @Test fun aFileExactlyAtTheCapIsKept() {
        val dest = File(tmp.root, "ok.bin")
        assertEquals(1000L, ByteArrayInputStream(ByteArray(1000)).copyToFileLimited(dest, 1000))
        assertEquals(1000L, dest.length())
    }

    @Test fun anOversizedFileLeavesNoPartialCopy() {
        val dest = File(tmp.root, "big.bin")
        val e = assertThrows(TooLargeException::class.java) { ByteArrayInputStream(ByteArray(1001)).copyToFileLimited(dest, 1000) }
        assertFalse(dest.exists())
        assertTrue(e.message!!.contains("too large"))
    }

    @Test fun aReadFailureAlsoDeletesThePartialFile() {
        val dest = File(tmp.root, "broken.bin")
        val broken = object : InputStream() {
            var first = true
            override fun read(): Int = 1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (first) { first = false; return 10 }
                throw java.io.IOException("provider died")
            }
        }
        assertThrows(java.io.IOException::class.java) { broken.copyToFileLimited(dest, 1000) }
        assertFalse(dest.exists())
    }
}
