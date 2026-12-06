package net.nateshome.rootmanager.feature.webui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.nateshome.rootmanager.core.shell.FakeShell
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class TestHost : WebUiHost {
    val toasts = CopyOnWriteArrayList<String>()
    val scripts = CopyOnWriteArrayList<String>()
    val fullScreen = CopyOnWriteArrayList<Boolean>()
    val edge = CopyOnWriteArrayList<Boolean>()
    var finished = 0
    var packages: List<PackageEntry> = emptyList()
    var shortcutCreated = false

    override fun toast(message: String) { toasts += message }
    override fun setFullScreen(enable: Boolean) { fullScreen += enable }
    override fun setEdgeToEdge(enable: Boolean) { edge += enable }
    override fun finishPage() { finished++ }
    override fun runJs(script: String) { scripts += script }
    override fun loadPackages() = packages
    override fun createShortcut(): Boolean { shortcutCreated = true; return true }
    override fun hasShortcut() = shortcutCreated
}

class KsuBridgeTest {
    private val shell = FakeShell()
    private val host = TestHost()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val session = WebUiSession("demo", shell, host, scope)
    private val bridge = KsuBridge(session)
    private val own = "https://mui.kernelsu.org/index.html"

    @After fun stop() = scope.cancel()

    private fun wrapped(cmd: String) = ExecCommands.exec(cmd, null)

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) error("timed out waiting for $what; scripts=${host.scripts}")
            Thread.sleep(5)
        }
    }

    @Test fun bridgeStartsClosedAndFollowsTheCurrentPage() {
        assertFalse(session.bridgeAllowed)
        session.onPageUrl(own)
        assertTrue(session.bridgeAllowed)
        session.onPageUrl("https://evil.example/")
        assertFalse(session.bridgeAllowed)
        session.onPageUrl(own)
        session.onPageUrl("https://mui.kernelsu.org.evil.example/")
        assertFalse(session.bridgeAllowed)
        session.onPageUrl(own)
        session.onPageUrl(null)
        assertFalse(session.bridgeAllowed)
    }

    @Test fun foreignPageGetsNothingAndRunsNothing() {
        session.onPageUrl("https://evil.example/")
        shell.reply(wrapped("id"), "uid=0(root)")
        assertEquals("", bridge.exec("id"))
        bridge.exec("id", "cb")
        bridge.exec("id", null, "cb")
        bridge.spawn("id", "[]", null, "cb")
        assertFalse(bridge.execBool("id"))
        bridge.toast("hi")
        bridge.fullScreen(true)
        bridge.enableEdgeToEdge(true)
        bridge.exit()
        assertEquals("{}", bridge.moduleInfo())
        assertEquals("[]", bridge.listPackages("all"))
        assertEquals("[]", bridge.listUserPackages())
        assertEquals("[]", bridge.getPackagesInfo("[\"a\"]"))
        assertFalse(bridge.createShortcut())
        assertNull(bridge.io())
        assertNull(bridge.pm())
        Thread.sleep(50)
        assertEquals(emptyList<String>(), shell.commands)
        assertEquals(emptyList<String>(), host.toasts)
        assertEquals(emptyList<Boolean>(), host.fullScreen)
        assertEquals(0, host.finished)
        assertEquals(emptyList<String>(), host.scripts)
        assertFalse(host.shortcutCreated)
    }

    @Test fun leavingTheModulePageStopsLateResults() {
        session.onPageUrl(own)
        session.runJs("one()")
        session.onPageUrl("https://evil.example/")
        session.runJs("two()")
        assertEquals(listOf("one()"), host.scripts)
    }

    @Test fun ioAndPmAreHandedOutOnlyToModulePages() {
        session.onPageUrl(own)
        assertNotNull(bridge.io())
        assertNotNull(bridge.pm())
        val io = bridge.io()!!
        session.onPageUrl("https://evil.example/")
        // An object obtained earlier no longer works either.
        assertFalse(io.File("/data/adb/modules").exists())
        assertEquals("", io.File("/x").newInputStream())
        assertEquals("", io.RandomAccessFile().open("/x", "rw"))
        assertEquals(emptyList<String>(), shell.commands)
    }

    @Test fun syncExecReturnsTrimmedOutput() {
        session.onPageUrl(own)
        shell.reply(wrapped("echo hi"), "hi\nthere\n\n")
        assertEquals("hi\nthere", bridge.exec("echo hi"))
        assertEquals(listOf(wrapped("echo hi")), shell.commands)
        assertEquals("", bridge.exec(""))
    }

    @Test fun execBoolReportsSuccess() {
        session.onPageUrl(own)
        shell.reply(wrapped("true"), "")
        shell.reply(wrapped("false"), "", exitCode = 1)
        assertTrue(bridge.execBool("true"))
        assertFalse(bridge.execBool("false"))
        assertFalse(bridge.mmrl())
    }

    @Test fun execWithCallbackDeliversCodeAndStreams() {
        session.onPageUrl(own)
        shell.reply(ExecCommands.exec("ls /x", """{"cwd":"/data"}"""), "out1\nout2", exitCode = 2, stderr = "bad")
        bridge.exec("ls /x", """{"cwd":"/data"}""", "exec_callback_1")
        waitFor("exec callback") { host.scripts.isNotEmpty() }
        assertEquals(listOf(JsCallbacks.execResult("exec_callback_1", 2, "out1\nout2", "bad")), host.scripts.toList())
    }

    @Test fun twoArgumentExecHasNoOptions() {
        session.onPageUrl(own)
        shell.reply(wrapped("x"), "ok")
        bridge.exec("x", "cb")
        waitFor("callback") { host.scripts.isNotEmpty() }
        assertTrue(host.scripts[0].contains("cb(0, \"ok\", \"\")"))
    }

    @Test fun badOptionsAreReportedToTheCallbackWithoutRunningAnything() {
        session.onPageUrl(own)
        bridge.exec("x", """{"env":{"A;B":"1"}}""", "cb")
        assertEquals(1, host.scripts.size)
        assertTrue(host.scripts[0].startsWith("(function() { try { cb(1, \"\", \"Invalid environment variable name\")"))
        assertEquals(emptyList<String>(), shell.commands)
    }

    @Test fun hostileCallbackNameRunsNothing() {
        session.onPageUrl(own)
        bridge.exec("x", null, "alert(1)//")
        bridge.spawn("x", "[]", null, "a;b")
        Thread.sleep(50)
        assertEquals(emptyList<String>(), shell.commands)
        assertEquals(emptyList<String>(), host.scripts)
    }

    @Test fun spawnStreamsLinesThenExit() {
        session.onPageUrl(own)
        shell.reply(ExecCommands.spawn("logcat", """["-d"]""", null), "line1\nline2", exitCode = 0, stderr = "warn")
        bridge.spawn("logcat", """["-d"]""", null, "cb")
        waitFor("exit") { host.scripts.any { it.contains("emit('exit'") } }
        assertEquals(
            listOf(
                JsCallbacks.spawnData("cb", "stdout", "line1"),
                JsCallbacks.spawnData("cb", "stdout", "line2"),
                JsCallbacks.spawnData("cb", "stderr", "warn"),
                JsCallbacks.spawnExit("cb", 0),
            ),
            host.scripts.toList(),
        )
    }

    @Test fun failingSpawnEmitsErrorWithStderr() {
        session.onPageUrl(own)
        shell.reply(ExecCommands.spawn("fail", "[]", null), "", exitCode = 3, stderr = "boom")
        bridge.spawn("fail", "[]", null, "cb")
        waitFor("error") { host.scripts.any { it.contains("emit('error'") } }
        assertTrue(host.scripts.contains(JsCallbacks.spawnExit("cb", 3)))
        assertTrue(host.scripts.contains(JsCallbacks.spawnError("cb", 3, "boom")))
    }

    @Test fun spawnWithBadArgsReportsErrorAndExit() {
        session.onPageUrl(own)
        bridge.spawn("x", "{not json", null, "cb")
        assertEquals(2, host.scripts.size)
        assertTrue(host.scripts[0].contains("emit('error'"))
        assertTrue(host.scripts[1].contains("emit('exit', 1)"))
        assertEquals(emptyList<String>(), shell.commands)
    }

    @Test fun uiCallsReachTheHost() {
        session.onPageUrl(own)
        bridge.toast("hello")
        bridge.fullScreen(true)
        bridge.enableEdgeToEdge()
        bridge.enableEdgeToEdge(false)
        bridge.exit()
        assertEquals(listOf("hello"), host.toasts.toList())
        assertEquals(listOf(true), host.fullScreen.toList())
        assertEquals(listOf(true, true, false), host.edge.toList())
        assertEquals(1, host.finished)
        assertFalse(session.insetsEnabled)
    }

    @Test fun moduleInfoComesFromTheModuleFolder() {
        session.onPageUrl(own)
        shell.reply("ls -A1 '/data/adb/modules/demo'", "module.prop\nwebroot")
        shell.reply("cat '/data/adb/modules/demo/module.prop'", "id=demo\nname=Demo\nversion=1.2\nversionCode=12\nauthor=Me")
        val json = bridge.moduleInfo()
        assertTrue(json, json.contains("\"moduleDir\":\"/data/adb/modules/demo\""))
        assertTrue(json, json.contains("\"name\":\"Demo\""))
        assertTrue(json, json.contains("\"versionCode\":12"))
        assertTrue(json, json.contains("\"web\":true"))
    }

    @Test fun packageListsComeFromTheHost() {
        session.onPageUrl(own)
        host.packages = listOf(
            PackageEntry("com.b", "1", 1, "B", false, 10001),
            PackageEntry("com.a", "1", 1, "A", false, 10002),
            PackageEntry("android", "1", 1, "System", true, 1000),
        )
        assertEquals("[\"com.a\",\"com.b\"]", bridge.listUserPackages())
        assertEquals("[\"android\"]", bridge.listSystemPackages())
        assertEquals("[\"android\",\"com.a\",\"com.b\"]", bridge.listPackages("all"))
        assertEquals("[\"android\",\"com.a\",\"com.b\"]", bridge.pm()!!.listPackages("all"))
        assertTrue(bridge.getPackagesInfo("[\"com.a\"]").contains("\"appLabel\":\"A\""))
        assertTrue(bridge.pm()!!.getPackagesInfo("[\"com.a\"]").contains("\"userId\":0"))
        assertEquals(1, bridge.pm()!!.version())
    }

    @Test fun shortcutRequestsGoToTheHost() {
        session.onPageUrl(own)
        assertFalse(bridge.hasShortcut())
        assertTrue(bridge.createShortcut())
        assertTrue(bridge.hasShortcut())
    }

    @Test fun fileApiRunsQuotedRootCommands() {
        session.onPageUrl(own)
        shell.reply("[ -e '/data/adb/x y' ]", "")
        shell.reply("ls -A -1 '/data/adb'", "modules\nksu.db\n")
        shell.reply("ls -A -1 '/data/adb/'", "modules\nksu.db\n")
        val io = bridge.io()!!
        assertTrue(io.File("/data/adb/x y").exists())
        assertFalse(io.File("/nothing").isDirectory())
        assertEquals("[\"modules\",\"ksu.db\"]", io.File("/data/adb").list())
        assertEquals("[\"/data/adb/modules\",\"/data/adb/ksu.db\"]", io.File("/data/adb/").listFiles())
        // Relative or hostile paths do nothing instead of running.
        assertFalse(io.File("relative").delete())
        assertFalse(io.File("/").deleteRecursive())
        assertEquals("", io.File("rel").newInputStream())
        assertFalse(shell.commands.any { it.contains("rm ") })
    }

    @Test fun streamsAreLimitedAndClosable() {
        session.onPageUrl(own)
        val io = bridge.io()!!
        for (name in (0 until KsuIo.MAX_OPEN_HANDLES).map { "/tmp/f$it" } + "/tmp/extra") shell.reply(BlobCommands.create(name), "")
        val ids = (0 until KsuIo.MAX_OPEN_HANDLES).map { io.File("/tmp/f$it").newOutputStream(true) }
        assertTrue(ids.all { it.isNotEmpty() })
        assertEquals("", io.File("/tmp/extra").newOutputStream(true))
        assertTrue(io.FileOutputStream().close(ids[0]))
        assertFalse(io.FileOutputStream().close(ids[0]))
        assertTrue(io.File("/tmp/extra").newOutputStream(true).isNotEmpty())
    }
}
