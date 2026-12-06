package net.nateshome.rootmanager.core.parse

import net.nateshome.rootmanager.core.Fixtures
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.LogLevel
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.SettingKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class MagiskFormatsTest {
    @Test fun policiesFixtureParsesToGrants() {
        val grants = MagiskFormats.grants(SqliteRows.parse(Fixtures.text("policies.txt")))
        assertEquals(18, grants.size)
        val g = grants.first()
        assertEquals(10328, g.uid)
        assertEquals(Policy.ALLOW, g.policy)
        assertEquals(0L, g.until)
        assertTrue(g.logging && g.notify && g.isAllowed)
        assertTrue(grants.all { it.policy == Policy.ALLOW })
    }

    @Test fun grantsGetPackagesForSharedUidAndFlagsParse() {
        val rows = SqliteRows.parse("uid=10001|policy=3|until=1700000000|logging=0|notification=0\nuid=10002|policy=1|until=0|logging=1|notification=1\njunk\nuid=x|policy=2")
        val pkgs = MagiskFormats.packagesByUid("package:com.b uid:10001\npackage:com.a uid:10001\npackage:com.c uid:10002")
        val grants = MagiskFormats.grants(rows, pkgs)
        assertEquals(2, grants.size)
        assertEquals(listOf("com.a", "com.b"), grants[0].packages)
        assertTrue(grants[0].isRestricted && grants[0].isShared && !grants[0].logging && !grants[0].notify)
        assertEquals(1_700_000_000L, grants[0].until)
        assertTrue(grants[0].isExpired(1_700_000_001L))
        assertFalse(grants[0].isExpired(1_699_999_999L))
        assertEquals(Policy.DENY, grants[1].policy)
        assertFalse(grants[1].isAllowed)
    }

    @Test fun packagesFixture() {
        val m = MagiskFormats.packagesByUid(Fixtures.text("packages.txt"))
        assertEquals(listOf("com.termux"), m[10350])
        assertEquals(listOf("com.miui.powerkeeper"), m[1000])
    }

    @Test fun settingsFixture() {
        val s = MagiskFormats.settings(SqliteRows.parse(Fixtures.text("settings.txt")))
        assertEquals(mapOf(SettingKey.ZYGISK to 1, SettingKey.BOOTLOOP to 0), s)
    }

    @Test fun emptyTableAndCommentsGiveNothing() {
        assertTrue(SqliteRows.parse(Fixtures.text("strings.txt").lines().first()).isEmpty())
        assertTrue(MagiskFormats.denyList(Fixtures.text("denylist.txt")).isEmpty())
        assertTrue(SqliteRows.parse("").isEmpty())
    }

    @Test fun denyListLines() {
        val list = MagiskFormats.denyList("com.a|com.a\ncom.a|com.a:svc\nbroken\n|x\ncom.b|\n")
        assertEquals(listOf(DenyEntry("com.a", "com.a"), DenyEntry("com.a", "com.a:svc")), list)
    }

    @Test fun denylistStatus() {
        assertEquals(false, MagiskFormats.denylistEnforced("Denylist is not enforced"))
        assertEquals(true, MagiskFormats.denylistEnforced("Denylist is enforced\n"))
        assertNull(MagiskFormats.denylistEnforced("something else"))
    }

    @Test fun versionFixture() {
        val first = Fixtures.text("magisk_version.txt").lines().first().substringAfter(": ")
        assertEquals("31.1", MagiskFormats.versionName(first))
    }

    @Test fun logFixtureParsesEveryLine() {
        val text = Fixtures.text("magisk_log.txt")
        val lines = MagiskFormats.logLines(text)
        assertEquals(text.lines().count { it.isNotBlank() }, lines.size)
        val first = lines.first()
        assertEquals("03-11 17:44:58.488", first.timestamp)
        assertEquals(1574, first.pid)
        assertEquals(1574, first.tid)
        assertEquals(LogLevel.INFO, first.level)
        assertEquals("Magisk 31.1(31100) daemon started", first.message)
        assertEquals("service.d: exec [.encore_cleanup.sh]", lines.first { it.message.startsWith("service.d") }.message)
    }

    @Test fun refusedLinesFromFixture() {
        val zone = ZoneOffset.UTC
        val refused = Fixtures.text("magisk_log.txt").lines().mapNotNull { MagiskFormats.refusedAttempt(it, 2026, zone) }
        assertEquals(15, refused.size)
        assertTrue(refused.all { it.uid == 10357 })
        assertEquals(Instant.parse("2026-12-05T15:35:04.073Z").toEpochMilli(), refused.first().timeMillis)
    }

    @Test fun nonRefusedLinesAndGarbageAreIgnored() {
        assertNull(MagiskFormats.refusedAttempt("12-05 15:35:03.256  1574  1596 I : ** boot-complete triggered", 2026))
        assertNull(MagiskFormats.refusedAttempt("su: request rejected (10357)", 2026))
        assertNull(MagiskFormats.refusedAttempt("", 2026))
        assertNull(MagiskFormats.refusedAttempt("12-05 15:35:04.073  1574  1596 W : su: request rejected (abc)", 2026))
        assertNull(MagiskFormats.refusedAttempt("13-45 15:35:04.073  1574  1596 W : su: request rejected (1)", 2026, ZoneId.of("UTC")))
    }

    @Test fun logContinuationLinesFoldIntoPreviousRecord() {
        val lines = MagiskFormats.logLines("12-05 15:35:04.073  1574  1596 E : crash\n  at foo\n  at bar\n12-05 15:35:05.000  1574  1596 I : ok")
        assertEquals(2, lines.size)
        assertEquals("crash\n  at foo\n  at bar", lines[0].message)
        assertEquals(LogLevel.ERROR, lines[0].level)
    }

    @Test fun logcatStyleTagIsDropped() {
        val l = MagiskFormats.logLines("12-05 15:35:04.073  1574  1596 W Magisk  : hello")
        assertEquals("hello", l.single().message)
    }
}
