package net.nateshome.rootmanager.core.parse

import net.nateshome.rootmanager.core.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModulePropTest {
    private fun flags(id: String): ModuleFlags {
        val kv = Fixtures.text("modules/$id/flags.txt").trim().split(Regex("\\s+")).associate {
            it.substringBefore('=') to (it.substringAfter('=') == "yes")
        }
        return ModuleFlags(
            disabled = kv.getValue("disable"), remove = kv.getValue("remove"), update = kv.getValue("update"),
            action = kv.getValue("action.sh"), webUi = kv.getValue("webroot"),
        )
    }

    private fun module(id: String) =
        ModuleProp.toModule(ModuleProp.parse(Fixtures.text("modules/$id/module.prop")), flags(id))

    @Test fun parsesActionAndWebUiModule() {
        val m = module("AshLooper")!!
        assertEquals("AshLooper", m.id)
        assertEquals("AshReXcue BootLoop Protector", m.name)
        assertEquals("10.1", m.version)
        assertEquals(201, m.versionCode)
        assertEquals("AshBorn (@Ripper_Hybrid)", m.author)
        assertTrue(m.enabled && m.hasAction && m.hasWebUi)
        assertEquals("https://ashrexcue.pages.dev/assets/update.json", m.updateJson)
    }

    @Test fun disabledModuleWithoutScripts() {
        val m = module("qs_icon_fix")!!
        assertFalse(m.enabled)
        assertFalse(m.hasAction)
        assertFalse(m.hasWebUi)
        assertNull(m.updateJson)
    }

    @Test fun versionWithSpacesAndParensIsKeptWhole() {
        assertEquals("5.2.2 (1571-47cdb70-main)", module("encore")!!.version)
        assertEquals("v2.2 (3080-88f8e1fa-JingMatrix-Vector)", module("zygisk_vector")!!.version)
    }

    @Test fun valueMayContainEqualsSign() {
        val props = ModuleProp.parse("id=abc\ndescription=a=b=c\nupdateJson=https://x/y?a=1")
        assertEquals("a=b=c", props["description"])
        assertEquals("https://x/y?a=1", props["updateJson"])
    }

    @Test fun commentsBlankLinesCrlfAndGarbageAreSkipped() {
        val props = ModuleProp.parse("# note\r\n\r\n  id = abc \r\nno equals here\r\n=novalue\r\nname=N\r\n")
        assertEquals(mapOf("id" to "abc", "name" to "N"), props)
    }

    @Test fun missingOrInvalidIdYieldsNoModule() {
        assertNull(ModuleProp.toModule(mapOf("name" to "x"), ModuleFlags()))
        assertNull(ModuleProp.toModule(mapOf("id" to "../etc"), ModuleFlags()))
        assertNull(ModuleProp.toModule(mapOf("id" to "a;b"), ModuleFlags()))
    }

    @Test fun missingFieldsGetDefaults() {
        val m = ModuleProp.toModule(mapOf("id" to "abc", "versionCode" to "x"), ModuleFlags(remove = true, update = true))!!
        assertEquals("abc", m.name)
        assertEquals(-1, m.versionCode)
        assertTrue(m.pendingRemove && m.pendingUpdate)
        assertNotNull(m)
    }

    @Test fun flagsFromDirectoryListing() {
        val f = ModuleFlags.fromEntries(listOf("module.prop", "disable", "action.sh", "webroot", "post-fs-data.sh"))
        assertEquals(ModuleFlags(disabled = true, action = true, webUi = true), f)
    }
}
