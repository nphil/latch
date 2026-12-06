package net.nateshome.rootmanager.feature.webui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FsCommandsTest {
    @Test fun pathsAreQuotedAsOneWord() {
        assertEquals("[ -e '/a b/it'\\''s;reboot' ]", FsCommands.test('e', "/a b/it's;reboot"))
        assertEquals("mkdir -p '/x/\$(id)'", FsCommands.mkdirs("/x/\$(id)"))
        assertEquals("mv '/a' '/b c'", FsCommands.renameTo("/a", "/b c"))
        assertEquals("ls -A -1 '/x'", FsCommands.list("/x"))
        assertEquals("readlink -f -- '/x'", FsCommands.canonical("/x"))
        assertEquals("ln -s 'rel target' '/link'", FsCommands.createNewSymlink("/link", "rel target"))
        assertEquals("ln '/orig' '/hard'", FsCommands.createNewLink("/hard", "/orig"))
    }

    @Test fun relativeAndNulPathsAreRefused() {
        val calls = listOf<(String) -> String>(
            { FsCommands.test('e', it) }, FsCommands::mkdir, FsCommands::mkdirs, FsCommands::delete, FsCommands::deleteRecursive,
            FsCommands::length, FsCommands::lastModified, FsCommands::list, FsCommands::canonical, FsCommands::createNewFile, FsCommands::clear,
        )
        for (bad in listOf("x", "../x", "", "/x\u0000y")) {
            for (call in calls) assertThrows("path <$bad>", IllegalArgumentException::class.java) { call(bad) }
        }
        assertThrows(IllegalArgumentException::class.java) { FsCommands.renameTo("/a", "b") }
        assertThrows(IllegalArgumentException::class.java) { FsCommands.createNewSymlink("/a", "t\u0000") }
    }

    @Test fun neverDeletesTheRoot() {
        assertThrows(IllegalArgumentException::class.java) { FsCommands.deleteRecursive("/") }
        assertThrows(IllegalArgumentException::class.java) { FsCommands.deleteRecursive("///") }
        assertTrue(FsCommands.deleteRecursive("/data/local/tmp/x").contains("rm -rf '/data/local/tmp/x'"))
    }

    @Test fun onlyKnownTestFlagsAreAccepted() {
        for (flag in "efdrwxbcL") FsCommands.test(flag, "/x")
        for (flag in listOf('z', 'n', ' ', '\'', ';')) assertThrows(IllegalArgumentException::class.java) { FsCommands.test(flag, "/x") }
    }

    @Test fun permissionsAndSpaceKinds() {
        assertEquals("chmod u+r '/x'", FsCommands.setPermission("/x", 'r', true, true))
        assertEquals("chmod a-x '/x'", FsCommands.setPermission("/x", 'x', false, false))
        assertThrows(IllegalArgumentException::class.java) { FsCommands.setPermission("/x", 's', true, true) }
        assertEquals("stat -f -c '%f %S' '/x'", FsCommands.space("/x", 'f'))
        assertThrows(IllegalArgumentException::class.java) { FsCommands.space("/x", 'z') }
        assertEquals(4096L * 1000, FsCommands.parseSpace("1000 4096\n"))
        assertEquals(-1L, FsCommands.parseSpace("garbage"))
        assertEquals(-1L, FsCommands.parseSpace(""))
    }

    @Test fun modificationTimeIsInSeconds() {
        assertEquals("touch -m -d @1700000000 '/x'", FsCommands.setLastModified("/x", 1_700_000_000_999))
        assertThrows(IllegalArgumentException::class.java) { FsCommands.setLastModified("/x", -1) }
    }

    @Test fun parentAndName() {
        assertEquals("/a/b", FsCommands.parentOf("/a/b/c"))
        assertEquals("/a", FsCommands.parentOf("/a/b/"))
        assertEquals("/", FsCommands.parentOf("/a"))
        assertEquals(null, FsCommands.parentOf("/"))
        assertEquals(null, FsCommands.parentOf("name"))
        assertEquals("c", FsCommands.nameOf("/a/b/c"))
        assertEquals("b", FsCommands.nameOf("/a/b/"))
    }
}
