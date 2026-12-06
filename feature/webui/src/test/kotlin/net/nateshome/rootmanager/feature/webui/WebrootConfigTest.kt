package net.nateshome.rootmanager.feature.webui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebrootConfigTest {
    private val o = ModuleOrigin.of("demo")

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
        assertEquals(mapOf("X-A" to "exact", "X-Origin" to o.origin), c.headersFor("app.js", false, o))
        assertEquals(mapOf("X-A" to "glob"), c.headersFor("other.js", false, o))
        assertEquals(emptyMap<String, String>(), c.headersFor("style.css", false, o))
    }

    @Test fun headerValuesCannotSplitTheResponse() {
        val c = WebrootConfig.parse("""{"responseHeaders":{"a.txt":{"X-Ok":"v","X-Bad":"v\r\nSet-Cookie: x=1","X-Name\nBad":"v"}}}""")
        assertEquals(mapOf("X-Ok" to "v"), c.headersFor("a.txt", false, o))
    }

    @Test fun documentsAlwaysGetTheHostPolicy() {
        val csp = WebrootConfig.parse(null).headersFor("index.html", true, o)["Content-Security-Policy"]
        assertEquals(HostPolicy.CSP, csp)
        assertNull(WebrootConfig.parse(null).headersFor("app.js", false, o)["Content-Security-Policy"])
    }

    @Test fun hostPolicyKeepsRemoteScriptAndOtherFramesOut() {
        val directives = HostPolicy.CSP.split(";").map { it.trim() }.associate { it.substringBefore(' ') to it.substringAfter(' ').split(' ') }
        assertEquals(listOf("'self'", "'unsafe-inline'"), directives["script-src"])
        assertEquals(listOf("'self'"), directives["frame-src"])
        assertEquals(listOf("'self'"), directives["worker-src"])
        assertEquals(listOf("'self'"), directives["default-src"])
        assertEquals(listOf("'none'"), directives["object-src"])
        assertEquals(listOf("'self'"), directives["base-uri"])
        assertFalse(HostPolicy.CSP.contains("unsafe-eval"))
        assertFalse(directives["script-src"]!!.any { it.startsWith("http") || it.endsWith(":") || it == "*" })
    }

    @Test fun moduleCannotRelaxThePolicyOnlyAddToIt() {
        for (relaxed in listOf("script-src *", "default-src * 'unsafe-eval'", "frame-src data: https:", "", "*")) {
            val json = JsonObject(mapOf("responseHeaders" to JsonObject(mapOf("index.html" to JsonObject(mapOf("Content-Security-Policy" to JsonPrimitive(relaxed)))))))
            val csp = WebrootConfig.parse(json.toString()).headersFor("index.html", true, o)["Content-Security-Policy"]!!
            assertTrue("host policy first for '$relaxed': $csp", csp.startsWith(HostPolicy.CSP))
            // The extra policy is a second, comma-separated policy, so browsers enforce both.
            assertEquals(if (relaxed.isEmpty() || relaxed == "*") HostPolicy.CSP else "${HostPolicy.CSP}, $relaxed", csp)
        }
        val legacy = WebrootConfig.parse("""{"contentSecurityPolicy":"script-src 'self' {domain}"}""").headersFor("index.html", true, o)["Content-Security-Policy"]!!
        assertEquals("${HostPolicy.CSP}, script-src 'self' ${o.origin}", legacy)
        assertEquals(HostPolicy.CSP, WebrootConfig.parse("""{"contentSecurityPolicy":"*"}""").headersFor("index.html", true, o)["Content-Security-Policy"])
        // Report-only copies and lower-case spellings cannot sneak a different policy in either.
        val lower = WebrootConfig.parse("""{"responseHeaders":{"index.html":{"content-security-policy":"img-src *"}}}""").headersFor("index.html", true, o)
        assertEquals(listOf("Content-Security-Policy"), lower.keys.toList())
    }

    @Test fun scriptCapableDocumentsOtherThanHtmlAreCovered() {
        for (mime in listOf("text/html", "text/html; charset=utf-8", "image/svg+xml", "application/xhtml+xml", "text/xml", "application/xml")) {
            assertTrue(mime, HostPolicy.isDocumentLike(mime))
        }
        for (mime in listOf("text/css", "application/javascript", "image/png", "application/json", "text/plain")) assertFalse(mime, HostPolicy.isDocumentLike(mime))
    }

    @Test fun moduleCannotOverrideBodyHeaders() {
        val c = WebrootConfig.parse("""{"responseHeaders":{"a.txt":{"Content-Type":"text/html","content-length":"1","Set-Cookie":"a=b","X-Ok":"1"}}}""")
        assertEquals(mapOf("X-Ok" to "1"), c.headersFor("a.txt", false, o))
    }


    @Test fun cachingOnlyForStaticAssets() {
        val c = WebrootConfig.parse("""{"caching":true}""")
        assertEquals("public, max-age=86400", c.headersFor("a.css", false, o)["Cache-Control"])
        assertNull(c.headersFor("data.json", false, o)["Cache-Control"])
        assertNull(c.headersFor("index.html", true, o)["Cache-Control"])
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
