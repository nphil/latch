package net.nateshome.rootmanager.feature.webui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WebUiOriginTest {
    private val demo = ModuleOrigin.of("demo")
    private val host = demo.host

    @Test fun ownOriginIsModuleUrl() {
        assertTrue(demo.isModuleUrl("https://$host/index.html"))
        assertTrue(demo.isModuleUrl("https://$host"))
        assertTrue(demo.isModuleUrl("https://$host/a/b.html?x=1#top"))
        assertTrue(demo.isModuleUrl("HTTPS://${host.uppercase()}/x"))
        assertTrue(demo.isModuleUrl("https://$host:443/x"))
        assertTrue(demo.isModuleUrl(demo.home))
    }

    @Test fun lookalikesAndOtherSchemesAreNotModuleUrls() {
        val bad = listOf(
            null, "", "http://$host/index.html", "https://$host.evil.com/", "https://evil.com/$host",
            "https://evil.com#@$host", "https://evil$host/", "https://sub.$host/", "https://$host@evil.com/",
            "https://$host:pw@evil.com/", "https://user@$host/", "https://$host:8443/", "https://$host:/",
            "https:\\\\$host\\index.html", "https://$host\\@evil.com/", "https://$host /x", "https://$host%2f@evil.com/",
            "//$host/index.html", "/index.html", "javascript:alert(1)", "data:text/html,<script>ksu.exec('id')</script>",
            "file:///data/adb/modules/x/webroot/index.html", "about:blank", "blob:https://$host/1234",
            "ksu://icon/com.example", "https://localhost/", "https://192.168.1.1/",
            // Other origins of the same app, in particular the pre-isolation shared host.
            "https://mui.kernelsu.org/index.html", "https://mui.${WebUiOrigin.DOMAIN}/", "https://${WebUiOrigin.DOMAIN}/",
        )
        for (url in bad) assertFalse("should not be a module url: $url", demo.isModuleUrl(url))
    }

    @Test fun everyModuleHasItsOwnOrigin() {
        val other = ModuleOrigin.of("other")
        assertNotEquals(demo.origin, other.origin)
        assertFalse(demo.isModuleUrl(other.home))
        assertFalse(other.isModuleUrl(demo.home))
        assertEquals(UrlKind.BLOCKED, demo.classify(other.home))
        assertFalse(demo.isOrigin(other.origin))
    }

    @Test fun idsThatDifferOnlyBySpellingGetDifferentOrigins() {
        val ids = listOf("AshLooper", "ashlooper", "ash.looper", "ash-looper", "ash_looper", "Ash-Looper", "a1", "A1", "a.1", "a-1")
        val hosts = ids.map { ModuleOrigin.of(it).host }
        assertEquals(ids.size, hosts.toSet().size)
    }

    @Test fun hostsAreValidDnsLabels() {
        val ids = listOf("demo", "AshLooper", "a.b_c-d", "x".repeat(200), "A_B", "zz--", "a-", "ab")
        for (id in ids) {
            val label = ModuleOrigin.label(id)
            assertTrue("label for $id: $label", Regex("[a-z0-9]([a-z0-9-]*[a-z0-9])?").matches(label))
            assertTrue(label.length <= 63)
            assertEquals(label, ModuleOrigin.label(id))
            assertEquals("${label}.${WebUiOrigin.DOMAIN}", ModuleOrigin.of(id).host)
        }
    }

    @Test fun invalidModuleIdsHaveNoOrigin() {
        for (id in listOf("", "a", "../x", "a b", "a;b", "1abc", "a\nb")) {
            try {
                ModuleOrigin.of(id)
                fail("accepted $id")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test fun sourceOriginMustBeExactlyTheOrigin() {
        assertTrue(demo.isOrigin(demo.origin))
        assertTrue(demo.isOrigin(demo.origin + "/"))
        assertFalse(demo.isOrigin(demo.home))
        assertFalse(demo.isOrigin("null"))
        assertFalse(demo.isOrigin(null))
        assertFalse(demo.isOrigin("${demo.origin}?x"))
    }

    @Test fun webAndMailLinksOpenOutside() {
        assertEquals(UrlKind.EXTERNAL, demo.classify("https://github.com/tiann/KernelSU"))
        assertEquals(UrlKind.EXTERNAL, demo.classify("http://example.com/"))
        assertEquals(UrlKind.EXTERNAL, demo.classify("mailto:a@b.c"))
        assertEquals(UrlKind.EXTERNAL, demo.classify("tel:+123"))
        // Lookalike hosts are ordinary web links: they open in the browser and never get the bridge.
        assertEquals(UrlKind.EXTERNAL, demo.classify("https://$host.evil.com/"))
        // Plain-http spelling of the module host is never sent to a browser: it can only be a trick.
        assertEquals(UrlKind.BLOCKED, demo.classify("http://$host/"))
    }

    @Test fun moduleUrlIsClassifiedAsModule() {
        assertEquals(UrlKind.MODULE, demo.classify("https://$host/index.html"))
    }

    @Test fun otherSchemesAreBlocked() {
        val blocked = listOf(
            null, "", "javascript:alert(1)", "file:///system/etc/hosts", "content://media/external/file/1",
            "intent://scan/#Intent;scheme=zxing;end", "data:text/html,hi", "about:blank", "blob:https://x/1",
            "ksu://icon/a.b", "https://", "https://user@example.com/", "not a url",
            "https://other-1234.${WebUiOrigin.DOMAIN}/", "https://${WebUiOrigin.BLOB_DOWNLOAD_HOST}/x",
        )
        for (url in blocked) assertEquals("should be blocked: $url", UrlKind.BLOCKED, demo.classify(url))
    }

    @Test fun iconUrlNeedsValidPackage() {
        assertEquals("com.android.chrome", WebUiOrigin.iconPackage("ksu", "icon", "/com.android.chrome"))
        assertEquals("com.android.chrome", WebUiOrigin.iconPackage("KSU", "ICON", "/com.android.chrome"))
        assertNull(WebUiOrigin.iconPackage("ksu", "icon", "/"))
        assertNull(WebUiOrigin.iconPackage("ksu", "icon", null))
        assertNull(WebUiOrigin.iconPackage("ksu", "icon", "/../etc/passwd"))
        assertNull(WebUiOrigin.iconPackage("ksu", "icon", "/a;rm -rf /"))
        assertNull(WebUiOrigin.iconPackage("ksu", "other", "/com.android.chrome"))
        assertNull(WebUiOrigin.iconPackage("https", "icon", "/com.android.chrome"))
    }
}
