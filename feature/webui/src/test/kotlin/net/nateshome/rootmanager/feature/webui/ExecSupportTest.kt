package net.nateshome.rootmanager.feature.webui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecSupportTest {
    @Test fun plainCommandRunsInASubshellWithClosedStdin() {
        assertEquals("(\necho hi\n) </dev/null", ExecCommands.exec("echo hi", null))
        assertEquals("(\necho hi\n) </dev/null", ExecCommands.exec("echo hi", ""))
        assertEquals("(\necho hi\n) </dev/null", ExecCommands.exec("echo hi", "{}"))
        assertEquals("(\necho hi\n) </dev/null", ExecCommands.exec("echo hi", "null"))
    }

    @Test fun cwdAndEnvAreQuotedNotSpliced() {
        val command = ExecCommands.exec("ls", """{"cwd":"/sdcard/it's","env":{"A":"x y","B":"${'$'}(reboot)"}}""")
        assertEquals(
            "(\ncd '/sdcard/it'\\''s' || exit 1\nexport A='x y'\nexport B='\$(reboot)'\nls\n) </dev/null",
            command,
        )
    }

    @Test fun envNamesMustBeIdentifiers() {
        for (name in listOf("A;reboot", "A B", "1A", "A=B", "", "A\$(x)", "A-B", "A\nB")) {
            val json = kotlinx.serialization.json.buildJsonObject {
                put("env", kotlinx.serialization.json.buildJsonObject { put(name, kotlinx.serialization.json.JsonPrimitive("v")) })
            }.toString()
            assertThrows("name <$name>", IllegalArgumentException::class.java) { ExecCommands.exec("true", json) }
        }
        ExecCommands.exec("true", """{"env":{"_ok1":"v"}}""")
    }

    @Test fun malformedOptionsAreRejected() {
        for (json in listOf("{", "[]", "\"str\"", "5", """{"cwd":[]}""", """{"env":[]}""", """{"env":{"A":{"x":1}}}""", """{"env":{"A":null}}""")) {
            assertThrows("json $json", IllegalArgumentException::class.java) { ExecCommands.exec("true", json) }
        }
    }

    @Test fun nulCharactersAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { ExecCommands.exec("echo \u0000", null) }
        assertThrows(IllegalArgumentException::class.java) { ExecCommands.exec("true", """{"cwd":"/a\u0000b"}""") }
        assertThrows(IllegalArgumentException::class.java) { ExecCommands.exec("  ", null) }
    }

    @Test fun spawnQuotesEachArgumentAsOneWord() {
        val command = ExecCommands.spawn("grep", """["a b","${'$'}(x)","it's",";reboot","-n"]""", null)
        assertEquals("(\ngrep 'a b' '\$(x)' 'it'\\''s' ';reboot' '-n'\n) </dev/null", command)
    }

    @Test fun spawnWithoutArgsIsPlainCommand() {
        assertEquals("(\nlogcat -d\n) </dev/null", ExecCommands.spawn("logcat -d", "", null))
        assertEquals("(\nlogcat -d\n) </dev/null", ExecCommands.spawn("logcat -d", "[]", null))
    }

    @Test fun spawnArgumentsAcceptNumbersAndRejectStructures() {
        assertEquals(listOf("1", "x"), ExecCommands.parseArgs("""[1,"x"]"""))
        assertThrows(IllegalArgumentException::class.java) { ExecCommands.parseArgs("""[{"a":1}]""") }
        assertThrows(IllegalArgumentException::class.java) { ExecCommands.parseArgs("""["a",null]""") }
        assertThrows(IllegalArgumentException::class.java) { ExecCommands.parseArgs("not json") }
        assertThrows(IllegalArgumentException::class.java) { ExecCommands.parseArgs("""{"a":1}""") }
        assertThrows(IllegalArgumentException::class.java) { ExecCommands.spawn("x", """["a\u0000"]""", null) }
    }

    @Test fun spawnCombinesOptionsAndArgs() {
        val command = ExecCommands.spawn("ls", """["-l"]""", """{"cwd":"/data"}""")
        assertEquals("(\ncd '/data' || exit 1\nls '-l'\n) </dev/null", command)
    }

    @Test fun callbackNamesCannotCarryCode() {
        for (ok in listOf("cb", "exec_callback_1700000000_1", "window.cb", "a.b.c", "\$cb", "_x1")) assertTrue(ok, JsCallbacks.isValidCallbackName(ok))
        val bad = listOf(
            "", "alert(1)", "a;b", "a b", "1abc", "a..b", "a.", ".a", "a-b", "cb(1);x", "a['b']", "a\nb", "a/*", "'x'",
            "a".repeat(201),
        )
        for (name in bad) assertFalse("should be refused: $name", JsCallbacks.isValidCallbackName(name))
        assertThrows(IllegalArgumentException::class.java) { JsCallbacks.execResult("alert(1)//", 0, "", "") }
        assertThrows(IllegalArgumentException::class.java) { JsCallbacks.spawnData("x;y", "stdout", "") }
        assertThrows(IllegalArgumentException::class.java) { JsCallbacks.spawnExit("x y", 0) }
        assertThrows(IllegalArgumentException::class.java) { JsCallbacks.spawnError("x(", 0, "") }
    }

    @Test fun outputIsEscapedAsAJavaScriptString() {
        assertEquals(
            "(function() { try { cb(0, \"a\\\"b\\nc\\\\\", \"\"); } catch(e) { console.error(e); } })();",
            JsCallbacks.execResult("cb", 0, "a\"b\nc\\", ""),
        )
        val tricky = "\"); alert(1); (\""
        val js = JsCallbacks.spawnData("cb", "stdout", tricky)
        assertTrue(js.contains("cb.stdout.emit('data', \"\\\"); alert(1); (\\\"\")"))
        assertThrows(IllegalArgumentException::class.java) { JsCallbacks.spawnData("cb", "stdin", "") }
    }

    @Test fun spawnEventsCarryExitCodeAndErrorMessage() {
        assertEquals("(function() { try { cb.emit('exit', 3); } catch(e) { console.error('emitExit', e); } })();", JsCallbacks.spawnExit("cb", 3))
        val err = JsCallbacks.spawnError("cb", 3, "boom\nmore")
        assertTrue(err.contains("err.exitCode = 3;"))
        assertTrue(err.contains("err.message = \"boom\\nmore\";"))
        assertTrue(err.contains("cb.emit('error', err)"))
    }

    @Test fun optionsParseToValues() {
        val options = ExecOptions.parse("""{"cwd":"/x","env":{"A":"1","B":"2"}}""")
        assertEquals("/x", options.cwd)
        assertEquals(listOf("A" to "1", "B" to "2"), options.env)
        assertNull(ExecOptions.parse("""{"cwd":""}""").cwd)
    }
}
