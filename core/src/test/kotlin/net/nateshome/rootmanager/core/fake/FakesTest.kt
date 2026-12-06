package net.nateshome.rootmanager.core.fake

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.InstallMethod
import net.nateshome.rootmanager.core.engine.InstallOptions
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.BackupState
import net.nateshome.rootmanager.core.engine.BootImage
import net.nateshome.rootmanager.core.engine.WriteKind
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.xposed.ConfigKey
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakesTest {
    private fun <T> Outcome<T>.err(): OpError = (this as Outcome.Err).error

    @Test fun engineStartsAsMagisk31WithFiveModules() = runBlocking {
        val e = FakeEngine()
        val s = e.status().getOrThrow()
        assertTrue(s.installed && s.zygisk && s.ramdisk)
        assertEquals("31.1", s.version)
        assertEquals(31100, s.versionCode)
        val modules = e.modules().getOrThrow()
        assertEquals(5, modules.size)
        assertEquals(setOf("AshLooper", "encore", "qs_icon_fix", "stevenblock", "zygisk_vector"), modules.map { it.id }.toSet())
        assertTrue(modules.any { it.hasAction } && modules.any { it.hasWebUi } && modules.any { !it.enabled })
        assertTrue(e.grants().getOrThrow().size >= 5)
    }

    @Test fun grantChangesStick() = runBlocking {
        val e = FakeEngine()
        assertTrue(e.setGrant(Grant(10999, listOf("com.example.new"), Policy.ALLOW, until = 123)).isOk)
        assertEquals(Policy.ALLOW, e.grants().getOrThrow().first { it.uid == 10999 }.policy)
        assertTrue(e.setGrant(Grant(10999, listOf("com.example.new"), Policy.DENY)).isOk)
        assertEquals(1, e.grants().getOrThrow().count { it.uid == 10999 })
        assertTrue(e.revokeGrant(10999).isOk)
        assertTrue(e.grants().getOrThrow().none { it.uid == 10999 })
        assertTrue(e.revokeGrant(10999).err() is OpError.Failed)
    }

    @Test fun missingCapabilityReturnsUnsupportedNotACrash() = runBlocking {
        val e = FakeEngine(capabilities = setOf(Capability.MODULES))
        assertTrue(e.grants().err() is OpError.Unsupported)
        assertTrue(e.denyList().err() is OpError.Unsupported)
        assertTrue(e.setSetting(SettingKey.ZYGISK, 0).err() is OpError.Unsupported)
        assertTrue(e.reboot(RebootTarget.SOFT).err() is OpError.Unsupported)
        assertTrue(e.reboot(RebootTarget.SYSTEM).isOk)
        assertTrue(e.modules().isOk)
        val events = e.runAction("encore").toList()
        assertTrue((events.last() as ShellEvent.Exit).code != 0)
    }

    @Test fun inputIsValidatedLikeTheRealThing() = runBlocking {
        val e = FakeEngine()
        assertTrue(e.setModuleEnabled("a; reboot", false).err() is OpError.InvalidInput)
        assertTrue(e.addDeny(DenyEntry("bad name", "x")).err() is OpError.InvalidInput)
        assertTrue(e.setSetting("a b", 1).err() is OpError.InvalidInput)
        assertTrue(e.setModuleEnabled("nosuchmodule", false).err() is OpError.Failed)
        assertEquals((e.runAction("a; id").toList().last() as ShellEvent.Exit).code, 1)
        assertTrue(e.operations.isEmpty())
    }

    @Test fun moduleToggleRemoveAndZygiskSettingUpdateState() = runBlocking {
        val e = FakeEngine()
        e.setModuleEnabled("encore", false)
        e.setModuleRemoved("stevenblock", true)
        e.setSetting(SettingKey.ZYGISK, 0)
        e.setDenylistEnforced(true)
        val m = e.modules().getOrThrow().associateBy { it.id }
        assertFalse(m.getValue("encore").enabled)
        assertTrue(m.getValue("stevenblock").pendingRemove)
        val s = e.status().getOrThrow()
        assertFalse(s.zygisk)
        assertTrue(s.denylistEnforced)
        assertEquals(0, e.settings().getOrThrow()[SettingKey.ZYGISK])
    }

    @Test fun consolesEndWithExactlyOneExit() = runBlocking {
        val e = FakeEngine()
        val a = e.runAction("encore").toList()
        assertEquals(1, a.count { it is ShellEvent.Exit })
        assertTrue(a.last() is ShellEvent.Exit)
        assertEquals(0, (a.last() as ShellEvent.Exit).code)
        val noAction = e.runAction("qs_icon_fix").toList()
        assertEquals(1, (noAction.last() as ShellEvent.Exit).code)
        val plan = e.planWrite(WriteKind.DIRECT, "/sdcard/Magisk.apk", false).getOrThrow()
        val install = e.install(InstallOptions(InstallMethod.DIRECT, "/sdcard/Magisk.apk", expected = plan)).toList()
        assertEquals(0, (install.last() as ShellEvent.Exit).code)
        assertTrue(InstallMethod.DIRECT.writesBootImage && !InstallMethod.PATCH_FILE.writesBootImage)
    }

    @Test fun aWriteRunsOnlyWithThePlanThatWasConfirmed() = runBlocking {
        val e = FakeEngine(uninstallExtras = listOf(BootImage("dtbo_b", "/dev/block/by-name/dtbo_b", "_b")))
        val direct = e.planWrite(WriteKind.DIRECT, "/f.zip", false).getOrThrow()
        val uninstall = e.planWrite(WriteKind.UNINSTALL, "/f.zip", false).getOrThrow()
        assertEquals(listOf("dtbo_b"), uninstall.others.map { it.partition })
        assertTrue(direct.others.isEmpty())
        assertFalse(direct.sameWrites(uninstall))
        assertTrue(direct.sameWrites(direct.copy(backup = BackupState(present = false))))

        fun exit(flow: kotlinx.coroutines.flow.Flow<ShellEvent>) = runBlocking { (flow.toList().last() as ShellEvent.Exit).code }
        assertEquals(1, exit(e.install(InstallOptions(InstallMethod.DIRECT, "/f.zip"))))
        assertEquals(1, exit(e.install(InstallOptions(InstallMethod.DIRECT, "/f.zip", expected = uninstall))))
        assertEquals(1, exit(e.uninstall("/f.zip", direct)))
        assertEquals(0, exit(e.uninstall("/f.zip", uninstall)))
        assertEquals(1, exit(e.restoreStock("/f.zip", uninstall)))
    }

    @Test fun aPatchWritesOnlyToANewFile() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("fk").toFile()
        try {
            val out = java.io.File(dir, "p.img")
            val opts = InstallOptions(InstallMethod.PATCH_FILE, "/f.zip", "/x/boot.img", outputPath = out.path)
            assertEquals(0, (FakeEngine().install(opts).toList().last() as ShellEvent.Exit).code)
            assertTrue(out.isFile)
            assertEquals(1, (FakeEngine().install(opts).toList().last() as ShellEvent.Exit).code)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun refusedAttemptsAreDelivered() = runBlocking {
        val e = FakeEngine()
        val flow = e.refusedAttempts()
        // UNDISPATCHED: the collector is subscribed before emitRefused runs.
        val pending = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { flow.first() }
        e.emitRefused(10357)
        assertEquals(10357, pending.await().uid)
    }

    @Test fun frameworkStartsAsVector22() = runBlocking {
        val f = FakeFramework()
        val s = f.status().getOrThrow()
        assertEquals("2.2", s.version)
        assertEquals(6, s.enabledModules)
        assertEquals(8, f.modules().getOrThrow().size)
        assertTrue(f.scope("com.example.app2").getOrThrow().any { it.isFramework })
        assertTrue(f.scope("com.example.app1").getOrThrow().isEmpty())
    }

    @Test fun frameworkEnableDisableAndScopeEdits() = runBlocking {
        val f = FakeFramework()
        assertTrue(f.setModulesEnabled(listOf("com.example.app1", "com.example.app7"), true).isOk)
        assertEquals(8, f.status().getOrThrow().enabledModules)
        f.addScope("com.example.app1", listOf(ScopeEntry("com.android.phone"), ScopeEntry("com.android.phone")))
        f.addScope("com.example.app1", listOf(ScopeEntry("com.android.phone"), ScopeEntry("com.android.settings", 10)))
        assertEquals(2, f.scope("com.example.app1").getOrThrow().size)
        f.removeScope("com.example.app1", listOf(ScopeEntry("com.android.phone")))
        assertEquals(listOf(ScopeEntry("com.android.settings", 10)), f.scope("com.example.app1").getOrThrow())
        f.setScope("com.example.app1", listOf(ScopeEntry.FRAMEWORK))
        assertEquals(listOf(ScopeEntry.FRAMEWORK), f.scope("com.example.app1").getOrThrow())
        assertTrue(f.setConfig(ConfigKey.VERBOSE_LOG, false).isOk)
        assertEquals(false, f.config(ConfigKey.VERBOSE_LOG).getOrThrow())
    }

    @Test fun frameworkRejectsBadTargetsAndMissingCapabilities() = runBlocking {
        val f = FakeFramework()
        assertTrue(f.addScope("com.example.app1", listOf(ScopeEntry("x; id"))).err() is OpError.InvalidInput)
        assertTrue(f.addScope("com.example.app1", listOf(ScopeEntry("com.a.b", -1))).err() is OpError.InvalidInput)
        assertTrue(f.setModulesEnabled(listOf("nope"), true).err() is OpError.InvalidInput)
        assertTrue(f.setModulesEnabled(listOf("com.not.installed"), true).err() is OpError.Failed)
        val limited = FakeFramework(capabilities = setOf(FrameworkCapability.MODULES, FrameworkCapability.SCOPE))
        assertTrue(limited.addScope("com.example.app1", listOf(ScopeEntry.FRAMEWORK)).err() is OpError.Unsupported)
        assertTrue(limited.config(ConfigKey.VERBOSE_LOG).err() is OpError.Unsupported)
        assertTrue(limited.resetDatabase().err() is OpError.Unsupported)
        assertTrue(limited.followLog(net.nateshome.rootmanager.core.xposed.LogKind.MODULES).toList().last() is ShellEvent.Exit)
    }
}
