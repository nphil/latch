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
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.shell.ShellEvent
import java.io.File
import java.io.IOException
import java.security.SecureRandom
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
 * and [uninstall] reach one only through those scripts, and only when the caller invokes them.
 *
 * [workDir] is a private folder (`files/magisk`). [abis] is `Build.SUPPORTED_ABIS`. Patched
 * images go to [downloadsDir].
 */
class MagiskScripts(
    private val shell: RootShell,
    private val workDir: File,
    private val abis: List<String>,
    private val downloadsDir: String = "/storage/emulated/0/Download",
    private val randomSuffix: () -> String = ::randomName,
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
    fun restore(engineZip: String): Flow<ShellEvent> = session("Restore") {
        prepare(File(engineZip)) ?: return@session false
        val device = readDevice() ?: return@session false
        val target = findTarget(device, device.slot, device.recoveryMode) ?: return@session false
        val code = step("restore_imgs ${Quote.path(target)}")
        if (code != 0) line("! Stock boot image backup could not be restored (exit $code)", error = true)
        code == 0
    }
    /** `run_uninstaller <apk>`: Magisk's uninstaller, which also restarts the device a few seconds later. */
    fun uninstall(engineZip: String): Flow<ShellEvent> = session("Uninstall") {
        val apk = File(engineZip)
        prepare(apk) ?: return@session false
        step("run_uninstaller ${Quote.path(apk.path)}") == 0
    }

    /** `fix_env <install dir>`: reinstalls Magisk's binaries and scripts into `/data/adb/magisk`. */
    fun fixEnvironment(engineZip: String): Flow<ShellEvent> = session("Fix environment") {
        prepare(File(engineZip)) ?: return@session false
        step("fix_env ${Quote.path(installDir.path)}") == 0
    }

    // ---- install steps (MagiskInstaller.Patch / Direct / SecondSlot) ------------------------

    private suspend fun Session.patchFile(apk: File, src: String, o: InstallOptions): Boolean {
        prepare(apk) ?: return false
        val device = readDevice() ?: return false
        val boot = File(installDir, "boot.img").path
        if (step("echo '- Copying image to cache'", "cp -f ${Quote.path(src)} ${Quote.path(boot)}") != 0) {
            line("! Process error", error = true)
            return false
        }
        if (!patchBoot(boot, device, o)) return false
        val name = "magisk_patched-${pkgCode()}_${randomSuffix()}.img"
        val out = "$downloadsDir/$name"
        val copied = step(
            "mkdir -p ${Quote.path(downloadsDir)}",
            "cp -f ${Quote.path(File(installDir, NEW_BOOT).path)} ${Quote.path(out)}",
        )
        if (copied != 0) {
            line("! Failed to output to $out", error = true)
            return false
        }
        step("rm -f ${Quote.path(boot)}")
        line("")
        line("****************************")
        line(" Output file is written to ")
        line(" $out ")
        line("****************************")
        return true
    }

    private suspend fun Session.installToSlot(apk: File, o: InstallOptions, secondary: Boolean): Boolean {
        prepare(apk) ?: return false
        val device = readDevice() ?: return false
        val slot = if (secondary) {
            device.inactiveSlot ?: return fail("! This device has no second slot")
        } else {
            device.slot
        }
        if (secondary) line("- Target slot: $slot")
        val target = findTarget(device, slot, o.recoveryMode) ?: return false
        if (!patchBoot(target, device, o)) return false
        val direct = step("direct_install ${Quote.path(installDir.path)} ${Quote.path(target)}")
        if (direct != 0) return false
        if (secondary) {
            step("post_ota")
            line("*************************************************************")
            line(" Next reboot will boot to second slot!")
            line(" Go back to System Updates and press Restart to complete OTA")
            line("*************************************************************")
        }
        return true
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

    private fun Session.pkgCode(): Int = packageInfo?.versionCode ?: 0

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

        suspend fun line(text: String, error: Boolean = false) = out.emit(ShellEvent.Line(text, error))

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
            s.line(if (ok) "- All done!" else "! $title failed", error = !ok)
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
        private const val INSTALL = "install"
        private const val APP = "app"
        private const val NEW_BOOT = "new-boot.img"
        private const val APP_FUNCTIONS = "app_functions.sh"
        private const val UTIL_FUNCTIONS = "util_functions.sh"
        private val INSTALL_SCRIPTS = listOf(UTIL_FUNCTIONS, "boot_patch.sh", "addon.d.sh")
        private val APP_SCRIPTS = listOf(APP_FUNCTIONS, "uninstaller.sh", "module_installer.sh")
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

        private fun randomName(): String {
            val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
            val random = SecureRandom()
            return (1..5).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
        }
    }
}
