package net.nateshome.rootmanager.feature.webui

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.shell.FakeShell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class WebrootServerTest {
    private val webroot = "/data/adb/modules/demo/webroot"
    private val configDir = "/data/adb/.config/demo"
    private val shell = FakeShell()

    private fun b64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

    private fun server(
        config: WebrootConfig = WebrootConfig.Empty,
        insets: Insets = Insets(24, 48, 0, 0),
        onInsets: () -> Unit = {},
    ) = WebrootServer(shell, "demo", config, { insets }, onInsets, { ":root { --primary: #123456; }" })

    private fun serve(server: WebrootServer, path: String) = runBlocking { server.serve(path) }

    private fun file(rel: String, text: String) = shell.reply(WebrootCommands.readFile(webroot, rel), b64(text))

    @Test fun traversalNeverReachesTheShell() {
        val s = server()
        val bad = listOf("/../etc/passwd", "/%2e%2e/x", "/a/../../b", "/..%2fx", "/%252e%252e/x", "/a\\..\\b", "/a%00b")
        for (path in bad) assertEquals("path $path", 403, serve(s, path).status)
        assertEquals(emptyList<String>(), shell.commands)
    }

    @Test fun servesFilesFromTheWebroot() {
        file("app.js", "console.log(1)")
        val r = serve(server(), "/app.js")
        assertEquals(200, r.status)
        assertEquals("console.log(1)", String(r.body))
        assertTrue(r.mimeType!!.contains("javascript"))
        assertEquals("utf-8", r.encoding)
        assertEquals(listOf(WebrootCommands.readFile(webroot, "app.js")), shell.commands)
    }

    @Test fun binaryFilesKeepTheirBytesAndHaveNoCharset() {
        val bytes = byteArrayOf(0, 1, 2, -1, -2, 127, -128)
        shell.reply(WebrootCommands.readFile(webroot, "logo.png"), Base64.getEncoder().encodeToString(bytes))
        val r = serve(server(), "/logo.png")
        assertEquals("image/png", r.mimeType)
        assertNull(r.encoding)
        assertTrue(bytes.contentEquals(r.body))
    }

    @Test fun symlinkThatLeavesTheWebrootIsForbidden() {
        shell.reply(WebrootCommands.readFile(webroot, "evil"), "", WebrootCommands.EXIT_OUTSIDE)
        assertEquals(403, serve(server(), "/evil").status)
    }

    @Test fun missingFileIs404() {
        assertEquals(404, serve(server(), "/nope.txt").status)
    }

    @Test fun readCommandChecksResolvedPathAgainstResolvedRoot() {
        val command = WebrootCommands.readFile(webroot, "a/b.txt")
        assertEquals(2, Regex("readlink -f").findAll(command).count())
        assertTrue(command.contains("'$webroot/a/b.txt'"))
        assertTrue(command.contains("'$webroot'"))
        assertTrue(command.contains("case \"\$f\" in \"\$r\"/*)"))
        assertTrue(command.contains("exit ${WebrootCommands.EXIT_OUTSIDE}"))
        assertTrue(command.startsWith("(") && command.endsWith(")"))
    }

    @Test fun readCommandQuotesHostileNames() {
        val command = WebrootCommands.readFile(webroot, "it's \$(id).txt")
        assertTrue(command.contains("'$webroot/it'\\''s \$(id).txt'"))
    }

    @Test fun historyFallbackServesTheIndexForUnknownPaths() {
        file("index.html", "<html><head></head><body>app</body></html>")
        val config = WebrootConfig.parse("""{"historyFallback": true}""")
        val r = serve(server(config), "/some/route")
        assertEquals(200, r.status)
        assertTrue(String(r.body).contains("app"))
    }

    @Test fun historyFallbackFileIsAlsoConfinedToTheWebroot() {
        val config = WebrootConfig.parse("""{"historyFallback": true, "historyFallbackFile": "../../etc/passwd"}""")
        assertEquals(404, serve(server(config), "/some/route").status)
        assertFalse(shell.commands.any { it.contains("etc/passwd") })
    }

    @Test fun noFallbackWithoutTheSetting() {
        file("index.html", "<html></html>")
        assertEquals(404, serve(server(), "/some/route").status)
    }

    @Test fun htmlGetsInsetsStylesheetAndFrameLimit() {
        file("index.html", "<html><head><title>t</title></head><body>hi</body></html>")
        shell.reply(WebrootCommands.listCustomFiles(configDir), "")
        var requested = 0
        val r = serve(server(onInsets = { requested++ }), "/index.html")
        val html = String(r.body)
        assertEquals("text/html", r.mimeType)
        assertTrue(html.contains("--safe-area-inset-top: 24px"))
        assertTrue(html.contains("--safe-area-inset-bottom: 48px"))
        assertTrue(html.indexOf("--safe-area-inset-top") < html.indexOf("<title>"))
        assertEquals(WebrootConfig.FRAME_POLICY, r.headers["Content-Security-Policy"])
        assertTrue(requested > 0)
    }

    @Test fun htmlCanOptOutOfInsets() {
        file("index.html", "<html><head></head><body></body></html>")
        shell.reply(WebrootCommands.listCustomFiles(configDir), "")
        val r = serve(server(WebrootConfig.parse("""{"autoAddInsets": false}""")), "/index.html")
        assertFalse(String(r.body).contains("safe-area-inset"))
    }

    @Test fun customFilesAreInjectedWithOwnOriginUrls() {
        file("index.html", "<html><head></head><body><p>x</p></body></html>")
        shell.reply(WebrootCommands.listCustomFiles(configDir), "style/theme.css\njs/head/early.js\njs/body/late.js\nstyle/bad\"name.css\njs/body/x.txt")
        val html = String(serve(server(), "/index.html").body)
        assertTrue(html.contains("""href="https://mui.kernelsu.org/.config/style/theme.css""""))
        assertTrue(html.contains("""src="https://mui.kernelsu.org/.config/js/head/early.js""""))
        assertTrue(html.indexOf("late.js") > html.indexOf("<p>x</p>") && html.indexOf("late.js") < html.indexOf("</body>"))
        assertFalse(html.contains("bad\"name"))
        assertFalse(html.contains("x.txt"))
    }

    @Test fun insetsAndColorsAreServedInternally() {
        var requested = 0
        val s = server(onInsets = { requested++ })
        val insets = serve(s, "/internal/insets.css")
        assertEquals("text/css", insets.mimeType)
        assertTrue(String(insets.body).contains("--safe-area-inset-top: 24px"))
        assertEquals(1, requested)
        assertTrue(String(serve(s, "/internal/colors.css").body).contains("--primary"))
        assertEquals(404, serve(s, "/internal/other").status)
        assertEquals(emptyList<String>(), shell.commands)
    }

    @Test fun configFilesOnlyFromTheThreeCustomFolders() {
        shell.reply(WebrootCommands.readFile(configDir, "style/a.css"), b64("p{}"))
        val s = server()
        assertEquals(200, serve(s, "/.config/style/a.css").status)
        assertEquals(404, serve(s, "/.config/config.webroot.json").status)
        assertEquals(404, serve(s, "/.config/secret").status)
        assertEquals(403, serve(s, "/.config/style/../../x").status)
        assertEquals(listOf(WebrootCommands.readFile(configDir, "style/a.css")), shell.commands)
    }

    @Test fun cachingIsOffByDefaultAndOptIn() {
        file("app.js", "1")
        assertFalse(serve(server(), "/app.js").headers.containsKey("Cache-Control"))
        val cached = serve(server(WebrootConfig.parse("""{"caching": true, "cachingMaxAge": 60}""")), "/app.js")
        assertEquals("public, max-age=60", cached.headers["Cache-Control"])
    }

    @Test fun bareParentSegmentIsRefused() {
        assertEquals(403, serve(server(), "..").status)
    }
}
