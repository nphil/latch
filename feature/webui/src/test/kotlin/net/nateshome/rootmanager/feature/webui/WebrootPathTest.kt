package net.nateshome.rootmanager.feature.webui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebrootPathTest {
    @Test fun plainPathsMapToFiles() {
        assertEquals("index.html", WebrootPath.resolve("/index.html"))
        assertEquals("a/b/c.js", WebrootPath.resolve("/a/b/c.js"))
        assertEquals("a/b/c.js", WebrootPath.resolve("a//b/./c.js"))
        assertEquals("img/logo.png", WebrootPath.resolve("/img/logo.png"))
        assertEquals("assets/..hidden", WebrootPath.resolve("/assets/..hidden"))
        assertEquals("a/.../b", WebrootPath.resolve("/a/.../b"))
    }

    @Test fun rootAndDirectoriesServeIndex() {
        assertEquals("index.html", WebrootPath.resolve(""))
        assertEquals("index.html", WebrootPath.resolve("/"))
        assertEquals("sub/index.html", WebrootPath.resolve("/sub/"))
        assertEquals("sub/deeper/index.html", WebrootPath.resolve("/sub/deeper/"))
    }

    @Test fun parentSegmentsAreRefused() {
        val bad = listOf(
            "/..", "/../", "/../etc/passwd", "/a/../b", "/a/b/../../../etc/shadow", "../x", "/a/..", "/./../x",
        )
        for (path in bad) assertNull("should be refused: $path", WebrootPath.resolve(path))
    }

    @Test fun encodedParentSegmentsAreRefused() {
        val bad = listOf(
            "/%2e%2e/x", "/%2E%2E/x", "/%2e./x", "/.%2e/x", "/a/%2e%2e/%2e%2e/etc",
            "/..%2fetc", "/a%2f..%2f..%2fetc", "/%2e%2e%2fetc", "/%2E%2E%5cetc",
            "/%252e%252e/x", "/%252e%252e%252fx", "/%25252e%25252e/x",
        )
        for (path in bad) assertNull("should be refused: $path", WebrootPath.resolve(path))
    }

    @Test fun deeplyNestedEncodingIsRefusedRatherThanGuessed() {
        var encoded = "/%2e%2e/x"
        repeat(6) { encoded = encoded.replace("%", "%25") }
        assertNull(WebrootPath.resolve(encoded))
    }

    @Test fun backslashAndControlCharactersAreRefused() {
        val bad = listOf(
            "/a\\b", "\\..\\x", "/a\u0000b", "/a%00b", "/a\nb", "/a%0ab", "/a\rb", "/a\u007fb", "/a%5cb", "/a%5Cb",
            "/index.html\u0000.png",
        )
        for (path in bad) assertNull("should be refused: ${path.replace("\u0000", "<NUL>")}", WebrootPath.resolve(path))
    }

    @Test fun literalPercentInFileNameIsNotMistakenForAttack() {
        assertEquals("100%.png", WebrootPath.resolve("/100%.png"))
        assertEquals("a%zz.txt", WebrootPath.resolve("/a%zz.txt"))
        assertEquals("with space/it's.txt", WebrootPath.resolve("/with space/it's.txt"))
        assertEquals("café/ü.txt", WebrootPath.resolve("/café/ü.txt"))
    }
}
