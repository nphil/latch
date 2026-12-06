package net.nateshome.rootmanager.adapter.vector

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModuleAndBackupTest {
    @get:Rule val tmp = TemporaryFolder()

    private val res = object : LegacyResources {
        override fun string(id: Int) = if (id == 7) " from res " else null
        override fun stringArray(id: Int) = if (id == 9) listOf("android", "system", "com.a.b") else null
    }

    private fun apk(vararg entries: Pair<String, String>): String {
        val f = tmp.newFile()
        ZipOutputStream(f.outputStream()).use { z ->
            entries.forEach { (n, c) -> z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() }
        }
        return f.path
    }

    @Test fun modernModule() {
        val path = apk(
            "META-INF/xposed/java_init.list" to "x.Main",
            "META-INF/xposed/module.prop" to "minApiVersion=101\ntargetApiVersion=102\nstaticScope=true\n",
            "META-INF/xposed/scope.list" to "system\ncom.a.b\n\n",
        )
        val m = ModuleInspector.inspect(emptyMap(), listOf(path), " Desc ", res)
        assertTrue(m.isModule && !m.isLegacy)
        assertEquals(101, m.minApiVersion); assertEquals(102, m.targetApiVersion)
        assertEquals(listOf("system", "com.a.b"), m.scope)
        assertTrue(m.staticScope); assertEquals("Desc", m.description)
        assertEquals(listOf(ScopeEntry.FRAMEWORK, ScopeEntry("com.a.b", 10)), m.recommendedScope.entries(10).let { listOf(it[0], it[1]) })
    }

    @Test fun staticScopeWithoutScopeListIsOpenAndBadPropSurvives() {
        val a = apk("META-INF/xposed/java_init.list" to "x", "META-INF/xposed/module.prop" to "staticScope=true")
        assertFalse(ModuleInspector.inspect(emptyMap(), listOf(a), "", res).staticScope)
        val b = apk("META-INF/xposed/java_init.list" to "x", "META-INF/xposed/module.prop" to "a=\\uZZ")
        assertTrue(ModuleInspector.inspect(emptyMap(), listOf(b), "", res).isModule)
    }

    @Test fun legacyModuleSwapsFrameworkNames() {
        val meta = mapOf("xposedminversion" to "93 (for Android 9)", "xposedscope" to 9, "xposeddescription" to 7)
        val m = ModuleInspector.inspect(meta, listOf("/does/not/exist.apk"), "ignored", res)
        assertTrue(m.isModule && m.isLegacy)
        assertEquals(93, m.minApiVersion)
        assertEquals(listOf("system", "android", "com.a.b"), m.scope)
        assertEquals("from res", m.description)
        assertFalse(m.staticScope)
        val s = ModuleInspector.inspect(mapOf("xposedminversion" to 82, "xposedscope" to "android; com.x.y;"), emptyList(), "", res)
        assertEquals(listOf("system", "com.x.y"), s.scope)
    }

    @Test fun plainAppIsNotAModule() {
        val path = apk("classes.dex" to "x")
        assertFalse(ModuleInspector.inspect(mapOf("other" to 1), listOf(path, "/nope"), "", res).isModule)
    }

    @Test fun pickerPutsSystemRowFirstAndNarrowsStatic() {
        val rec = RecommendedScope(listOf("system", "com.a.b"), staticScope = true)
        val rows = ScopePicker.rows(listOf("com.a.b", "com.z.z"), listOf(ScopeEntry.FRAMEWORK), rec)
        assertEquals(listOf("system", "com.a.b"), rows.map { it.entry.packageName })
        assertTrue(rows[0].selected && rows[0].recommended)
        assertFalse(rows[1].selected)
        val open = ScopePicker.rows(listOf("com.z.z"), emptyList(), RecommendedScope.NONE)
        assertEquals(listOf("system", "com.z.z"), open.map { it.entry.packageName })
    }

    @Test fun scopeBackupRoundTripAndWrongModule() = runBlocking {
        val fw = FakeFramework()
        val module = fw.modules().getOrThrow()[0].packageName
        fw.setScope(module, listOf(ScopeEntry.FRAMEWORK, ScopeEntry("com.q.r", 0)))
        val b = VectorBackup(fw)
        val text = b.backupScope(module).getOrThrow()
        fw.setScope(module, emptyList())
        assertTrue(b.restoreScope(module, text).isOk)
        assertEquals(listOf(ScopeEntry.FRAMEWORK, ScopeEntry("com.q.r", 0)), fw.scope(module).getOrThrow())
        val other = fw.modules().getOrThrow()[1].packageName
        assertTrue((b.restoreScope(other, text) as Outcome.Err).error is OpError.InvalidInput)
        assertTrue((b.restoreScope(module, "nope") as Outcome.Err).error is OpError.BadOutput)
    }

    @Test fun wholeSetBackupRoundTrip() = runBlocking {
        val fw = FakeFramework()
        val b = VectorBackup(fw)
        val mods = fw.modules().getOrThrow()
        val first = mods[0]
        fw.setScope(first.packageName, listOf(ScopeEntry("com.q.r", 0)))
        val text = b.backupAll(123).getOrThrow()
        val before = mods.map { it.packageName to it.enabled }
        fw.setModulesEnabled(listOf(first.packageName), !first.enabled)
        fw.setScope(first.packageName, emptyList())
        val rep = b.restoreAll(text).getOrThrow()
        assertEquals(mods.size, rep.restored)
        assertEquals(before, fw.modules().getOrThrow().map { it.packageName to it.enabled })
        assertEquals(listOf(ScopeEntry("com.q.r", 0)), fw.scope(first.packageName).getOrThrow())
        assertTrue((b.restoreAll("{}") as Outcome.Err).error is OpError.BadOutput)
    }

    @Test fun staticScopeLocksRecommendedAndIsDroppedWhenEmpty() {
        val path = apk(
            "META-INF/xposed/java_init.list" to "x",
            "META-INF/xposed/module.prop" to "staticScope=true",
            "META-INF/xposed/scope.list" to "com.a.b\n",
        )
        val m = ModuleInspector.inspect(emptyMap(), listOf(path), "", res)
        assertTrue(m.recommendedScope.staticScope)
        assertEquals(listOf("com.a.b"), ScopePicker.rows(listOf("com.a.b", "com.z.z"), emptyList(), m.recommendedScope).drop(1).map { it.entry.packageName })
        val legacy = ModuleInspector.inspect(mapOf("xposedminversion" to 93, "xposedscope" to "com.a.b"), emptyList(), "", res)
        assertFalse(legacy.recommendedScope.staticScope)
    }
}
