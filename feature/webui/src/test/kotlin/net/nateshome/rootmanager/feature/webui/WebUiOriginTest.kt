package net.nateshome.rootmanager.feature.webui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebUiOriginTest {
    @Test fun ownOriginIsModuleUrl() {
        assertTrue(WebUiOrigin.isModuleUrl("https://mui.kernelsu.org/index.html"))
        assertTrue(WebUiOrigin.isModuleUrl("https://mui.kernelsu.org"))
        assertTrue(WebUiOrigin.isModuleUrl("https://mui.kernelsu.org/a/b.html?x=1#top"))
        assertTrue(WebUiOrigin.isModuleUrl("HTTPS://MUI.KernelSU.org/x"))
        assertTrue(WebUiOrigin.isModuleUrl("https://mui.kernelsu.org:443/x"))
        assertTrue(WebUiOrigin.isModuleUrl(WebUiOrigin.HOME))
    }

    @Test fun lookalikesAndOtherOriginsAreNotModuleUrls() {
        val bad = listOf(
            null,
            "",
            "http://mui.kernelsu.org/index.html",
            "https://mui.kernelsu.org.evil.com/",
            "https://evil.com/mui.kernelsu.org",
            "https://evil.com#@mui.kernelsu.org",
            "https://evilmui.kernelsu.org/",
            "https://sub.mui.kernelsu.org/",
            "https://mui.kernelsu.org@evil.com/",
            "https://mui.kernelsu.org:pw@evil.com/",
            "https://user@mui.kernelsu.org/",
            "https://mui.kernelsu.org:8443/",
            "https://mui.kernelsu.org:/",
            "https:\\\\mui.kernelsu.org\\index.html",
            "https://mui.kernelsu.org\\@evil.com/",
            "https://mui.kernelsu.org /x",
            "https://mui.kernelsu.org%2f@evil.com/",
            "//mui.kernelsu.org/index.html",
            "/index.html",
            "javascript:alert(1)",
            "data:text/html,<script>ksu.exec('id')</script>",
            "file:///data/adb/modules/x/webroot/index.html",
            "about:blank",
            "blob:https://mui.kernelsu.org/1234",
            "ksu://icon/com.example",
            "https://localhost/",
            "https://192.168.1.1/",
        )
        for (url in bad) assertFalse("should not be a module url: $url", WebUiOrigin.isModuleUrl(url))
    }

    @Test fun webAndMailLinksOpenOutside() {
        assertEquals(UrlKind.EXTERNAL, WebUiOrigin.classify("https://github.com/tiann/KernelSU"))
        assertEquals(UrlKind.EXTERNAL, WebUiOrigin.classify("http://example.com/"))
        assertEquals(UrlKind.EXTERNAL, WebUiOrigin.classify("mailto:a@b.c"))
        assertEquals(UrlKind.EXTERNAL, WebUiOrigin.classify("tel:+123"))
        // Lookalike hosts are ordinary web links: they open in the browser and never get the bridge.
        assertEquals(UrlKind.EXTERNAL, WebUiOrigin.classify("https://mui.kernelsu.org.evil.com/"))
        assertEquals(UrlKind.EXTERNAL, WebUiOrigin.classify("http://mui.kernelsu.org/"))
    }

    @Test fun moduleUrlIsClassifiedAsModule() {
        assertEquals(UrlKind.MODULE, WebUiOrigin.classify("https://mui.kernelsu.org/index.html"))
    }

    @Test fun otherSchemesAreBlocked() {
        val blocked = listOf(
            null, "", "javascript:alert(1)", "file:///system/etc/hosts", "content://media/external/file/1",
            "intent://scan/#Intent;scheme=zxing;end", "data:text/html,hi", "about:blank", "blob:https://x/1",
            "ksu://icon/a.b", "https://", "https://user@example.com/", "not a url",
        )
        for (url in blocked) assertEquals("should be blocked: $url", UrlKind.BLOCKED, WebUiOrigin.classify(url))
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
