package net.nateshome.rootmanager.adapter.magisk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.InstallMethod
import net.nateshome.rootmanager.core.engine.InstallOptions
import net.nateshome.rootmanager.core.shell.FakeShell
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.ShellEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Every flow is replayed through [FakeShell]: exact command strings, no real boot image work. */
class MagiskScriptsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val shell = FakeShell()
    private lateinit var work: File
    private lateinit var apk: File
    private lateinit var scripts: MagiskScripts

    private val install get() = File(work, "install").path
    private val app get() = File(work, "app").path

    @Before fun setUp() {
        work = File(tmp.root, "magisk")
        apk = File(tmp.root, "Magisk-v31.1.apk").also { buildApk(it) }
        scripts = newScripts(listOf("arm64-v8a", "armeabi-v7a"))
    }

    private fun newScripts(abis: List<String>) =
        MagiskScripts(shell, work, abis, "/storage/emulated/0/Download", { "AbC12" }, Dispatchers.Unconfined)

    private fun buildApk(file: File) {
        ZipOutputStream(file.outputStream()).use { z ->
            fun put(name: String, text: String) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
            for (bin in listOf("magisk", "magiskboot", "magiskinit", "magiskpolicy", "busybox", "init-ld", "bootctl")) {
                put("lib/arm64-v8a/lib$bin.so", "arm64 $bin")
                put("lib/armeabi-v7a/lib$bin.so", "arm32 $bin")
            }
            put("lib/x86_64/libmagisk.so", "x86_64 magisk")
            put("lib/arm64-v8a/lib../../evil.so", "evil")
            put("assets/../evil.sh", "evil")
            put("assets/util_functions.sh", "MAGISK_VER='31.1'\nMAGISK_VER_CODE=31100\n")
            for (s in listOf("boot_patch.sh", "addon.d.sh", "app_functions.sh", "uninstaller.sh", "module_installer.sh")) {
                put("assets/$s", "# $s")
            }
            put("assets/stub.apk", "not extracted")
        }
    }

    // Mirrors the production prelude on purpose: the exact command is the contract.
    private fun cmd(busybox: String, sources: List<String>, vararg body: String) =
        "ASH_STANDALONE=1 " + Quote.command(
            busybox, "sh", "-c",
            "export MAGISKTMP=\$(magisk --path 2>/dev/null)\nexport BOOTMODE=true\n" +
                sources.joinToString("") { ". '$it'\n" } + body.joinToString("\n"),
        )

    private fun inWork(vararg body: String) =
        cmd("$install/busybox", listOf("$app/app_functions.sh", "$install/util_functions.sh"), *body)

    private fun installed(vararg body: String) =
        cmd("/data/adb/magisk/busybox", listOf("/data/adb/magisk/util_functions.sh"), *body)

    private fun probe(inWorkDir: Boolean = true) =
        if (inWorkDir) inWork(MagiskScripts.PROBE_SCRIPT) else installed(MagiskScripts.PROBE_SCRIPT)

    private fun find(slot: String, inWorkDir: Boolean = true, recovery: Boolean = false) =
        "(RECOVERYMODE=$recovery VENDORBOOT=false SLOT=$slot find_boot_image; echo \$BOOTIMAGE)".let {
            if (inWorkDir) inWork(it) else installed(it)
        }

    private fun device(slot: String = "_b", ab: Boolean = true) = """
        SLOT=$slot
        SYSTEM_AS_ROOT=true
        ISAB=$ab
        PATCHVBMETAFLAG=false
        LEGACYSAR=false
        RECOVERYMODE=false
        KEEPVERITY=true
        KEEPFORCEENCRYPT=true
        VENDORBOOT=false
    """.trimIndent()

    private fun prep() = listOf("rm -rf '${work.path}'", "chmod -R 755 '${work.path}'")
    private val cleanup get() = "rm -rf '${work.path}'"

    private fun patch(image: String, keepVerity: Boolean = true, keepEnc: Boolean = true) = inWork(
        "cd '$install'",
        "KEEPFORCEENCRYPT=$keepEnc KEEPVERITY=$keepVerity PATCHVBMETAFLAG=false RECOVERYMODE=false LEGACYSAR=false " +
            "sh boot_patch.sh '$image'",
        "RES=\$?",
        "./magiskboot cleanup",
        "cd /",
        "exit \$RES",
    )

    private fun List<ShellEvent>.text() = filterIsInstance<ShellEvent.Line>().map { it.text }
    private fun List<ShellEvent>.exit() = (last() as ShellEvent.Exit).code

    // ---- patch an image file (no partition is written) ----

    @Test fun patchingAFileRunsOnlyThePatchScriptAndWritesToDownloads() = runBlocking {
        shell.reply(probe(), device())
        val img = "/data/user/0/app/cache/boot.img"
        shell.reply(inWork("echo '- Copying image to cache'", "cp -f '$img' '$install/boot.img'"), "- Copying image to cache")
        shell.reply(patch("$install/boot.img"), "- Patching")
        val out = "/storage/emulated/0/Download/magisk_patched-31100_AbC12.img"
        shell.reply(inWork("mkdir -p '/storage/emulated/0/Download'", "cp -f '$install/new-boot.img' '$out'"), "")
        shell.reply(inWork("rm -f '$install/boot.img'"), "")

        val events = scripts.install(InstallOptions(InstallMethod.PATCH_FILE, apk.path, img, keepVerity = true, keepForceEncrypt = true)).toList()

        assertEquals(0, events.exit())
        assertTrue(events.text().any { it.contains(out) })
        assertEquals(
            prep() + listOf(
                probe(),
                inWork("echo '- Copying image to cache'", "cp -f '$img' '$install/boot.img'"),
                patch("$install/boot.img"),
                inWork("mkdir -p '/storage/emulated/0/Download'", "cp -f '$install/new-boot.img' '$out'"),
                inWork("rm -f '$install/boot.img'"),
                cleanup,
            ),
            shell.commands,
        )
        assertTrue(shell.commands.none { it.contains("direct_install") || it.contains("restore_imgs") })
    }

    @Test fun optionsReachThePatchScript() = runBlocking {
        shell.reply(probe(), device())
        val img = "/sdcard/Download/it's boot.img"
        val copy = inWork("echo '- Copying image to cache'", "cp -f '/sdcard/Download/it'\\''s boot.img' '$install/boot.img'")
        shell.reply(copy, "")
        shell.reply(patch("$install/boot.img", keepVerity = false, keepEnc = false), "")
        shell.reply(inWork("mkdir -p '/storage/emulated/0/Download'", "cp -f '$install/new-boot.img' '/storage/emulated/0/Download/magisk_patched-31100_AbC12.img'"), "")
        shell.reply(inWork("rm -f '$install/boot.img'"), "")

        val events = scripts.install(InstallOptions(InstallMethod.PATCH_FILE, apk.path, img)).toList()

        assertEquals(0, events.exit())
        assertTrue(copy in shell.commands)
    }

    @Test fun aFailedPatchGivesNoOutputAndAFailureExit() = runBlocking {
        shell.reply(probe(), device())
        shell.reply(inWork("echo '- Copying image to cache'", "cp -f '/x/boot.img' '$install/boot.img'"), "")
        shell.reply(patch("$install/boot.img"), "! Unable to unpack boot image", exitCode = 1)

        val events = scripts.install(InstallOptions(InstallMethod.PATCH_FILE, apk.path, "/x/boot.img", keepVerity = true, keepForceEncrypt = true)).toList()

        assertEquals(1, events.exit())
        assertTrue(shell.commands.none { it.contains("new-boot.img") })
        assertEquals(cleanup, shell.commands.last())
    }

    // ---- direct install and inactive slot (the partition writes) ----

    @Test fun directInstallNamesTheResolvedPartitionAndInstallsToIt() = runBlocking {
        val dev = "/dev/block/by-name/init_boot_b"
        shell.reply(probe(), device())
        shell.reply(find("_b"), dev)
        shell.reply(patch(dev), "- Patching")
        shell.reply(inWork("direct_install '$install' '$dev'"), "- Flashing")

        val events = scripts.install(InstallOptions(InstallMethod.DIRECT, apk.path, keepVerity = true, keepForceEncrypt = true)).toList()

        assertEquals(0, events.exit())
        assertEquals(
            prep() + listOf(
                probe(), find("_b"), patch(dev), inWork("direct_install '$install' '$dev'"), cleanup,
            ),
            shell.commands,
        )
        assertTrue(events.text().contains("- Target image: $dev"))
    }

    @Test fun directInstallStopsBeforeTheWriteWhenPatchingFails() = runBlocking {
        val dev = "/dev/block/by-name/boot_b"
        shell.reply(probe(), device())
        shell.reply(find("_b"), dev)
        shell.reply(patch(dev), "! failed", exitCode = 1)

        val events = scripts.install(InstallOptions(InstallMethod.DIRECT, apk.path, keepVerity = true, keepForceEncrypt = true)).toList()

        assertEquals(1, events.exit())
        assertTrue(shell.commands.none { it.contains("direct_install") })
    }

    @Test fun directInstallRefusesATargetThatIsNotABlockDevicePath() = runBlocking {
        shell.reply(probe(), device())
        shell.reply(find("_b"), "/data/local/tmp/boot; reboot")

        val events = scripts.install(InstallOptions(InstallMethod.DIRECT, apk.path)).toList()

        assertTrue(events.exit() != 0)
        assertTrue(shell.commands.none { it.contains("direct_install") || it.contains("boot_patch") })
    }

    @Test fun inactiveSlotInstallTargetsTheOtherSlotAndRunsPostOta() = runBlocking {
        val dev = "/dev/block/by-name/init_boot_a"
        shell.reply(probe(), device(slot = "_b"))
        shell.reply(find("_a"), dev)
        shell.reply(patch(dev), "")
        shell.reply(inWork("direct_install '$install' '$dev'"), "")
        shell.reply(inWork("post_ota"), "")

        val events = scripts.install(InstallOptions(InstallMethod.INACTIVE_SLOT, apk.path, keepVerity = true, keepForceEncrypt = true)).toList()

        assertEquals(0, events.exit())
        assertEquals(
            prep() + listOf(
                probe(), find("_a"), patch(dev), inWork("direct_install '$install' '$dev'"), inWork("post_ota"), cleanup,
            ),
            shell.commands,
        )
        assertTrue(events.text().contains("- Target slot: _a"))
    }

    @Test fun inactiveSlotInstallRefusesADeviceWithoutASecondSlot() = runBlocking {
        shell.reply(probe(), device(slot = "", ab = false))

        val events = scripts.install(InstallOptions(InstallMethod.INACTIVE_SLOT, apk.path)).toList()

        assertEquals(1, events.exit())
        assertTrue(shell.commands.none { it.contains("find_boot_image") || it.contains("direct_install") })
    }

    @Test fun anUnreadableDeviceProbeStopsTheFlowBeforeAnyWrite() = runBlocking {
        shell.reply(probe(), "nonsense", exitCode = 1)

        val events = scripts.install(InstallOptions(InstallMethod.DIRECT, apk.path)).toList()

        assertTrue(events.exit() != 0)
        assertEquals(prep() + listOf(probe(), cleanup), shell.commands)
    }

    // ---- restore, uninstall, fix environment ----

    @Test fun restoreRunsRestoreImgsOnTheActivePartition() = runBlocking {
        val dev = "/dev/block/by-name/init_boot_b"
        shell.reply(probe(), device())
        shell.reply(find("_b"), dev)
        shell.reply(inWork("restore_imgs '$dev'"), "- Restoring stock boot image")

        val events = scripts.restore(apk.path).toList()

        assertEquals(0, events.exit())
        assertEquals(prep() + listOf(probe(), find("_b"), inWork("restore_imgs '$dev'"), cleanup), shell.commands)
    }

    @Test fun uninstallRunsTheOfficialUninstallerAndNeverRemovesTheApp() = runBlocking {
        shell.reply(inWork("run_uninstaller '${apk.path}'"), "- Removing modules")

        val events = scripts.uninstall(apk.path).toList()

        assertEquals(0, events.exit())
        assertEquals(prep() + listOf(inWork("run_uninstaller '${apk.path}'"), cleanup), shell.commands)
        assertTrue(shell.commands.none { it.contains("pm uninstall") })
    }

    @Test fun fixEnvironmentRunsFixEnvOnTheUnpackedBinaries() = runBlocking {
        shell.reply(inWork("fix_env '$install'"), "")

        val events = scripts.fixEnvironment(apk.path).toList()

        assertEquals(0, events.exit())
        assertEquals(prep() + listOf(inWork("fix_env '$install'"), cleanup), shell.commands)
    }

    // ---- boot target (reads only) ----

    @Test fun bootTargetNamesPartitionsAndReadsTheStockBackup() = runBlocking {
        val sha = "5f3c0a1d2e9b8c7a6d5e4f3a2b1c0d9e8f7a6b5c"
        shell.reply(probe(false), device())
        shell.reply(find("_b", false), "/dev/block/by-name/init_boot_b")
        shell.reply(find("_a", false), "/dev/block/by-name/init_boot_a")
        shell.reply(
            installed(MagiskScripts.BACKUP_SCRIPT),
            "SHA1=$sha\nBACKUP=present\nDIR=/data/magisk_backup_$sha\nDIR=/data/magisk_backup_0123abcd",
        )

        val t = (scripts.bootTarget() as Outcome.Ok).value

        assertEquals("init_boot_b", t.active.partition)
        assertEquals("_b", t.active.slot)
        assertEquals("/dev/block/by-name/init_boot_a", t.inactive?.device)
        assertTrue(t.backup.present)
        assertEquals("/data/magisk_backup_$sha", t.backup.location)
        assertEquals(listOf("/data/magisk_backup_$sha", "/data/magisk_backup_0123abcd"), t.backup.others)
        assertTrue(t.defaults.keepVerity)
        assertEquals(4, shell.commands.size)
        assertTrue(shell.commands.none { it.contains("direct_install") || it.contains("restore_imgs") || it.contains("rm ") })
    }

    @Test fun bootTargetReportsNoBackupWhenTheConfigHasNoHash() = runBlocking {
        shell.reply(probe(false), device(slot = "", ab = false))
        shell.reply(find("", false), "/dev/block/by-name/boot")
        shell.reply(installed(MagiskScripts.BACKUP_SCRIPT), "SHA1=\nBACKUP=absent")

        val t = (scripts.bootTarget() as Outcome.Ok).value

        assertNull(t.inactive)
        assertFalse(t.backup.present)
        assertEquals("", t.backup.location)
    }

    // ---- unpacking ----

    @Test fun unpackingTakesOnlyTheAllowlistedEntriesForTheChosenAbi() = runBlocking {
        shell.reply(inWork("fix_env '$install'"), "")
        scripts.fixEnvironment(apk.path).toList()

        val files = File(install).list()!!.toSet()
        assertEquals(
            setOf("busybox", "magisk", "magisk32", "magiskboot", "magiskinit", "magiskpolicy", "init-ld", "bootctl",
                "util_functions.sh", "boot_patch.sh", "addon.d.sh"),
            files,
        )
        assertEquals("arm64 magisk", File(install, "magisk").readText())
        assertEquals("arm32 magisk", File(install, "magisk32").readText())
        assertEquals(setOf("app_functions.sh", "uninstaller.sh", "module_installer.sh"), File(app).list()!!.toSet())
        assertFalse(File(work, "evil.sh").exists() || File(tmp.root, "evil.sh").exists() || File(tmp.root, "evil.so").exists())
        assertTrue(File(install, "busybox").canExecute())
    }

    @Test fun anAbiWithoutBinariesInThePackageFailsBeforeAnyCommandRuns() = runBlocking {
        val events = newScripts(listOf("riscv64")).fixEnvironment(apk.path).toList()

        assertEquals(1, events.exit())
        assertTrue(shell.commands.none { it.contains("fix_env") })
    }

    @Test fun aMissingPackageFailsBeforeAnyCommandRuns() = runBlocking {
        val events = scripts.uninstall(File(tmp.root, "missing.apk").path).toList()

        assertEquals(1, events.exit())
        assertTrue(shell.commands.none { it.contains("run_uninstaller") })
    }

    // ---- engine wiring ----

    @Test fun theEngineOffersTheInstallCapabilitiesOnlyWithTheRunner() {
        val with = MagiskEngine(shell, scripts = scripts)
        val without = MagiskEngine(shell)
        for (c in listOf(Capability.INSTALL_PATCH, Capability.INSTALL_DIRECT, Capability.INSTALL_INACTIVE_SLOT,
            Capability.RESTORE_STOCK, Capability.UNINSTALL, Capability.FIX_ENVIRONMENT)) {
            assertTrue(c in with.capabilities)
            assertFalse(c in without.capabilities)
        }
    }

    @Test fun theEngineRejectsUnsafePathsBeforeAnyCommand() = runBlocking {
        val engine = MagiskEngine(shell, scripts = scripts)
        val bad = engine.install(InstallOptions(InstallMethod.PATCH_FILE, apk.path, "/sdcard/../data/boot.img")).toList()
        val rel = engine.restoreStock("Magisk.apk").toList()

        assertEquals(MagiskEngine.EXIT_INVALID, bad.exit())
        assertEquals(MagiskEngine.EXIT_INVALID, rel.exit())
        assertEquals(emptyList<String>(), shell.commands)
    }

    @Test fun theEngineNeedsRootToReadTheBootTarget() = runBlocking {
        shell.rootAvailable = false
        assertNotNull((MagiskEngine(shell, scripts = scripts).bootTarget() as Outcome.Err))
        assertEquals(emptyList<String>(), shell.commands)
    }

    @Test fun theProbeDoesNotRunMagiskMigrations() {
        assertTrue("mount_partitions" in MagiskScripts.PROBE_SCRIPT)
        assertTrue("get_flags" in MagiskScripts.PROBE_SCRIPT)
        assertFalse("run_migrations" in MagiskScripts.PROBE_SCRIPT)
    }
}
