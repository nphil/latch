package net.nateshome.rootmanager.feature.webui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import net.nateshome.rootmanager.core.shell.FakeShell
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stands in for the Android-only download bridge. */
class FakeDownloads {
    @Rpc fun startChunkedDownload(fileName: String?, mimeType: String?): String = "id:$fileName"

    @Rpc fun save(base64: String, fileName: String?) {}

    fun notReachable(): String = "secret"
}

class RpcTest {
    private val shell = FakeShell()
    private val host = TestHost()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val session = WebUiSession("demo", shell, host, scope, rpcToken = "tok123")
    private val bridge = KsuBridge(session)
    private val rpc = BridgeRpc(bridge, FakeDownloads())
    private val endpoint = RpcEndpoint(rpc, session)

    @After fun stop() = scope.cancel()

    private fun open() = session.onPageUrl(session.origin.home)

    private fun reply(command: String, args: String = "[]"): JsonObject = Json.parseToJsonElement(rpc.invoke(command, args)).jsonObject

    private fun result(command: String, args: String = "[]") = reply(command, args)["r"]

    private fun failed(command: String, args: String = "[]") = reply(command, args).containsKey("e")

    @Test fun valueReturningCallsAnswerWithTheirResult() {
        open()
        host.packages = listOf(
            PackageEntry("com.a", "1", 1, "A", false, 10001),
            PackageEntry("com.b", "1", 1, "B", true, 1000),
        )
        assertEquals(JsonPrimitive("""["com.a"]"""), result("ksu.listUserPackages"))
        assertEquals(JsonPrimitive("""["com.a","com.b"]"""), result("ksu.listPackages", """["all"]"""))
        assertEquals(JsonPrimitive("""["com.b"]"""), result("pm.listPackages", """["system"]"""))
        assertEquals(JsonPrimitive(false), result("ksu.hasShortcut"))
        assertEquals(JsonPrimitive("id:x"), result("ksu_download.startChunkedDownload", """["x",null]"""))
    }

    @Test fun synchronousExecRunsThroughTheShell() {
        open()
        shell.reply(ExecCommands.exec("id", null), "uid=0\n")
        assertEquals(JsonPrimitive("uid=0"), result("ksu.exec", """["id"]"""))
    }

    @Test fun fileObjectsTakeThePathAsFirstArgument() {
        open()
        assertEquals(JsonPrimitive("b.txt"), result("io.File.getName", """["/a/b.txt"]"""))
        assertEquals(JsonPrimitive("/a"), result("io.File.getParent", """["/a/b.txt"]"""))
        assertEquals(kotlinx.serialization.json.JsonNull, result("io.File.getParent", """["x"]"""))
        shell.reply(FsCommands.test('e', "/a/b.txt"), "")
        assertEquals(JsonPrimitive(true), result("io.File.exists", """["/a/b.txt"]"""))
        assertEquals(JsonPrimitive(false), result("io.File.exists", """["/a/missing"]"""))
    }

    @Test fun numbersAndBooleansConvertToTheParameterType() {
        open()
        assertEquals(kotlinx.serialization.json.JsonNull, result("ksu.fullScreen", "[true]"))
        assertEquals(listOf(true), host.fullScreen.toList())
        assertEquals(kotlinx.serialization.json.JsonNull, result("ksu.enableEdgeToEdge", "[false]"))
        // fullScreen(true) also turns edge-to-edge on.
        assertEquals(listOf(true, false), host.edge.toList())
    }

    @Test fun onlyAnnotatedMethodsOfKnownTargetsAreReachable() {
        open()
        for (command in listOf(
            "ksu.toString", "ksu.hashCode", "ksu.getClass", "ksu.equals", "ksu.wait", "ksu.notify", "ksu.io", "ksu.pm", "ksu.destroy",
            "ksu.session", "ksu.nope", "ksu_download.notReachable", "io.File", "io.nope", "session.runRoot", "java.lang.Runtime.exec",
            "ksu", ".ksu", "ksu.", "ksu.a.b", "x.y", "ksu.exec;id", "ksu.exec()", "",
        )) {
            assertTrue("should fail: $command", failed(command))
        }
        // The same shell was never touched.
        assertTrue(shell.commands.isEmpty())
    }

