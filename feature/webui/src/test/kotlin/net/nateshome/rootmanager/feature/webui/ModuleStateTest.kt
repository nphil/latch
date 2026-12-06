package net.nateshome.rootmanager.feature.webui

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.shell.FakeShell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleStateTest {
    private val dir = "/data/adb/modules/demo"

    private fun shellWith(listing: String, prop: String = "id=demo\nname=Demo\nversion=v1\nversionCode=7\nauthor=Me\ndescription=Hi"): FakeShell =
        FakeShell().apply {
            reply("ls -A1 '$dir'", listing)
            reply("cat '$dir/module.prop'", prop)
        }

    private fun lookup(shell: FakeShell, id: String = "demo") = runBlocking { ModuleState.lookup(shell, id) }

    @Test fun invalidModuleIdsAreRejectedBeforeAnyCommand() {
        val bad = listOf("", "../etc", "a/b", "a b", "a;reboot", "1abc", "a\$(id)", "a'b", "a\nb", "-x", ".hidden", "a")
        for (id in bad) {
            val shell = FakeShell()
            assertEquals("id <$id>", ModuleLookup.NotInstalled, lookup(shell, id))
            assertEquals(emptyList<String>(), shell.commands)
            assertThrows(IllegalArgumentException::class.java) { WebUiPaths.moduleDir(id) }
            assertThrows(IllegalArgumentException::class.java) { WebUiPaths.webroot(id) }
            assertThrows(IllegalArgumentException::class.java) { WebUiPaths.configDir(id) }
        }
    }

    @Test fun validIdsMapToTheModuleFolders() {
        for (id in listOf("encore", "zygisk_lsposed", "a.b-c_d", "AshLooper", "meta-overlayfs")) {
            assertEquals("/data/adb/modules/$id", WebUiPaths.moduleDir(id))
            assertEquals("/data/adb/modules/$id/webroot", WebUiPaths.webroot(id))
            assertEquals("/data/adb/.config/$id", WebUiPaths.configDir(id))
        }
    }

    @Test fun enabledModuleWithWebrootIsReady() {
        val found = lookup(shellWith("module.prop\nwebroot\nservice.sh"))
        assertTrue(found is ModuleLookup.Ready)
        val module = (found as ModuleLookup.Ready).module
        assertEquals("Demo", module.name)
        assertEquals(7, module.versionCode)
    }

    @Test fun notInstalledWhenFolderIsMissing() {
        assertEquals(ModuleLookup.NotInstalled, lookup(FakeShell()))
    }

    @Test fun unavailableStatesGiveAReason() {
        for (flag in listOf("disable", "remove", "update")) {
            val found = lookup(shellWith("module.prop\nwebroot\n$flag"))
            assertTrue("flag $flag: $found", found is ModuleLookup.Unavailable)
        }
        val noWeb = lookup(shellWith("module.prop\nservice.sh"))
        assertEquals("Demo has no WebUI", (noWeb as ModuleLookup.Unavailable).reason)
    }

    @Test fun folderNameWinsOverIdLineInModuleProp() {
        val found = lookup(shellWith("module.prop\nwebroot", prop = "id=other\nname=Sneaky"))
        assertEquals("demo", (found as ModuleLookup.Ready).module.id)
    }

    @Test fun moduleInfoJsonCarriesKernelSuFields() {
        val module = (lookup(shellWith("module.prop\nwebroot\nupdate")) as ModuleLookup.Unavailable).module
        val json = kotlinx.serialization.json.Json.parseToJsonElement(ModuleState.infoJson(module, dir)) as kotlinx.serialization.json.JsonObject
        assertEquals(
            setOf("moduleDir", "id", "name", "author", "version", "versionCode", "description", "enabled", "update", "remove", "updateJson", "web", "action"),
            json.keys,
        )
        assertEquals("\"$dir\"", json["moduleDir"].toString())
        assertEquals("true", json["update"].toString())
        assertEquals("true", json["web"].toString())
        assertEquals("7", json["versionCode"].toString())
    }

    @Test fun configIsReadFromWebrootAndOverrideFile() {
        val shell = FakeShell()
        shell.reply(WebrootCommands.readText("$dir/webroot/config.json"), """{"title":"Base","historyFallback":true}""")
        shell.reply(WebrootCommands.readText("/data/adb/.config/demo/config.webroot.json"), """{"title":"Mine"}""")
        val config = runBlocking { ModuleState.readConfig(shell, "demo") }
        assertEquals("Mine", config.title)
        assertTrue(config.historyFallback)
    }
}
