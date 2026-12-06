package net.nateshome.rootmanager.adapter.magisk

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.BackupState
import net.nateshome.rootmanager.core.engine.BootImage
import net.nateshome.rootmanager.core.engine.BootTarget
import net.nateshome.rootmanager.core.engine.InstallDefaults
import net.nateshome.rootmanager.core.engine.InstallMethod
import net.nateshome.rootmanager.core.engine.InstallOptions
import net.nateshome.rootmanager.core.engine.WriteKind
import net.nateshome.rootmanager.core.engine.WritePlan
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.shell.ShellEvent
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/** Device facts the Magisk app reads before an install (`mount_partitions`, `get_flags`). */
data class MagiskDevice(
    val slot: String,
    val isAb: Boolean,
    val systemAsRoot: Boolean,
    val patchVbmeta: Boolean,
    val legacySar: Boolean,
    val vendorBoot: Boolean,
    val recoveryMode: Boolean,
    val keepVerity: Boolean,
    val keepForceEncrypt: Boolean,
) {
    /** The other slot of an A/B device, or null. */
    val inactiveSlot: String? get() = when (slot) {
        "_a" -> "_b"
        "_b" -> "_a"
        else -> null
    }

    val defaults: InstallDefaults get() = InstallDefaults(keepVerity, keepForceEncrypt, recoveryMode)
}

/**
 * Runs Magisk's own flows from the official, already verified Magisk APK, the way
 * `MagiskInstaller.kt` does: the APK's `lib/<abi>/` libraries and `assets/` scripts are unpacked into a
 * private folder, then `boot_patch.sh`, `direct_install`, `restore_imgs`, `run_uninstaller`,
 * `fix_env` and `post_ota` run in Magisk's busybox shell with `app_functions.sh` and
 * `util_functions.sh` loaded. There is no boot logic of our own here.
 *
 * Nothing in this class writes a partition by itself; [install] with a direct method, [restore]
 * and [uninstall] reach one only through those scripts, and only when the caller invokes them
 * with the plan the user confirmed ([planWrite]): they plan again from the same package and flags
 * and write nothing when the result differs.
 *
 * [workDir] is a private folder (`files/magisk`), emptied after every operation. [abis] is
 * `Build.SUPPORTED_ABIS`. A patched image is written by root to the [InstallOptions.outputPath] the
 * app names, which must be a new file in a folder under the one that holds [workDir]; it is never
 * placed anywhere a user or another app can write.
 */
