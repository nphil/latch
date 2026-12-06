package net.nateshome.rootmanager.core.registry

import kotlinx.serialization.SerializationException
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeFramework
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineCatalogTest {
    private val catalog = EngineCatalog.bundled()

    @Test fun bundledCatalogHasMagiskAndVector() {
        val magisk = catalog.entry("magisk")!!
        assertEquals(PluginKind.ENGINE, magisk.kind)
        assertEquals("topjohnwu/Magisk", magisk.repo)
        assertEquals("Magisk-v*.apk", magisk.assetPattern)
        assertEquals(VersionRange("31.1", "31.1"), magisk.tested)
        val vector = catalog.entry("vector")!!
        assertEquals(PluginKind.FRAMEWORK, vector.kind)
        assertEquals("JingMatrix/Vector", vector.repo)
        assertEquals("*.zip", vector.assetPattern)
        assertEquals(VersionRange("2.2", "2.2"), vector.tested)
        assertNull(catalog.entry("apatch"))
    }

    @Test fun assetPatternsMatchWholeNames() {
        val magisk = catalog.entry("magisk")!!
        assertTrue(magisk.matchesAsset("Magisk-v31.1.apk"))
        assertFalse(magisk.matchesAsset("Magisk-v31.1.apk.sha256"))
        assertFalse(magisk.matchesAsset("app-release.apk"))
        assertFalse(magisk.matchesAsset("xMagisk-v31.1.apk"))
        assertTrue(catalog.entry("vector")!!.matchesAsset("Vector-v2.2-3080-release.zip"))
        assertFalse(catalog.entry("vector")!!.matchesAsset("Vector-v2.2.zip.sig"))
    }

    @Test fun globTreatsRegexCharsLiterally() {
        assertTrue(Versions.globMatches("a.b+(c)*.zip", "a.b+(c)xyz.zip"))
        assertFalse(Versions.globMatches("a.b.zip", "aXb.zip"))
        assertTrue(Versions.globMatches("f?.zip", "f1.zip"))
    }

    @Test fun versionComparison() {
        assertTrue(Versions.compare("31.1", "31.0") > 0)
        assertEquals(0, Versions.compare("v2.2", "2.2.0"))
        assertTrue(Versions.compare("2.10", "2.9") > 0)
        assertEquals(0, Versions.compare("2.2-beta", "2.2"))
        assertTrue("31.1" in VersionRange("31.0", "31.2"))
        assertFalse("31.3" in VersionRange("31.0", "31.2"))
    }

    @Test fun parserRejectsBadInput() {
        assertThrows(SerializationException::class.java) { EngineCatalog.parse("{") }
        assertThrows(SerializationException::class.java) { EngineCatalog.parse("""{"schema":2,"plugins":[]}""") }
        val dup = """{"schema":1,"plugins":[
            {"id":"a","kind":"engine","name":"A","repo":"o/a","releasesUrl":"u","assetPattern":"*","tested":{"min":"1","max":"1"}},
            {"id":"a","kind":"engine","name":"A","repo":"o/a","releasesUrl":"u","assetPattern":"*","tested":{"min":"1","max":"1"}}]}"""
        assertThrows(SerializationException::class.java) { EngineCatalog.parse(dup) }
    }

    @Test fun unknownKeysAreIgnoredAndSignerIsOptional() {
        val c = EngineCatalog.parse(
            """{"schema":1,"future":true,"plugins":[{"id":"a","kind":"engine","name":"A","repo":"o/a","releasesUrl":"u","assetPattern":"*","tested":{"min":"1","max":"2"},"signerSha256":"ab12","extra":1}]}""",
        )
        assertEquals("ab12", c.entry("a")!!.signerSha256)
        assertNull(catalog.entry("vector")!!.signerSha256)
        assertNotNull(catalog.entry("magisk")!!.signerSha256)
    }

    @Test fun registryOnlyAcceptsAdaptersListedInCatalog() {
        val registry = PluginRegistry(catalog)
        registry.register(FakeEngine())
        registry.register(FakeFramework())
        assertEquals(listOf("magisk"), registry.engines.map { it.id })
        assertEquals(listOf("vector"), registry.frameworks.map { it.id })
        assertNotNull(registry.engine("magisk"))
        assertNull(registry.engine("vector"))
        assertThrows(IllegalArgumentException::class.java) { registry.register(FakeEngine()) }
        val onlyVector = PluginRegistry(EngineCatalog(1, listOf(catalog.entry("vector")!!)))
        assertThrows(IllegalArgumentException::class.java) { onlyVector.register(FakeEngine()) }
    }
}
