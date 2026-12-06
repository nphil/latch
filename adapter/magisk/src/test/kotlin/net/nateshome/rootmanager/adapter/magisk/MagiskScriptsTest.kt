package net.nateshome.rootmanager.adapter.magisk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.InstallMethod
import net.nateshome.rootmanager.core.engine.BackupState
import net.nateshome.rootmanager.core.engine.BootImage
import net.nateshome.rootmanager.core.engine.InstallOptions
import net.nateshome.rootmanager.core.engine.WriteKind
import net.nateshome.rootmanager.core.engine.WritePlan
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
        MagiskScripts(shell, work, abis, Dispatchers.Unconfined)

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

    private fun backup() = inWork(MagiskScripts.BACKUP_SCRIPT)
    private fun dt(slot: String) = inWork("(SLOT=$slot\n${MagiskScripts.DT_SCRIPT})")
    private val activeSlot get() = inWork("([ -x /data/adb/bootctl ] && /data/adb/bootctl get-active-boot-slot)")
    private val noBackup = BackupState(present = false)

    private fun img(partition: String, slot: String) = BootImage(partition, "/dev/block/by-name/$partition", slot)
    private fun planOf(kind: WriteKind, vararg images: BootImage) = WritePlan(kind, images.toList(), noBackup)

    /** The device, the target lookup and the backup read every plan makes. */
    private fun answerPlan(slot: String = "_b", dev: String = "/dev/block/by-name/init_boot$slot", recovery: Boolean = false) {
        shell.reply(probe(), device(slot = slot))
        shell.reply(find(slot, recovery = recovery), dev)
        shell.reply(backup(), "SHA1=\nBACKUP=absent")
    }

    private val out get() = File(tmp.root, "exports/patched-1.img").path
    private fun export() = inWork(*MagiskScripts.exportLines(out, work.path, "$install/new-boot.img"))

    private fun List<ShellEvent>.text() = filterIsInstance<ShellEvent.Line>().map { it.text }
    private fun List<ShellEvent>.exit() = (last() as ShellEvent.Exit).code

    // ---- patch an image file (no partition is written) ----

    @Test fun patchingAFileRunsOnlyThePatchScriptAndHandsTheResultToTheAppFolder() = runBlocking {
        shell.reply(probe(), device())
        val img = "/data/user/0/app/cache/boot.img"
        shell.reply(inWork("echo '- Copying image to cache'", "cp -f '$img' '$install/boot.img'"), "- Copying image to cache")
        shell.reply(patch("$install/boot.img"), "- Patching")
        shell.reply(export(), "")
        shell.reply(inWork("rm -f '$install/boot.img'"), "")

        val events = scripts.install(InstallOptions(InstallMethod.PATCH_FILE, apk.path, img, keepVerity = true, keepForceEncrypt = true, outputPath = out)).toList()

        assertEquals(0, events.exit())
        assertEquals(
            prep() + listOf(
                probe(),
                inWork("echo '- Copying image to cache'", "cp -f '$img' '$install/boot.img'"),
                patch("$install/boot.img"),
                export(),
                inWork("rm -f '$install/boot.img'"),
                cleanup,
            ),
            shell.commands,
        )
        assertTrue(shell.commands.none { it.contains("direct_install") || it.contains("restore_imgs") })
    }

    @Test fun theExportNeverFollowsALinkOrReplacesAnything() {
        val lines = MagiskScripts.exportLines("/data/user/0/app/files/exports/p.img", "/data/user/0/app/files/magisk", "/w/new-boot.img").joinToString("\n")
        assertTrue("noclobber (O_EXCL) create", "(set -C; cat '/w/new-boot.img' > \"\$OUT\")" in lines)
        assertTrue("refuses an existing path or link", "[ -e \"\$OUT\" ] || [ -L \"\$OUT\" ]" in lines)
        assertTrue("refuses a linked or foreign folder", "[ -L \"\$DIR\" ]" in lines && "stat -c %u" in lines)
        assertTrue("no force copy", "cp " !in lines && " -f " !in lines)
        assertTrue("handed to the app user, private", "chown" in lines && "chmod 600" in lines)
    }

    @Test fun anOutputOutsideTheAppFolderIsRefusedBeforeAnyCommand() = runBlocking {
        for (bad in listOf(
            "/storage/emulated/0/Download/magisk_patched.img", "/sdcard/x.img", "${tmp.root}/../x.img", "${work.path}/install/x.img",
            "${tmp.root}/exports/it's.img",
        )) {
            val events = scripts.install(InstallOptions(InstallMethod.PATCH_FILE, apk.path, "/x/boot.img", outputPath = bad)).toList()
            assertEquals(bad, 1, events.exit())
        }
        val none = scripts.install(InstallOptions(InstallMethod.PATCH_FILE, apk.path, "/x/boot.img")).toList()
        assertEquals(1, none.exit())
        // Only the app's own work folder is cleared; no probe, no patch, no write ran.
        assertTrue(shell.commands.all { it == cleanup })
    }

    @Test fun aFailedExportIsAFailureAndLeavesNoOutputClaim() = runBlocking {
        shell.reply(probe(), device())
        shell.reply(inWork("echo '- Copying image to cache'", "cp -f '/x/boot.img' '$install/boot.img'"), "")
        shell.reply(patch("$install/boot.img"), "")
        shell.reply(export(), "", exitCode = 1, stderr = "! The output file already exists")

        val events = scripts.install(InstallOptions(InstallMethod.PATCH_FILE, apk.path, "/x/boot.img", keepVerity = true, keepForceEncrypt = true, outputPath = out)).toList()

        assertEquals(1, events.exit())
        assertTrue(events.text().none { it.contains("image is ready") })
    }

    @Test fun aFailedPatchGivesNoOutputAndAFailureExit() = runBlocking {
        shell.reply(probe(), device())
        shell.reply(inWork("echo '- Copying image to cache'", "cp -f '/x/boot.img' '$install/boot.img'"), "")
        shell.reply(patch("$install/boot.img"), "! Unable to unpack boot image", exitCode = 1)

        val events = scripts.install(InstallOptions(InstallMethod.PATCH_FILE, apk.path, "/x/boot.img", keepVerity = true, keepForceEncrypt = true, outputPath = out)).toList()

        assertEquals(1, events.exit())
        assertTrue(shell.commands.none { it.contains("new-boot.img") })
        assertEquals(cleanup, shell.commands.last())
    }

    // ---- direct install and inactive slot (the partition writes) ----

    @Test fun directInstallNamesTheResolvedPartitionAndInstallsToIt() = runBlocking {
        val dev = "/dev/block/by-name/init_boot_b"
        answerPlan()
        shell.reply(patch(dev), "- Patching")
        shell.reply(inWork("direct_install '$install' '$dev'"), "- Flashing")

        val events = scripts.install(InstallOptions(InstallMethod.DIRECT, apk.path, keepVerity = true, keepForceEncrypt = true, expected = planOf(WriteKind.DIRECT, img("init_boot_b", "_b")))).toList()

        assertEquals(0, events.exit())
        assertEquals(
            prep() + listOf(probe(), find("_b"), backup(), patch(dev), inWork("direct_install '$install' '$dev'"), cleanup),
            shell.commands,
        )
        assertTrue(events.text().contains("- Target image: $dev"))
    }

    @Test fun theConfirmedFlagsAndTheVerifiedPackageDecideTheTarget() = runBlocking {
        // Recovery mode chosen: the install would write the recovery partition, not boot. The plan must say so.
        val rec = "/dev/block/by-name/recovery_b"
        shell.reply(probe(), device())
        shell.reply(find("_b", recovery = true), rec)
        shell.reply(backup(), "SHA1=\nBACKUP=absent")

        val plan = (scripts.planWrite(WriteKind.DIRECT, apk.path, recoveryMode = true) as Outcome.Ok).value

        assertEquals(listOf(BootImage("recovery_b", rec, "_b")), plan.images)
        // Planned with the unpacked package (its scripts), never the installed ones, and nothing was written.
        assertTrue(shell.commands.none { it.contains("/data/adb/magisk") || it.contains("direct_install") || it.contains("boot_patch") })
        assertEquals(prep() + listOf(probe(), find("_b", recovery = true), backup(), cleanup), shell.commands)
    }

    @Test fun anInstallWhoseTargetChangedSinceConfirmationWritesNothing() = runBlocking {
        // Confirmed: boot_b. With the recovery switch and the downloaded scripts the target is recovery_b.
        shell.reply(probe(), device())
        shell.reply(find("_b", recovery = true), "/dev/block/by-name/recovery_b")
        shell.reply(backup(), "")

        val events = scripts.install(InstallOptions(InstallMethod.DIRECT, apk.path, recoveryMode = true, expected = planOf(WriteKind.DIRECT, img("boot_b", "_b")))).toList()

        assertTrue(events.exit() != 0)
        assertTrue(events.text().any { it.contains("not what was confirmed") })
        assertTrue(shell.commands.none { it.contains("boot_patch") || it.contains("direct_install") })
    }

    @Test fun aWriteWithoutAConfirmedPlanIsRefused() = runBlocking {
        answerPlan()
        for (flow in listOf(
            scripts.install(InstallOptions(InstallMethod.DIRECT, apk.path)),
            scripts.install(InstallOptions(InstallMethod.INACTIVE_SLOT, apk.path)),
        )) {
            assertTrue(flow.toList().exit() != 0)
        }
        assertTrue(shell.commands.none { it.contains("boot_patch") || it.contains("direct_install") || it.contains("post_ota") })
    }

    @Test fun directInstallStopsBeforeTheWriteWhenPatchingFails() = runBlocking {
        val dev = "/dev/block/by-name/boot_b"
        answerPlan(dev = dev)
        shell.reply(patch(dev), "! failed", exitCode = 1)

        val events = scripts.install(InstallOptions(InstallMethod.DIRECT, apk.path, keepVerity = true, keepForceEncrypt = true, expected = planOf(WriteKind.DIRECT, img("boot_b", "_b")))).toList()

        assertEquals(1, events.exit())
        assertTrue(shell.commands.none { it.contains("direct_install") })
    }

    @Test fun directInstallRefusesATargetThatIsNotABlockDevicePath() = runBlocking {
        shell.reply(probe(), device())
        shell.reply(find("_b"), "/data/local/tmp/boot; reboot")

        val events = scripts.install(InstallOptions(InstallMethod.DIRECT, apk.path, expected = planOf(WriteKind.DIRECT, img("boot_b", "_b")))).toList()

        assertTrue(events.exit() != 0)
        assertTrue(shell.commands.none { it.contains("direct_install") || it.contains("boot_patch") })
    }

    @Test fun inactiveSlotInstallTargetsTheOtherSlotAndSaysTheSlotWasActivated() = runBlocking {
        val dev = "/dev/block/by-name/init_boot_a"
        shell.reply(probe(), device(slot = "_b"))
        shell.reply(find("_a"), dev)
        shell.reply(backup(), "")
        shell.reply(patch(dev), "")
        shell.reply(inWork("direct_install '$install' '$dev'"), "")
        shell.reply(inWork("post_ota"), "")
        shell.reply(activeSlot, "0")

        val events = scripts.install(InstallOptions(InstallMethod.INACTIVE_SLOT, apk.path, keepVerity = true, keepForceEncrypt = true, expected = planOf(WriteKind.INACTIVE_SLOT, img("init_boot_a", "_a")))).toList()

        assertEquals(0, events.exit())
        assertEquals(
            prep() + listOf(probe(), find("_a"), backup(), patch(dev), inWork("direct_install '$install' '$dev'"), inWork("post_ota"), activeSlot, cleanup),
            shell.commands,
        )
        assertTrue(events.text().contains("- Image written to init_boot_a"))
        assertTrue(events.text().contains("- Next boot is slot a"))
    }

    @Test fun anImageWrittenToTheOtherSlotWithoutActivationIsReportedAsExactlyThatAndNeverRetried() = runBlocking {
        val dev = "/dev/block/by-name/init_boot_a"
        shell.reply(probe(), device(slot = "_b"))
        shell.reply(find("_a"), dev)
        shell.reply(backup(), "")
        shell.reply(patch(dev), "")
        shell.reply(inWork("direct_install '$install' '$dev'"), "")
        shell.reply(inWork("post_ota"), "")
        // post_ota returns 0 even when it did nothing (no boot control HAL); the read-back is the truth.
        shell.reply(activeSlot, "", exitCode = 1)

        val events = scripts.install(InstallOptions(InstallMethod.INACTIVE_SLOT, apk.path, keepVerity = true, keepForceEncrypt = true, expected = planOf(WriteKind.INACTIVE_SLOT, img("init_boot_a", "_a")))).toList()

        assertEquals(WritePlan.EXIT_SLOT_NOT_ACTIVATED, events.exit())
        assertTrue(events.text().contains("- Image written to init_boot_a"))
        assertTrue(events.filterIsInstance<ShellEvent.Line>().any { it.isError && it.text.contains("written") && it.text.contains("not made the next boot slot") })
        assertTrue(events.text().contains("! Image written, slot not activated"))
        assertTrue(events.text().none { it.contains("All done") || it.contains("Next reboot will boot") })
        assertEquals(1, shell.commands.count { it.contains("direct_install") })
        assertEquals(1, shell.commands.count { it.contains("post_ota") })
    }

    @Test fun aSlotReadBackThatDisagreesIsNotActivation() = runBlocking {
        val dev = "/dev/block/by-name/init_boot_a"
        shell.reply(probe(), device(slot = "_b"))
        shell.reply(find("_a"), dev)
        shell.reply(backup(), "")
        shell.reply(patch(dev), "")
        shell.reply(inWork("direct_install '$install' '$dev'"), "")
        shell.reply(inWork("post_ota"), "")
        shell.reply(activeSlot, "1")

        val events = scripts.install(InstallOptions(InstallMethod.INACTIVE_SLOT, apk.path, keepVerity = true, keepForceEncrypt = true, expected = planOf(WriteKind.INACTIVE_SLOT, img("init_boot_a", "_a")))).toList()

        assertEquals(WritePlan.EXIT_SLOT_NOT_ACTIVATED, events.exit())
    }

    @Test fun inactiveSlotInstallRefusesADeviceWithoutASecondSlot() = runBlocking {
        shell.reply(probe(), device(slot = "", ab = false))

        val events = scripts.install(InstallOptions(InstallMethod.INACTIVE_SLOT, apk.path, expected = planOf(WriteKind.INACTIVE_SLOT, img("boot_a", "_a")))).toList()

        assertEquals(1, events.exit())
        assertTrue(shell.commands.none { it.contains("find_boot_image") || it.contains("direct_install") })
    }

    @Test fun anUnreadableDeviceProbeStopsTheFlowBeforeAnyWrite() = runBlocking {
        shell.reply(probe(), "nonsense", exitCode = 1)

        val events = scripts.install(InstallOptions(InstallMethod.DIRECT, apk.path, expected = planOf(WriteKind.DIRECT, img("boot_b", "_b")))).toList()

        assertTrue(events.exit() != 0)
        assertEquals(prep() + listOf(probe(), cleanup), shell.commands)
    }

    // ---- restore, uninstall, fix environment ----

    @Test fun restoreRunsRestoreImgsOnTheActivePartition() = runBlocking {
        val dev = "/dev/block/by-name/init_boot_b"
        answerPlan()
        shell.reply(inWork("restore_imgs '$dev'"), "- Restoring stock boot image")

        val events = scripts.restore(apk.path, planOf(WriteKind.RESTORE, img("init_boot_b", "_b"))).toList()

        assertEquals(0, events.exit())
        assertEquals(prep() + listOf(probe(), find("_b"), backup(), inWork("restore_imgs '$dev'"), cleanup), shell.commands)
    }

    @Test fun restoreWritesNothingWhenThePartitionIsNotTheConfirmedOne() = runBlocking {
        answerPlan()

        val events = scripts.restore(apk.path, planOf(WriteKind.RESTORE, img("init_boot_a", "_a"))).toList()

        assertTrue(events.exit() != 0)
        assertTrue(shell.commands.none { it.contains("restore_imgs") })
    }

    @Test fun uninstallRunsTheOfficialUninstallerAndNeverRemovesTheApp() = runBlocking {
        answerPlan()
        shell.reply(dt("_b"), "SCOPE=done")
        shell.reply(inWork("run_uninstaller '${apk.path}'"), "- Removing modules")

        val events = scripts.uninstall(apk.path, planOf(WriteKind.UNINSTALL, img("init_boot_b", "_b"))).toList()

        assertEquals(0, events.exit())
        assertEquals(prep() + listOf(probe(), find("_b"), dt("_b"), backup(), inWork("run_uninstaller '${apk.path}'"), cleanup), shell.commands)
        assertTrue(shell.commands.none { it.contains("pm uninstall") })
    }

    @Test fun theUninstallPlanListsTheDtbPartitionsTheUninstallerWouldRestore() = runBlocking {
        answerPlan()
        shell.reply(dt("_b"), "DTPART=dtbo|/dev/block/by-name/dtbo_b\nDTPART=dtb|/dev/block/sda12\nSCOPE=done")

        val plan = (scripts.planWrite(WriteKind.UNINSTALL, apk.path, recoveryMode = false) as Outcome.Ok).value

        assertEquals(listOf("init_boot_b", "dtbo_b", "dtb_b"), plan.images.map { it.partition })
        assertEquals("/dev/block/sda12", plan.images[2].device)
        assertEquals(listOf("dtbo_b", "dtb_b"), plan.others.map { it.partition })
    }

    @Test fun anUninstallConfirmedWithoutTheDtbPartitionsIsRefusedWhenItWouldWriteThem() = runBlocking {
        answerPlan()
        shell.reply(dt("_b"), "DTPART=dtbo|/dev/block/by-name/dtbo_b\nSCOPE=done")

        val events = scripts.uninstall(apk.path, planOf(WriteKind.UNINSTALL, img("init_boot_b", "_b"))).toList()

        assertTrue(events.exit() != 0)
        assertTrue(shell.commands.none { it.contains("run_uninstaller") })
    }

    @Test fun anUninstallScopeThatCannotBeEstablishedIsRefused() = runBlocking {
        answerPlan()
        shell.reply(dt("_b"), "DTPART=dtbo|/dev/block/by-name/dtbo_b")   // no SCOPE=done: the lookup did not finish

        val plan = scripts.planWrite(WriteKind.UNINSTALL, apk.path, recoveryMode = false)
        assertTrue(plan is Outcome.Err)

        shell.clearCommands()
        val events = scripts.uninstall(apk.path, planOf(WriteKind.UNINSTALL, img("init_boot_b", "_b"))).toList()
        assertTrue(events.exit() != 0)
        assertTrue(shell.commands.none { it.contains("run_uninstaller") })
    }

    @Test fun aDtbPartitionWithAnUnsafeNameOrDeviceIsRefused() = runBlocking {
        answerPlan()
        shell.reply(dt("_b"), "DTPART=dtbo|/data/local/tmp/x\nSCOPE=done")
        assertTrue(scripts.planWrite(WriteKind.UNINSTALL, apk.path, recoveryMode = false) is Outcome.Err)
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
        val events = scripts.uninstall(File(tmp.root, "missing.apk").path, planOf(WriteKind.UNINSTALL, img("boot_b", "_b"))).toList()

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
        val bad = engine.install(InstallOptions(InstallMethod.PATCH_FILE, apk.path, "/sdcard/../data/boot.img", outputPath = out)).toList()
        val rel = engine.restoreStock("Magisk.apk", planOf(WriteKind.RESTORE, img("boot_b", "_b"))).toList()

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