    @Test fun malformedArgumentsAreRefused() {
        open()
        for (args in listOf("not json", "{}", "\"x\"", "[[1]]", "[{}]", """["x"]""", "[1]", "[null]")) {
            assertTrue("should fail: $args", failed("ksu.fullScreen", args))
        }
        assertTrue(failed("ksu.toast", "[]"))
        assertTrue(failed("ksu.toast", """["a","b"]"""))
        assertTrue(failed("ksu.toast", "[" + "1,".repeat(20) + "1]"))
        assertTrue(failed("io.File.getName", "[]"))
        assertTrue(failed("io.File.getName", "[5]"))
        assertTrue(host.toasts.isEmpty())
    }

    @Test fun nothingWorksWhileThePageIsNotTheModules() {
        // Bridge closed (the default, and after navigating away).
        assertTrue(failed("io.File.getName", """["/a"]"""))
        assertTrue(failed("pm.listPackages", """["all"]"""))
        assertTrue(failed("io.FileInputStream.open", """["/a"]"""))
        assertEquals(JsonPrimitive(""), result("ksu.exec", """["id"]"""))
        assertEquals(JsonPrimitive("{}"), result("ksu.moduleInfo"))
        assertTrue(shell.commands.isEmpty())
    }

    @Test fun messagesRunVoidCalls() {
        open()
        rpc.invokeMessage("""{"c":"ksu.toast","a":["hello"]}""")
        rpc.invokeMessage("""{"c":"ksu.fullScreen","a":[true]}""")
        assertEquals(listOf("hello"), host.toasts.toList())
        assertEquals(listOf(true), host.fullScreen.toList())
    }

    @Test fun badMessagesAreDropped() {
        open()
        for (data in listOf("", "x", "[]", "{}", """{"c":5,"a":[]}""", """{"c":"ksu.toast"}""", """{"c":"ksu.toast","a":"hi"}""", """{"c":"ksu.nope","a":[]}""")) {
            rpc.invokeMessage(data)
        }
        rpc.invokeMessage("""{"c":"ksu.toast","a":["${"x".repeat(BridgeRpc.MAX_MESSAGE_CHARS)}"]}""")
        assertTrue(host.toasts.isEmpty())
    }

    @Test fun messagesDoNothingOnceTheBridgeIsClosed() {
        open()
        session.onPageUrl("https://evil.example/")
        rpc.invokeMessage("""{"c":"ksu.toast","a":["hello"]}""")
        rpc.invokeMessage("""{"c":"ksu.fullScreen","a":[true]}""")
        assertTrue(host.toasts.isEmpty())
        assertTrue(host.fullScreen.isEmpty())
    }

    // ---- synchronous endpoint ----

    @Test fun endpointNeedsTheSessionToken() {
        open()
        val ok = endpoint.handle("GET", false, "tok123", "ksu.hasShortcut", "[]")
        assertEquals(200, ok.status)
        assertEquals("application/json", ok.mimeType)
        assertEquals("""{"r":false}""", String(ok.body))
        assertEquals("no-store", ok.headers["Cache-Control"])
        assertFalse(ok.headers.containsKey("Access-Control-Allow-Origin"))
        for (token in listOf(null, "", "tok12", "tok1234", "TOK123", "tok123 ")) {
            assertEquals("token $token", 403, endpoint.handle("GET", false, token, "ksu.hasShortcut", "[]").status)
        }
    }

    @Test fun endpointRefusesNavigationsOtherVerbsAndClosedBridge() {
        open()
        assertEquals(403, endpoint.handle("GET", true, "tok123", "ksu.hasShortcut", "[]").status)
        assertEquals(403, endpoint.handle("POST", false, "tok123", "ksu.hasShortcut", "[]").status)
        assertEquals(403, endpoint.handle("HEAD", false, "tok123", "ksu.hasShortcut", "[]").status)
        assertEquals(400, endpoint.handle("GET", false, "tok123", null, "[]").status)
        session.onPageUrl("https://evil.example/")
        assertEquals(403, endpoint.handle("GET", false, "tok123", "ksu.hasShortcut", "[]").status)
    }

    @Test fun endpointReportsFailuresAsJsonNotAsExceptions() {
        open()
        val r = endpoint.handle("GET", false, "tok123", "ksu.nope", "[]")
        assertEquals(200, r.status)
        assertTrue(Json.parseToJsonElement(String(r.body)).jsonObject.containsKey("e"))
    }

