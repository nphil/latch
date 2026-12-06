package net.nateshome.rootmanager.feature.webui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebrootConfigTest {
    @Test fun defaults() {
        val c = WebrootConfig.parse(null)
        assertFalse(c.historyFallback)
        assertEquals("index.html", c.historyFallbackFile)
        assertTrue(c.autoAddInsets)
        assertFalse(c.caching)
        assertNull(c.title)
    }

    @Test fun garbageFallsBackToDefaults() {
        for (text in listOf("", "{", "[]", "not json", "\"x\"")) {
            val c = WebrootConfig.parse(text)
            assertTrue(text, c.autoAddInsets)
            assertFalse(text, c.historyFallback)
        }
    }

    @Test fun wrongTypesAreIgnored() {
        val c = WebrootConfig.parse("""{"historyFallback":"yes","autoAddInsets":1,"cachingMaxAge":-5,"title":7}""")
        assertFalse(c.historyFallback)
        assertTrue(c.autoAddInsets)
        assertEquals(86_400, c.cachingMaxAge)
        assertNull(c.title)
    }

    @Test fun overridesWinKeyByKey() {
        val c = WebrootConfig.parse("""{"title":"Base","autoAddInsets":false,"caching":true}""", """{"title":"Mine"}""")
        assertEquals("Mine", c.title)
        assertFalse(c.autoAddInsets)
        assertTrue(c.caching)
    }

    @Test fun responseHeadersMatchExactNameThenGlob() {
        val c = WebrootConfig.parse(
            """{"responseHeaders":{"*.js":{"X-A":"glob"},"app.js":{"X-A":"exact","X-Origin":"{domain}"},"**/*.png":{"X-P":"png"}}}""",
        )
        assertEquals(mapOf("X-A" to "exact", "X-Origin" to "https://mui.kernelsu.org"), c.headersFor("app.js", false))
        assertEquals(mapOf("X-A" to "glob"), c.headersFor("other.js", false))
        assertEquals(emptyMap<String, String>(), c.headersFor("style.css", false))
    }

    @Test fun headerValuesCannotSplitTheResponse() {
        val c = WebrootConfig.parse("""{"responseHeaders":{"a.txt":{"X-Ok":"v","X-Bad":"v\r\nSet-Cookie: x=1","X-Name\nBad":"v"}}}""")
        assertEquals(mapOf("X-Ok" to "v"), c.headersFor("a.txt", false))
    }

    @Test fun htmlGetsFrameLimitUnlessModuleSetsItsOwnPolicy() {
        assertEquals(WebrootConfig.FRAME_POLICY, WebrootConfig.parse(null).headersFor("index.html", true)["Content-Security-Policy"])
        assertNull(WebrootConfig.parse(null).headersFor("app.js", false)["Content-Security-Policy"])

        val own = WebrootConfig.parse("""{"responseHeaders":{"index.html":{"Content-Security-Policy":"default-src 'self'"}}}""")
        assertEquals("default-src 'self'", own.headersFor("index.html", true)["Content-Security-Policy"])

        val removed = WebrootConfig.parse("""{"responseHeaders":{"index.html":{"Content-Security-Policy":""}}}""")
        assertNull(removed.headersFor("index.html", true)["Content-Security-Policy"])
    }

    @Test fun legacyPolicyKeepsTheFrameLimitAndStarDisablesIt() {
        val legacy = WebrootConfig.parse("""{"contentSecurityPolicy":"script-src 'self' {domain}"}""")
        val csp = legacy.headersFor("index.html", true)["Content-Security-Policy"]!!
        assertTrue(csp.startsWith("script-src 'self' https://mui.kernelsu.org"))
        assertTrue(csp.contains(WebrootConfig.FRAME_POLICY))
        assertEquals("default-src 'none'", WebrootConfig.withFrameLimit("default-src 'none'"))
        assertNull(WebrootConfig.parse("""{"contentSecurityPolicy":"*"}""").headersFor("index.html", true)["Content-Security-Policy"])
    }

    @Test fun cachingOnlyForStaticAssets() {
        val c = WebrootConfig.parse("""{"caching":true}""")
        assertEquals("public, max-age=86400", c.headersFor("a.css", false)["Cache-Control"])
        assertNull(c.headersFor("data.json", false)["Cache-Control"])
        assertNull(c.headersFor("index.html", true)["Cache-Control"])
    }

    @Test fun globs() {
        fun m(glob: String, name: String) = WebrootConfig.globToRegex(glob).matches(name)
        assertTrue(m("*.js", "a.js"))
        assertFalse(m("*.js", "a/b.js"))
        assertFalse(m("*.js", "ajs"))
        assertTrue(m("**/*.js", "a/b/c.js"))
        assertTrue(m("a?.txt", "ab.txt"))
        assertFalse(m("a?.txt", "a/.txt"))
        assertTrue(m("*.{png,jpg}", "x.jpg"))
        assertFalse(m("*.{png,jpg}", "x.gif"))
        assertTrue(m("a+b(1).txt", "a+b(1).txt"))
        assertFalse(m("a.b", "axb"))
    }
}