class MagiskScripts(
    private val shell: RootShell,
    private val workDir: File,
    private val abis: List<String>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val installDir = File(workDir, INSTALL)
    private val appDir = File(workDir, APP)

    // ---- reading --------------------------------------------------------------------------

    /**
     * Where the boot image flows would write, read with Magisk's own `find_boot_image` from the
     * installed `/data/adb/magisk` scripts, plus the stock backup state
     * (`/data/magisk_backup_<sha1>` as `restore_imgs` looks it up). Reads only.
     */
    suspend fun bootTarget(): Outcome<BootTarget> {
        val device = (device(installedEnv) as? Outcome.Ok)?.value
            ?: return Outcome.err(OpError.BadOutput("Could not read the device's boot setup"))
        val active = resolve(installedEnv, device, device.slot)
            ?: return Outcome.err(OpError.Failed("Unable to detect target image"))
        val inactive = device.inactiveSlot?.let { resolve(installedEnv, device, it) }
        return Outcome.ok(BootTarget(active, inactive, backupState(installedEnv), device.defaults))
    }

    /**
     * Everything [kind] would write, planned with the verified [engineZip] (its scripts, not the installed
     * ones) and [recoveryMode]. Reads only; the package is unpacked into [workDir] and removed again.
     * An error means the write set could not be established.
     */
    suspend fun planWrite(kind: WriteKind, engineZip: String, recoveryMode: Boolean): Outcome<WritePlan> {
        if (!busy.compareAndSet(false, true)) return Outcome.err(OpError.Failed("Another Magisk operation is running"))
        val s = Session(FlowCollector { })
        try {
            val plan = if (s.prepare(File(engineZip)) == null) null else s.readDevice()?.let { s.resolvePlan(it, kind, recoveryMode) }
            return plan?.let { Outcome.ok(it) }
                ?: Outcome.err(OpError.Failed(s.lastError?.removePrefix("! ") ?: "Could not tell which partitions would be written"))
        } finally {
            withContext(NonCancellable) { shell.run("rm -rf ${Quote.path(workDir.path)}") }
            busy.set(false)
        }
    }

    /** The device read the Magisk app does before an install: slot, A/B and the default install flags. */
    private suspend fun device(env: Env): Outcome<MagiskDevice> {
        val r = shell.run(command(env, script(env, PROBE_SCRIPT)))
        val device = if (r.isSuccess) parseDevice(r.out) else null
        return device?.let { Outcome.ok(it) }
            ?: Outcome.err(OpError.BadOutput("Could not read the device's boot setup"))
    }

    private suspend fun resolve(env: Env, device: MagiskDevice, slot: String): BootImage? {
        require(SLOT_REGEX.matches(slot)) { "Invalid slot" }
        val r = shell.run(command(env, script(env, "(" + findImage(device.recoveryMode, device.vendorBoot, slot) + ")")))
        val path = r.out.lineSequence().map { it.trim() }.lastOrNull { it.isNotEmpty() }
        if (!r.isSuccess || path == null || !DEVICE_REGEX.matches(path)) return null
        return BootImage(path.substringAfterLast('/'), path, slot)
    }

    private fun findImage(recovery: Boolean, vendorBoot: Boolean, slot: String) =
        "RECOVERYMODE=$recovery VENDORBOOT=$vendorBoot SLOT=$slot find_boot_image; echo \$BOOTIMAGE"

    private suspend fun backupState(env: Env): BackupState {
        val r = shell.run(command(env, script(env, BACKUP_SCRIPT)))
        var sha1 = ""
        var present = false
        val others = ArrayList<String>()
        for (line in r.stdout) {
            when {
                line.startsWith("SHA1=") -> sha1 = line.removePrefix("SHA1=").trim()
                line.startsWith("BACKUP=") -> present = line.removePrefix("BACKUP=").trim() == "present"
                line.startsWith("DIR=") -> line.removePrefix("DIR=").trim().takeIf(BACKUP_DIR_REGEX::matches)?.let(others::add)
            }
        }
        val location = if (sha1.matches(SHA1_REGEX)) "/data/magisk_backup_$sha1" else ""
        return BackupState(present = present && location.isNotEmpty(), location = location, others = others)
    }

    // ---- flows ----------------------------------------------------------------------------

    /** `INSTALL_PATCH` / `INSTALL_DIRECT` / `INSTALL_INACTIVE_SLOT` by [InstallOptions.method]. */
    fun install(options: InstallOptions): Flow<ShellEvent> = session("Installation") { 
        val apk = File(options.engineZip)
        when (options.method) {
            InstallMethod.PATCH_FILE -> {
                val src = options.sourceImage ?: return@session fail("! No boot image selected")
                patchFile(apk, src, options)
            }
            InstallMethod.DIRECT -> installToSlot(apk, options, secondary = false)
            InstallMethod.INACTIVE_SLOT -> installToSlot(apk, options, secondary = true)
        }
    }

    /** `restore_imgs <boot image>` for the active slot. */
    fun restore(engineZip: String, expected: WritePlan): Flow<ShellEvent> = session("Restore") {
        prepare(File(engineZip)) ?: return@session false
        val device = readDevice() ?: return@session false
        val plan = resolvePlan(device, WriteKind.RESTORE, device.recoveryMode) ?: return@session false
        if (!confirmed(expected, plan)) return@session false
        val code = step("restore_imgs ${Quote.path(plan.boot.device)}")
        if (code != 0) line("! Stock boot image backup could not be restored (exit $code)", error = true)
        code == 0
    }

    /** `run_uninstaller <apk>`: Magisk's uninstaller, which also restarts the device a few seconds later. */
    fun uninstall(engineZip: String, expected: WritePlan): Flow<ShellEvent> = session("Uninstall") {
        val apk = File(engineZip)
        prepare(apk) ?: return@session false
        val device = readDevice() ?: return@session false
        val plan = resolvePlan(device, WriteKind.UNINSTALL, device.recoveryMode) ?: return@session false
        if (!confirmed(expected, plan)) return@session false
        step("run_uninstaller ${Quote.path(apk.path)}") == 0
    }

    /** `fix_env <install dir>`: reinstalls Magisk's binaries and scripts into `/data/adb/magisk`. */
    fun fixEnvironment(engineZip: String): Flow<ShellEvent> = session("Fix environment") {
        prepare(File(engineZip)) ?: return@session false
        step("fix_env ${Quote.path(installDir.path)}") == 0
    }

    // ---- install steps (MagiskInstaller.Patch / Direct / SecondSlot) ------------------------

    private suspend fun Session.patchFile(apk: File, src: String, o: InstallOptions): Boolean {
        val out = o.outputPath ?: return fail("! No output file was given")
        if (!outputAllowed(out)) return fail("! The output file must be a new file in the app's private storage")
        prepare(apk) ?: return false
        val device = readDevice() ?: return false
        val boot = File(installDir, "boot.img").path
        if (step("echo '- Copying image to cache'", "cp -f ${Quote.path(src)} ${Quote.path(boot)}") != 0) {
            line("! Process error", error = true)
            return false
        }
        if (!patchBoot(boot, device, o)) return false
        val copied = step(*exportLines(out, workDir.path, File(installDir, NEW_BOOT).path))
        if (copied != 0) {
            line("! Failed to write the patched image", error = true)
            return false
        }
        step("rm -f ${Quote.path(boot)}")
        line("")
        line("- The patched image is ready")
        return true
    }

    /** A new file in a folder under the one that holds [workDir], and not inside [workDir] (it is emptied). */
    private fun outputAllowed(path: String): Boolean {
        val root = workDir.absoluteFile.parentFile ?: return false
        return OUTPUT_REGEX.matches(path) && ".." !in path.split('/') &&
            path.startsWith(root.path + "/") && !path.startsWith(workDir.absolutePath + "/") && path.count { it == '/' } > root.path.count { it == '/' }
    }

    private suspend fun Session.installToSlot(apk: File, o: InstallOptions, secondary: Boolean): Boolean {
        prepare(apk) ?: return false
        val device = readDevice() ?: return false
        val kind = if (secondary) WriteKind.INACTIVE_SLOT else WriteKind.DIRECT
        val plan = resolvePlan(device, kind, o.recoveryMode) ?: return false
        if (!confirmed(o.expected, plan)) return false
        val target = plan.boot.device
        if (!patchBoot(target, device, o)) return false
        val direct = step("direct_install ${Quote.path(installDir.path)} ${Quote.path(target)}")
        if (direct != 0) return false
        if (!secondary) return true
        // The image is on the partition from here on; nothing below writes it again, so nothing retries it.
        line("- Image written to ${plan.boot.partition}")
        step("post_ota")
        if (slotActivated(plan.boot.slot)) {
            line("- Next boot is slot ${plan.boot.slot.trimStart('_')}")
            line("*************************************************************")
            line(" Next reboot will boot to second slot!")
            line(" Go back to System Updates and press Restart to complete OTA")
            line("*************************************************************")
            return true
        }
        line("! The image is written, but slot ${plan.boot.slot.trimStart('_')} was not made the next boot slot", error = true)
        line("! Magisk could not switch slots here. Finish with the system updater's Restart, or switch the slot yourself", error = true)
        lastExit = EXIT_NOT_ACTIVATED
        summary = "! Image written, slot not activated"
        return false
    }

    /** Reads the slot the bootloader will start next (`bootctl`, left in `/data/adb` by `post_ota`) and compares. */
    private suspend fun Session.slotActivated(slot: String): Boolean {
        val want = when (slot) {
            "_a" -> "0"
            "_b" -> "1"
            else -> return false
        }
        val got = capture("[ -x /data/adb/bootctl ] && /data/adb/bootctl get-active-boot-slot").lineSequence()
            .map { it.trim() }.lastOrNull { it.isNotEmpty() }
        return got == want
    }

    /** Plans [kind] from the device read and the flags; null (after an error line) when it cannot be established. */
    private suspend fun Session.resolvePlan(device: MagiskDevice, kind: WriteKind, recoveryMode: Boolean): WritePlan? {
        val slot = if (kind == WriteKind.INACTIVE_SLOT) {
            device.inactiveSlot ?: return null.also { fail("! This device has no second slot") }
        } else {
            device.slot
        }
        val recovery = if (kind == WriteKind.DIRECT || kind == WriteKind.INACTIVE_SLOT) recoveryMode else device.recoveryMode
        val path = findTarget(device, slot, recovery) ?: return null
        val images = ArrayList<BootImage>()
        images += BootImage(path.substringAfterLast('/'), path, slot)
        if (kind == WriteKind.UNINSTALL) images += uninstallExtras(device) ?: return null
        return WritePlan(kind, images, backupState(workEnv))
    }

    /**
     * The uninstaller also restores `dtb`, `dtbo` and `dtbs` from a backup when it has one. Which backup
     * folder it uses is decided by the boot image it unpacks, so this lists every one of those partitions
     * for which any backup folder holds an image: the whole set it could write.
     */
    private suspend fun Session.uninstallExtras(device: MagiskDevice): List<BootImage>? {
        val out = capture("SLOT=${device.slot}", DT_SCRIPT)
        val lines = out.lineSequence().map { it.trim() }.toList()
        if ("SCOPE=done" !in lines) return null.also { fail("! Could not establish which partitions the uninstaller restores") }
        val images = ArrayList<BootImage>()
        for (l in lines) {
            if (!l.startsWith("DTPART=")) continue
            val (name, dev) = l.removePrefix("DTPART=").split('|', limit = 2).let { it.first() to it.getOrElse(1) { "" } }
            if (!DT_NAME_REGEX.matches(name) || !DEVICE_REGEX.matches(dev)) {
                return null.also { fail("! Could not establish which partitions the uninstaller restores") }
            }
            images += BootImage(name + device.slot, dev, device.slot)
        }
        return images
    }

    private suspend fun Session.confirmed(expected: WritePlan?, plan: WritePlan): Boolean = when {
        expected == null -> fail("! Nothing was confirmed, so nothing was written")
        !expected.sameWrites(plan) -> fail("! The partitions to write are not what was confirmed, so nothing was written")
        else -> true
    }

    private suspend fun Session.patchBoot(image: String, device: MagiskDevice, o: InstallOptions): Boolean {
        val ok = step(
            "cd ${Quote.path(installDir.path)}",
            "KEEPFORCEENCRYPT=${o.keepForceEncrypt} KEEPVERITY=${o.keepVerity} PATCHVBMETAFLAG=${device.patchVbmeta} " +
                "RECOVERYMODE=${o.recoveryMode} LEGACYSAR=${device.legacySar} sh boot_patch.sh ${Quote.path(image)}",
            "RES=\$?",
            "./magiskboot cleanup",
            "cd /",
            "exit \$RES",
        ) == 0
        return ok
    }

    private suspend fun Session.findTarget(device: MagiskDevice, slot: String, recovery: Boolean): String? {
        if (!SLOT_REGEX.matches(slot)) return null.also { line("! Invalid slot", error = true) }
        val out = capture(findImage(recovery, device.vendorBoot, slot))
        val path = out.lineSequence().map { it.trim() }.lastOrNull { it.isNotEmpty() }
        if (path == null || !DEVICE_REGEX.matches(path)) {
            line("! Unable to detect target image", error = true)
            return null
        }
        line("- Target image: $path")
        return path
    }

    private suspend fun Session.readDevice(): MagiskDevice? =
        (device(workEnv) as? Outcome.Ok)?.value ?: null.also { line("! Unable to read the device's boot setup", error = true) }

    /** Fresh work folder from the verified APK. Emits the same first lines as Magisk. */
    private suspend fun Session.prepare(apk: File): MagiskPackage? {
        val pkg = unpack(apk)
        if (pkg == null) {
            line("! Unable to extract files", error = true)
            return null
        }
        packageInfo = pkg
        line("- Device platform: ${pkg.abi}")
        line("- Installing: ${pkg.version} (${pkg.versionCode})")
        return pkg
    }

    // ---- unpacking ------------------------------------------------------------------------

    /** Clears the work folder, unpacks [apk] into it and makes the files runnable; null on any failure. */
    private suspend fun unpack(apk: File): MagiskPackage? {
        shell.run("rm -rf ${Quote.path(workDir.path)}")
        val pkg = try {
            withContext(dispatcher) { unpackFiles(apk) }
        } catch (e: IOException) {
            return null
        }
        shell.run("chmod -R 755 ${Quote.path(workDir.path)}")
        return pkg
    }

    /**
     * Unpacks only the allowlisted entries: `lib/<abi>/lib<name>.so` as `install/<name>`,
     * `lib/<abi32>/libmagisk.so` as `install/magisk32` on 64-bit devices, the three scripts Magisk
     * itself copies into `/data/adb/magisk` into `install/`, and the app-only scripts into `app/`
     * (so `fix_env` never copies them). Entry names never become paths.
     */
    private fun unpackFiles(apk: File): MagiskPackage {
        if (!apk.isFile) throw IOException("package not found")
        installDir.deleteRecursively()
        appDir.deleteRecursively()
        installDir.mkdirs()
        appDir.mkdirs()
        ZipFile(apk).use { zip ->
            val abi = abis.firstOrNull { zip.getEntry("lib/$it/libmagisk.so") != null }
                ?: throw IOException("no binaries for ${abis.joinToString()}")
            for (entry in zip.entries()) {
                val name = entry.name
                val prefix = "lib/$abi/lib"
                if (!entry.isDirectory && name.startsWith(prefix) && name.endsWith(".so")) {
                    val bin = name.removePrefix(prefix).removeSuffix(".so")
                    if (BINARY_NAME.matches(bin)) copy(zip, name, File(installDir, bin))
                }
            }
            if (abi.contains("64")) {
                abis.firstOrNull { !it.contains("64") && zip.getEntry("lib/$it/libmagisk.so") != null }
                    ?.let { copy(zip, "lib/$it/libmagisk.so", File(installDir, "magisk32")) }
            }
            for (script in INSTALL_SCRIPTS) copyAsset(zip, script, installDir, required = script != "addon.d.sh")
            for (script in APP_SCRIPTS) copyAsset(zip, script, appDir, required = script == APP_FUNCTIONS)
            for (needed in listOf("magisk", "magiskboot", "magiskinit", "busybox")) {
                if (!File(installDir, needed).isFile) throw IOException("package lacks $needed")
            }
            val util = File(installDir, UTIL_FUNCTIONS).readText()
            val version = Regex("""MAGISK_VER='([^']+)'""").find(util)?.groupValues?.get(1)
                ?: throw IOException("package has no version")
            val code = Regex("""MAGISK_VER_CODE=(\d+)""").find(util)?.groupValues?.get(1)?.toIntOrNull()
                ?: throw IOException("package has no version code")
            return MagiskPackage(version, code, abi)
        }
    }

    private fun copyAsset(zip: ZipFile, name: String, dir: File, required: Boolean) {
        val entry = "assets/$name"
        if (zip.getEntry(entry) == null) {
            if (required) throw IOException("package lacks $name")
            return
        }
        copy(zip, entry, File(dir, name))
    }

    private fun copy(zip: ZipFile, entry: String, dest: File) {
        val e = zip.getEntry(entry) ?: throw IOException("package lacks $entry")
        zip.getInputStream(e).use { input -> dest.outputStream().use { input.copyTo(it) } }
        dest.setReadable(true, false)
        dest.setExecutable(true, false)
    }

    // ---- shell plumbing -------------------------------------------------------------------

    /** Per-operation state: the console [out], the unpacked package. */
    private inner class Session(val out: FlowCollector<ShellEvent>) {
        var packageInfo: MagiskPackage? = null

        /** The last error line, for callers that have no console. */
        var lastError: String? = null

        /** Replaces the closing "! <title> failed" line when the failure has a more exact name. */
        var summary: String? = null

        suspend fun line(text: String, error: Boolean = false) {
            if (error) lastError = text
            out.emit(ShellEvent.Line(text, error))
        }

        suspend fun fail(text: String): Boolean {
            line(text, error = true)
            return false
        }

        var lastExit = 0

        /** One script run in Magisk's shell; its lines go to the console; returns the exit code. */
        suspend fun step(vararg body: String): Int {
            var code = 0
            shell.stream(command(workEnv, script(workEnv, *body))).collect { ev ->
                when (ev) {
                    is ShellEvent.Line -> out.emit(ev)
                    is ShellEvent.Exit -> code = ev.code
                }
            }
            lastExit = code
            return code
        }

        /** Runs [body] and returns its stdout without showing it. */
        suspend fun capture(vararg body: String): String =
            shell.run(command(workEnv, script(workEnv, body.joinToString("\n", prefix = "(", postfix = ")")))).out
    }

    private fun session(title: String, body: suspend Session.() -> Boolean): Flow<ShellEvent> = flow {
        if (!busy.compareAndSet(false, true)) {
            emit(ShellEvent.Line("! Another Magisk operation is running", isError = true))
            emit(ShellEvent.Exit(EXIT_BUSY))
            return@flow
        }
        var ok = false
        val s = Session(this)
        try {
            ok = s.body()
            s.line(if (ok) "- All done!" else s.summary ?: "! $title failed", error = !ok)
        } finally {
            // Work folder holds copies of binaries and the patched image: always removed.
            withContext(NonCancellable) { shell.run("rm -rf ${Quote.path(workDir.path)}") }
            busy.set(false)
        }
        emit(ShellEvent.Exit(if (ok) 0 else s.lastExit.takeIf { it != 0 } ?: 1))
    }.flowOn(dispatcher)

    /** Where Magisk's functions come from and which busybox runs them. */
    private class Env(val busybox: String, val sources: List<String>)

    /** The unpacked, verified package: what the Magisk app's own install does (`ShellInit`). */
    private val workEnv = Env(
        File(installDir, "busybox").path,
        listOf(File(appDir, APP_FUNCTIONS).path, File(installDir, UTIL_FUNCTIONS).path),
    )

    /** The Magisk that is installed now (`/data/adb/magisk`): enough to read the boot target. */
    private val installedEnv = Env("$MAGISKBIN/busybox", listOf("$MAGISKBIN/$UTIL_FUNCTIONS"))

    private val busy = AtomicBoolean(false)

    /** Magisk's shell: busybox in standalone mode, its functions loaded, as `ShellInit` does. */
    private fun script(env: Env, vararg body: String): String = buildString {
        append("export MAGISKTMP=\$(magisk --path 2>/dev/null)\n")
        append("export BOOTMODE=true\n")
        for (source in env.sources) append(". ${Quote.path(source)}\n")
        append(body.joinToString("\n"))
    }

    private fun command(env: Env, script: String): String =
        "ASH_STANDALONE=1 " + Quote.command(env.busybox, "sh", "-c", script)

    private class MagiskPackage(val version: String, val versionCode: Int, val abi: String)

    companion object {
        const val EXIT_BUSY = 3

        /** The image was written to the other slot, but that slot is not the next one to boot. */
        const val EXIT_NOT_ACTIVATED = WritePlan.EXIT_SLOT_NOT_ACTIVATED
        private const val INSTALL = "install"
        private const val APP = "app"
        private const val NEW_BOOT = "new-boot.img"
        private const val APP_FUNCTIONS = "app_functions.sh"
        private const val UTIL_FUNCTIONS = "util_functions.sh"
        private val INSTALL_SCRIPTS = listOf(UTIL_FUNCTIONS, "boot_patch.sh", "addon.d.sh")
        private val APP_SCRIPTS = listOf(APP_FUNCTIONS, "uninstaller.sh", "module_installer.sh")
        private val OUTPUT_REGEX = Regex("/[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)+")
        private val DT_NAME_REGEX = Regex("dtbo?|dtbs")
        private val BINARY_NAME = Regex("[a-z0-9][a-z0-9_-]*")
        private val SLOT_REGEX = Regex("(_[a-z])?")
        private val DEVICE_REGEX = Regex("/dev/[A-Za-z0-9_./-]+")
        private val SHA1_REGEX = Regex("[0-9a-fA-F]{40}")
        private val BACKUP_DIR_REGEX = Regex("/data/magisk_backup_[0-9a-fA-F]{1,64}")
        private const val MAGISKBIN = "/data/adb/magisk"

        /**
         * What `app_init` reads, without its `run_migrations`: `mount_partitions` (slot, system-as-root),
         * `get_flags` (vbmeta, keep verity and force encrypt) and the A/B flag `check_boot_ramdisk` derives.
         */
        internal val PROBE_SCRIPT = """
mount_partitions >/dev/null
get_flags >/dev/null
ISAB=true
[ -z ${'$'}SLOT ] && ISAB=false
for v in SLOT SYSTEM_AS_ROOT ISAB PATCHVBMETAFLAG LEGACYSAR RECOVERYMODE KEEPVERITY KEEPFORCEENCRYPT VENDORBOOT; do
  eval echo ${'$'}v=\${'$'}${'$'}v
done""".trimStart('\n')

        /**
         * Root's copy of the patched image to [out], as script lines. The file must not exist, its folder
         * must be a real folder owned by the same user as the folder above [work] (the app's own), and it
         * is created with O_EXCL (shell noclobber): a link is never followed and nothing is replaced. The
         * result is handed to the app user, mode 600.
         */
        internal fun exportLines(out: String, work: String, newBoot: String): Array<String> = arrayOf(
            "OUT=${Quote.path(out)}",
            "WORK=${Quote.path(work)}",
            "DIR=\"\${OUT%/*}\"",
            "if [ -e \"\$OUT\" ] || [ -L \"\$OUT\" ]; then echo '! The output file already exists' >&2; exit 1; fi",
            "if [ ! -d \"\$DIR\" ] || [ -L \"\$DIR\" ]; then echo '! The output folder is missing' >&2; exit 1; fi",
            "if [ \"\$(stat -c %u \"\$DIR\")\" != \"\$(stat -c %u \"\${WORK%/*}\")\" ]; then echo '! The output folder is not private to the app' >&2; exit 1; fi",
            "(set -C; cat ${Quote.path(newBoot)} > \"\$OUT\") || exit 1",
            "chown \"\$(stat -c %u:%g \"\$DIR\")\" \"\$OUT\" && chmod 600 \"\$OUT\"",
        )

        /** What the uninstaller may restore besides the boot image, from its own `find_block` and the backup folders. */
        internal val DT_SCRIPT = """
for name in dtb dtbo dtbs; do
  found=false
  for d in /data/magisk_backup_*; do [ -f "${'$'}d/${'$'}name.img.gz" ] && found=true; done
  ${'$'}found || continue
  IMAGE=${'$'}(find_block ${'$'}name${'$'}SLOT)
  [ -n "${'$'}IMAGE" ] && echo "DTPART=${'$'}name|${'$'}IMAGE"
done
echo SCOPE=done""".trimStart('\n')

        /** Backup state in Magisk's own terms: `restore_imgs` reads SHA1 from the running config. */
        internal val BACKUP_SCRIPT = """
SHA1=${'$'}(grep_prop SHA1 ${'$'}MAGISKTMP/.magisk/config)
echo "SHA1=${'$'}SHA1"
if [ -n "${'$'}SHA1" ] && [ -f "/data/magisk_backup_${'$'}SHA1/boot.img.gz" ]; then echo BACKUP=present; else echo BACKUP=absent; fi
for d in /data/magisk_backup_*; do [ -d "${'$'}d" ] && echo "DIR=${'$'}d"; done
true""".trimStart('\n')

        /** Parses the probe's `NAME=value` lines; null when the output is not from the probe. */
        internal fun parseDevice(out: String): MagiskDevice? {
            val m = HashMap<String, String>()
            for (l in out.lineSequence()) {
                val i = l.indexOf('=')
                if (i > 0) m[l.substring(0, i)] = l.substring(i + 1).trim()
            }
            if ("ISAB" !in m || "SLOT" !in m) return null
            val slot = m.getValue("SLOT")
            if (!SLOT_REGEX.matches(slot)) return null
            fun b(k: String) = m[k] == "true"
            return MagiskDevice(
                slot = slot,
                isAb = b("ISAB"),
                systemAsRoot = b("SYSTEM_AS_ROOT"),
                patchVbmeta = b("PATCHVBMETAFLAG"),
                legacySar = b("LEGACYSAR"),
                vendorBoot = b("VENDORBOOT"),
                recoveryMode = b("RECOVERYMODE"),
                keepVerity = b("KEEPVERITY"),
                keepForceEncrypt = b("KEEPFORCEENCRYPT"),
            )
        }
    }
}
