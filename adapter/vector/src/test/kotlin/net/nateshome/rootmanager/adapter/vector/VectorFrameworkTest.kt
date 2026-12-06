package net.nateshome.rootmanager.adapter.vector

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.shell.FakeShell
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.xposed.ConfigKey
import net.nateshome.rootmanager.core.xposed.FrameworkStatus
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorFrameworkTest {
    private val cli = VectorFramework.DEFAULT_CLI
    private fun fixture(name: String) =
        VectorFrameworkTest::class.java.classLoader!!.getResourceAsStream("fixtures/$name")!!.use { it.readBytes().decodeToString() }

    private fun c(vararg a: String) = "$cli " + a.joinToString(" ") { net.nateshome.rootmanager.core.shell.Quote.arg(it) }
    private fun err(o: Outcome<*>) = (o as Outcome.Err).error

    @Test fun statusModulesScopeConfigFromFixtures() = runBlocking {
        val sh = FakeShell(mapOf(
            c("--json", "status") to fixture("vector_status.json"),
            c("--json", "modules", "ls") to fixture("vector_modules_ls.json"),
            c("--json", "scope", "ls", "com.example.app2") to fixture("vector_scope_ls.json"),
            c("--json", "config", "get", "verbose-log") to fixture("vector_config_get_verbose_log.json"),
            c("--json", "config", "get", "status-notification") to fixture("vector_config_get_status_notification.json"),
        ))
        val v = VectorFramework(sh)
        assertEquals(FrameworkStatus("2.2", 3080, 102, 6, true), v.status().getOrThrow())
        assertEquals(8, v.modules().getOrThrow().size)
        assertEquals(12, v.scope("com.example.app2").getOrThrow().size)
        assertTrue(v.config(ConfigKey.VERBOSE_LOG).getOrThrow())
        assertTrue(v.config(ConfigKey.STATUS_NOTIFICATION).getOrThrow())
        assertTrue(sh.unmatched.isEmpty())
    }

    @Test fun writesBuildExactCommands() = runBlocking {
        val ok = """{"success":true,"isFdAttached":false}"""
        val sh = FakeShell()
        for (a in listOf(
            arrayOf("modules", "enable", "com.a.b", "com.c.d"), arrayOf("modules", "disable", "com.a.b"),
            arrayOf("scope", "add", "com.m.m", "com.x.y/10", "system/0"), arrayOf("scope", "set", "com.m.m"),
            arrayOf("scope", "rm", "com.m.m", "com.x.y/0"), arrayOf("config", "set", "verbose-log", "false"),
            arrayOf("log", "clear"), arrayOf("log", "clear", "-v"),
            arrayOf("db", "backup", "/sdcard/it's.db"), arrayOf("db", "restore", "/sdcard/b.db"), arrayOf("db", "reset", "-f"),
        )) sh.reply(c("--json", *a), ok)
        val v = VectorFramework(sh)
        assertTrue(v.setModulesEnabled(listOf("com.a.b", "com.c.d"), true).isOk)
        assertTrue(v.setModulesEnabled(listOf("com.a.b"), false).isOk)
        assertTrue(v.addScope("com.m.m", listOf(ScopeEntry("com.x.y", 10), ScopeEntry.FRAMEWORK)).isOk)
        assertTrue(v.setScope("com.m.m", emptyList()).isOk)
        assertTrue(v.removeScope("com.m.m", listOf(ScopeEntry("com.x.y"))).isOk)
        assertTrue(v.setConfig(ConfigKey.VERBOSE_LOG, false).isOk)
        assertTrue(v.rotateLog(LogKind.MODULES).isOk)
        assertTrue(v.rotateLog(LogKind.VERBOSE).isOk)
        assertTrue(v.backupDatabase("/sdcard/it's.db").isOk)
        assertTrue(v.restoreDatabase("/sdcard/b.db").isOk)
        assertTrue(v.resetDatabase().isOk)
        assertTrue(sh.unmatched.toString(), sh.unmatched.isEmpty())
    }

    @Test fun invalidInputNeverReachesShell() = runBlocking {
        val sh = FakeShell()
        val v = VectorFramework(sh)
        assertTrue(err(v.backupDatabase("rel.db")) is OpError.InvalidInput)
        assertTrue(err(v.restoreDatabase("/a/../b")) is OpError.InvalidInput)
        assertTrue(err(v.scope("x; reboot")) is OpError.InvalidInput)
        assertTrue(err(v.setModulesEnabled(listOf("ok.pkg", "bad pkg"), true)) is OpError.InvalidInput)
        assertTrue(err(v.addScope("com.m.m", listOf(ScopeEntry("a b", 0)))) is OpError.InvalidInput)
        assertTrue(err(v.addScope("com.m.m", listOf(ScopeEntry("com.x.y", -1)))) is OpError.InvalidInput)
        assertTrue(sh.commands.isEmpty())
    }

    @Test fun managerCannotBeScopeTargetButCanBeRemoved() = runBlocking {
        val sh = FakeShell()
        sh.reply(c("--json", "scope", "rm", "com.m.m", "net.nateshome.rootmanager/0"), """{"success":true,"isFdAttached":false}""")
        val v = VectorFramework(sh)
        for (pkg in listOf("net.nateshome.rootmanager", "net.nateshome.rootmanager.debug")) {
            val bad = listOf(ScopeEntry("com.x.y", 0), ScopeEntry(pkg, 0))
            assertTrue(err(v.addScope("com.m.m", bad)) is OpError.InvalidInput)
            assertTrue(err(v.setScope("com.m.m", bad)) is OpError.InvalidInput)
        }
        assertTrue(sh.commands.isEmpty())
        assertTrue(v.removeScope("com.m.m", listOf(ScopeEntry("net.nateshome.rootmanager", 0))).isOk)
    }

    @Test fun logsAreRawAndStreamed() = runBlocking {
        val sh = FakeShell()
        sh.reply("$cli 'log' 'cat'", "line1\nline2\n")
        sh.reply("$cli 'log' 'cat' '-v'", "", exitCode = 1, stderr = "boom")
        sh.reply("$cli 'log' 'tail' '-v'", "a\nb")
        val v = VectorFramework(sh)
        assertEquals(listOf("line1", "line2"), v.readLog(LogKind.MODULES).getOrThrow())
        assertEquals(OpError.CommandFailed(1, "boom"), err(v.readLog(LogKind.VERBOSE)))
        val ev = v.followLog(LogKind.VERBOSE).toList()
        assertEquals(listOf(ShellEvent.Line("a"), ShellEvent.Line("b"), ShellEvent.Exit(0)), ev)
    }

    @Test fun cliMissing() = runBlocking {
        val v = VectorFramework(FakeShell()) // no reply: exit 127
        assertEquals(OpError.NotInstalled("Vector"), err(v.status()))
        assertEquals(OpError.NotInstalled("Vector"), err(v.readLog(LogKind.MODULES)))
        assertEquals(OpError.NotInstalled("Vector"), err(v.rotateLog(LogKind.MODULES)))
    }

    @Test fun daemonDownJsonAndPlain() = runBlocking {
        val sh = FakeShell()
        sh.reply(c("--json", "status"), """{"success":false,"error":"Socket Failure: connect failed","isFdAttached":false}""", exitCode = 1)
        sh.reply("$cli 'log' 'cat'", "", stderr = "Error: Socket file not found at /data/adb/x.sock")
        val v = VectorFramework(sh)
        assertEquals(OpError.NotRunning("Vector"), err(v.status()))
        assertEquals(OpError.NotRunning("Vector"), err(v.readLog(LogKind.MODULES)))
    }

    @Test fun notRootAndDaemonRefusal() = runBlocking {
        val sh = FakeShell()
        sh.reply(c("--json", "status"), "", exitCode = 1, stderr = "Permission denied: Vector CLI must run as root.")
        sh.reply(c("--json", "modules", "enable", "a.b"), """{"success":false,"error":"no such module"}""", exitCode = 1)
        val v = VectorFramework(sh)
        assertTrue(err(v.status()) is OpError.NoRoot)
        assertEquals(OpError.Failed("no such module"), err(v.setModulesEnabled(listOf("a.b"), true)))
    }

    @Test fun malformedJson() = runBlocking {
        val sh = FakeShell()
        sh.reply(c("--json", "status"), "<html>not json")
        sh.reply(c("--json", "modules", "ls"), """{"success":true,"data":{"oops":1}}""")
        sh.reply(c("--json", "scope", "ls", "a.b"), "Segmentation fault", exitCode = 139, stderr = "crash")
        val v = VectorFramework(sh)
        assertTrue(err(v.status()) is OpError.BadOutput)
        assertTrue(err(v.modules()) is OpError.BadOutput)
        assertEquals(OpError.CommandFailed(139, "crash"), err(v.scope("a.b")))
    }
}
