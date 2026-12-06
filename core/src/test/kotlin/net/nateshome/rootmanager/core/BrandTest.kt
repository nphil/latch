package net.nateshome.rootmanager.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Properties

class BrandTest {
    @Test fun brandMatchesBrandProperties() {
        // Unit tests run with the module directory as cwd.
        val p = Properties().apply { File("../brand/brand.properties").inputStream().use { load(it) } }
        assertEquals(p.getProperty("name"), Brand.name)
        assertEquals(p.getProperty("slug"), Brand.slug)
        assertEquals(p.getProperty("tagline"), Brand.tagline)
        assertEquals(p.getProperty("repo"), Brand.repo)
        assertEquals("https://github.com/${p.getProperty("repo")}", Brand.repoUrl)
        assertEquals(Brand.parseColor(p.getProperty("seedColor")), Brand.seedColor)
    }

    @Test fun seedColorIsOpaqueArgb() {
        assertEquals(0xFF3D6A8A.toInt(), Brand.parseColor("#3D6A8A"))
        assertEquals(0xFF00FF7F.toInt(), Brand.parseColor("00ff7f"))
        assertTrue(Brand.parseColor("#000000") < 0)
    }

    @Test fun badColorIsRejected() {
        for (bad in listOf("", "#12345", "#GGGGGG", "#1234567", "red")) {
            assertThrows(IllegalArgumentException::class.java) { Brand.parseColor(bad) }
        }
    }
}
