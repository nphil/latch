package net.nateshome.rootmanager.core.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteTest {
    @Test fun plainArgIsSingleQuoted() = assertEquals("'abc'", Quote.arg("abc"))

    @Test fun spacesAndDollarStayLiteral() {
        assertEquals("'a b \$HOME \$(id) `id`'", Quote.arg("a b \$HOME \$(id) `id`"))
    }

    @Test fun embeddedSingleQuoteIsEscaped() = assertEquals("'it'\\''s'", Quote.arg("it's"))

    @Test fun quoteBreakoutAttemptStaysInsideQuotes() {
        // ' ; rm -rf / ; ' must come out as one quoted word.
        val q = Quote.arg("'; rm -rf / ; '")
        assertEquals("''\\''; rm -rf / ; '\\'''", q)
    }

    @Test fun newlineIsKeptInsideQuotes() = assertEquals("'a\nb'", Quote.arg("a\nb"))

    @Test fun emptyArgIsEmptyQuotes() = assertEquals("''", Quote.arg(""))

    @Test fun nulIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { Quote.arg("a\u0000b") }
        assertThrows(IllegalArgumentException::class.java) { Quote.sqlText("a\u0000b") }
    }

    @Test fun commandQuotesEveryArgument() {
        assertEquals("magisk '--sqlite' 'SELECT 1; x'", Quote.command("magisk", "--sqlite", "SELECT 1; x"))
        assertEquals("ls", Quote.command("ls"))
    }

    @Test fun commandRejectsOddProgramNames() {
        for (bad in listOf("", "ls; id", "a b", "\$x", "a'b")) {
            assertThrows(bad, IllegalArgumentException::class.java) { Quote.command(bad) }
        }
        assertEquals("/data/adb/magisk/busybox 'x'", Quote.command("/data/adb/magisk/busybox", "x"))
    }

    @Test fun pathMustBeAbsoluteWithoutDotDot() {
        assertEquals("'/sdcard/My Files/a.zip'", Quote.path("/sdcard/My Files/a.zip"))
        assertThrows(IllegalArgumentException::class.java) { Quote.path("rel/a.zip") }
        assertThrows(IllegalArgumentException::class.java) { Quote.path("/sdcard/../data/x") }
        assertEquals("'/sdcard/..hidden'", Quote.path("/sdcard/..hidden"))
    }

    @Test fun sqlTextDoublesQuotes() = assertEquals("o''brien", Quote.sqlText("o'brien"))

    @Test fun moduleIdAcceptsRealIds() {
        for (id in listOf("AshLooper", "encore", "qs_icon_fix", "zygisk_vector", "a.b-c_d", "ab")) {
            assertTrue(id, Quote.isValidModuleId(id))
        }
    }

    @Test fun moduleIdRejectsInjectionAndBadShapes() {
        val bad = listOf(
            "", "a", "1abc", "_abc", "-rf", "../x", "a/b", "a b", "a;b", "a\$(id)", "a`id`", "a'b", "a\"b",
            "abc\n", "abc\nrm", "\nabc", "a\u0000b", "a|b", "a&b", "ab\r", "é1",
        )
        for (id in bad) {
            assertFalse("should reject: ${id.replace("\n", "\\n")}", Quote.isValidModuleId(id))
            assertThrows(IllegalArgumentException::class.java) { Quote.moduleId(id) }
        }
    }

    @Test fun packageNames() {
        for (p in listOf("com.termux", "com.android.systemui", "com.google.android.overlay.modules.permissioncontroller.forframework", "a.b", "com.example.app_1")) {
            assertTrue(p, Quote.isValidPackageName(p))
        }
        for (p in listOf("", "termux", "com..x", ".com.x", "com.x.", "1com.x", "com.1x", "com.x;id", "com.x y", "com.x\n", "com/x", "com.x'y", "..")) {
            assertFalse(p, Quote.isValidPackageName(p))
        }
        assertEquals("com.termux", Quote.packageName("com.termux"))
        assertThrows(IllegalArgumentException::class.java) { Quote.packageName("x; id") }
    }

    @Test fun processNames() {
        assertTrue(Quote.isValidProcessName("com.example.bank:service"))
        assertTrue(Quote.isValidProcessName("com.example.bank"))
        assertTrue(Quote.isValidProcessName("isolated"))
        for (p in listOf("", ":svc", "a b", "a;b", "a|b", "a\$b", "a\n", "a/b")) assertFalse(p, Quote.isValidProcessName(p))
    }

    @Test fun userIdAndSettingKey() {
        assertTrue(Quote.isValidUserId(0))
        assertTrue(Quote.isValidUserId(999_999))
        assertFalse(Quote.isValidUserId(-1))
        assertFalse(Quote.isValidUserId(1_000_000))
        assertTrue(Quote.isValidSettingKey("su_restrict"))
        assertFalse(Quote.isValidSettingKey("a b"))
        assertFalse(Quote.isValidSettingKey("Zygisk"))
        assertFalse(Quote.isValidSettingKey("a\""))
    }
}