    @Test fun tokensAreRandom() {
        val a = RpcToken.generate()
        val b = RpcToken.generate()
        assertNotEquals(a, b)
        assertTrue(Regex("[0-9a-f]{32}").matches(a))
    }

    // ---- message gate ----

    @Test fun messagesNeedTheModulesOwnMainFrame() {
        val o = session.origin
        assertTrue(MessageGate.accept(o, o.origin, true, true))
        assertFalse(MessageGate.accept(o, o.origin, false, true))
        assertFalse(MessageGate.accept(o, o.origin, true, false))
        assertFalse(MessageGate.accept(o, ModuleOrigin.of("other").origin, true, true))
        assertFalse(MessageGate.accept(o, "null", true, true))
        assertFalse(MessageGate.accept(o, "https://evil.example", true, true))
        assertFalse(MessageGate.accept(o, null, true, true))
        assertFalse(MessageGate.accept(o, "${o.origin}.evil.example", true, true))
    }

    // ---- injected script ----

    @Test fun shimCoversEveryAnnotatedMethodAndNothingElse() {
        val spec = BridgeShim.spec()
        fun names(type: Class<*>) = type.methods.filter { it.isAnnotationPresent(Rpc::class.java) }.map { it.name }.toSet()
        fun specNames(key: String) = spec[key]!!.jsonObject.keys
        assertEquals(names(KsuBridge::class.java), specNames("ksu"))
        assertEquals(names(DownloadBridge::class.java), specNames("download"))
        assertEquals(names(KsuIo::class.java), specNames("io"))
        assertEquals(names(KsuIo.FileInterface::class.java), specNames("file"))
        assertEquals(names(KsuIo.RandomAccessFileInterface::class.java), specNames("randomAccessFile"))
        assertEquals(names(KsuPm::class.java), specNames("pm"))
        for (name in listOf("exec", "spawn", "toast", "fullScreen", "enableEdgeToEdge", "exit", "moduleInfo", "listPackages", "listUserPackages", "getPackagesInfo", "createShortcut")) {
            assertTrue("ksu.$name", name in specNames("ksu"))
        }
        for (hidden in listOf("io", "pm", "toString", "hashCode", "getClass", "wait")) assertFalse(hidden, hidden in specNames("ksu"))
        for (name in listOf("version")) assertTrue(name in specNames("io"))
    }

    @Test fun onlyResultlessCallsAreSentThroughTheMessageChannel() {
        val ksu = BridgeShim.spec()["ksu"]!!.jsonObject
        fun posted(name: String) = ksu[name]!!.jsonArray.map { (it as JsonPrimitive).content.toInt() }
        assertEquals(listOf(2, 3), posted("exec"))
        assertEquals(listOf(4), posted("spawn"))
        assertEquals(listOf(1), posted("toast"))
        assertEquals(listOf(0, 1), posted("enableEdgeToEdge"))
        assertEquals(emptyList<Int>(), posted("moduleInfo"))
        assertEquals(emptyList<Int>(), posted("getPackagesInfo"))
        assertEquals(emptyList<Int>(), posted("createShortcut"))
        val download = BridgeShim.spec()["download"]!!.jsonObject
        assertEquals(emptyList<Int>(), download["startChunkedDownload"]!!.jsonArray.toList())
        assertEquals(emptyList<Int>(), download["writeDownloadChunk"]!!.jsonArray.toList())
        // File and stream calls stay in order with each other, so none of them is posted.
        for (key in listOf("io", "file", "fileInputStream", "fileOutputStream", "randomAccessFile", "pm")) {
            for ((name, counts) in BridgeShim.spec()[key]!!.jsonObject) assertEquals("$key.$name", JsonArray(emptyList()), counts)
        }
    }

    @Test fun shimCarriesTheTokenAndNeverTheOldInterface() {
        val script = BridgeShim.script("abcdef0123")
        assertTrue(script.contains("'abcdef0123'"))
        assertFalse(script.contains("__TOKEN__") || script.contains("__SPEC__"))
        assertTrue(script.contains("window.top !== window"))
        assertTrue(script.contains("/internal/rpc"))
        assertTrue(script.contains("window.ksuNative"))
        assertTrue(script.contains("window.ksu_download"))
    }
}
