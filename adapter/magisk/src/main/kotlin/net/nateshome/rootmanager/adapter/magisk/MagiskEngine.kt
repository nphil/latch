package net.nateshome.rootmanager.adapter.magisk

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapNotNull
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.BootTarget
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.engine.GRANT_CHANGED
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.InstallMethod
import net.nateshome.rootmanager.core.engine.InstallOptions
import net.nateshome.rootmanager.core.engine.LogLine
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.RefusedAttempt
import net.nateshome.rootmanager.core.engine.RefusedLogSpec
import net.nateshome.rootmanager.core.engine.WriteKind
import net.nateshome.rootmanager.core.engine.WritePlan
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.MultiuserMode
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.engine.SuAction
import net.nateshome.rootmanager.core.engine.SuLogEntry
import net.nateshome.rootmanager.core.engine.guarded
import net.nateshome.rootmanager.core.engine.unsupported
import net.nateshome.rootmanager.core.map
import net.nateshome.rootmanager.core.parse.MagiskFormats
import net.nateshome.rootmanager.core.parse.ModuleFlags
import net.nateshome.rootmanager.core.parse.ModuleProp
import net.nateshome.rootmanager.core.parse.SqliteRows
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.shell.ShellResult
import java.time.Clock
import java.time.ZoneId

/**
 * [RootEngine] for stock Magisk 31.x, driven only through its command line, its database
 * (`magisk --sqlite`) and its module folders. Every command goes through [shell] and is built with
 * [Quote]; ids, uids and numbers are validated before they reach a command string.
 *
 * Boot image work (install, restore, uninstall, fix environment) runs Magisk's own scripts through
 * [scripts]; without it those capabilities are not offered and their flows end with an error line
 * and exit code [EXIT_UNSUPPORTED].
 */
class MagiskEngine(
    private val shell: RootShell,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val scripts: MagiskScripts? = null,
) : RootEngine {
    override val id = "magisk"
    override val displayName = "Magisk"
    override val capabilities: Set<Capability> = setOf(
        Capability.GRANTS, Capability.GRANT_EXPIRY, Capability.GRANT_RESTRICT,
        Capability.SU_SETTINGS, Capability.SU_LOG, Capability.ENGINE_LOG, Capability.REFUSED_ATTEMPTS,
        Capability.DENYLIST, Capability.ZYGISK,
        Capability.MODULES, Capability.MODULE_ACTION, Capability.MODULE_INSTALL, Capability.SYSTEMLESS_HOSTS,
        Capability.REBOOT_SOFT, Capability.REBOOT_SAFE_MODE,
    ) + if (scripts == null) emptySet() else setOf(
        Capability.INSTALL_PATCH, Capability.INSTALL_DIRECT, Capability.INSTALL_INACTIVE_SLOT,
        Capability.RESTORE_STOCK, Capability.UNINSTALL, Capability.FIX_ENVIRONMENT,
    )

    // Status ---------------------------------------------------------------------------------

    override suspend fun status(): Outcome<EngineStatus> {
        if (!shell.isRootAvailable()) return Outcome.err(OpError.NoRoot())
        val v = shell.run("magisk -v")
        val name = MagiskFormats.versionName(v.out)
        if (!v.isSuccess || name.isEmpty()) return Outcome.ok(EngineStatus.NotInstalled)
        val code = shell.run("magisk -V").takeIf { it.isSuccess }?.out?.trim()?.toIntOrNull() ?: -1
        val path = shell.run("magisk --path").takeIf { it.isSuccess }?.out?.trim().orEmpty()
        val zygisk = (settings().getOrNull()?.get(SettingKey.ZYGISK) ?: 0) != 0
        return Outcome.ok(
            EngineStatus(
                installed = true,
                version = name,
                versionCode = code,
                zygisk = zygisk,
                denylistEnforced = denylistEnforced(),
                ramdisk = hasRamdisk(),
                path = path,
            ),
        )
    }

    private suspend fun denylistEnforced(): Boolean {
        val r = shell.run("magisk --denylist status")
        return MagiskFormats.denylistEnforced(r.out + "\n" + r.err) ?: r.isSuccess
    }

    // Same rule as Magisk's check_boot_ramdisk: A/B always has one; legacy system-as-root does not.
    private suspend fun hasRamdisk(): Boolean {
        val slot = shell.run("getprop ro.boot.slot_suffix").out.trim()
        if (slot.isNotEmpty()) return true
        return shell.run("getprop ro.build.system_root_image").out.trim() != "true"
    }

    // Grants ---------------------------------------------------------------------------------

    override suspend fun grants(): Outcome<List<Grant>> = guarded(Capability.GRANTS) {
        when (val rows = select("SELECT * FROM policies")) {
            is Outcome.Err -> rows
            is Outcome.Ok -> {
                val listing = packagesByUid()
                // A row for another user's copy of an app shows the package names of the same appId.
                val packages = rows.value.mapNotNull { it["uid"]?.toIntOrNull() }.distinct()
                    .mapNotNull { uid -> (listing[uid] ?: listing[uid % USER_RANGE])?.let { uid to it } }.toMap()
                Outcome.ok(MagiskFormats.grants(rows.value, packages))
            }
        }
    }

    override suspend fun setGrant(grant: Grant): Outcome<Unit> = guarded(Capability.GRANTS) {
        if (grant.uid < 0) return@guarded invalid("Invalid uid")
        if (grant.until < 0) return@guarded invalid("Invalid expiry")
        if (grant.policy == Policy.QUERY) return@guarded revokeGrant(grant.uid)
        val uid = when (val key = policyUid(grant.uid)) {
            is Outcome.Err -> return@guarded key
            is Outcome.Ok -> key.value
        }
        execSql(
            "REPLACE INTO policies (uid,policy,until,logging,notification) VALUES(" +
                "$uid,${grant.policy.raw},${grant.until},${grant.logging.toInt()},${grant.notify.toInt()})",
        )
    }

    override suspend fun updateGrant(expected: Grant, next: Grant): Outcome<Unit> = guarded(Capability.GRANTS) {
        if (expected.uid < 0 || next.uid != expected.uid) return@guarded invalid("Invalid uid")
        if (next.until < 0) return@guarded invalid("Invalid expiry")
        if (next.policy == Policy.QUERY || expected.policy == Policy.QUERY) return@guarded invalid("Invalid policy")
        val uid = when (val key = policyUid(expected.uid)) {
            is Outcome.Err -> return@guarded key
            is Outcome.Ok -> key.value
        }
        // One statement: the row changes only if it still has the values the caller read.
        val written = execSql(
            "UPDATE policies SET policy=${next.policy.raw},until=${next.until},logging=${next.logging.toInt()}," +
                "notification=${next.notify.toInt()} WHERE uid=$uid AND policy=${expected.policy.raw} AND " +
                "until=${expected.until} AND logging=${expected.logging.toInt()} AND notification=${expected.notify.toInt()}",
        )
        if (written is Outcome.Err) return@guarded written
        // The command cannot say whether a row matched, so read the row back: it must now be [next].
        val rows = when (val r = select("SELECT * FROM policies WHERE uid=$uid")) {
            is Outcome.Err -> return@guarded r
            is Outcome.Ok -> MagiskFormats.grants(r.value)
        }
        val row = rows.firstOrNull()
        if (row == null || row.policy != next.policy || row.until != next.until ||
            row.logging != next.logging || row.notify != next.notify
        ) {
            return@guarded Outcome.err(OpError.Failed(GRANT_CHANGED))
        }
        Outcome.unit
    }

    override suspend fun revokeGrant(uid: Int): Outcome<Unit> = guarded(Capability.GRANTS) {
        if (uid < 0) return@guarded invalid("Invalid uid")
        val row = when (val key = policyUid(uid)) {
            is Outcome.Err -> return@guarded key
            is Outcome.Ok -> key.value
        }
        execSql("DELETE FROM policies WHERE uid=$row")
    }

    /** The row key Magisk uses for [uid] under the multiuser mode stored in its database. */
    private suspend fun policyUid(uid: Int): Outcome<Int> {
        val rows = select("SELECT * FROM settings")
        if (rows is Outcome.Err) return rows
        val raw = (DEFAULT_SETTINGS + MagiskFormats.settings((rows as Outcome.Ok).value))[SettingKey.MULTIUSER_MODE]
        val mode = MultiuserMode.entries.firstOrNull { it.raw == raw } ?: MultiuserMode.OWNER_ONLY
        return policyUid(uid, mode)?.let { Outcome.ok(it) }
            ?: invalid("Owner-only mode: only the owner's apps can have a root policy")
    }

    /** Deletes rows whose expiry has passed (what Magisk does when its own app opens the list). */
    suspend fun pruneExpiredGrants(): Outcome<Unit> = guarded(Capability.GRANT_EXPIRY) {
        val now = clock.instant().epochSecond
        execSql("DELETE FROM policies WHERE (until > 0 AND until < $now) OR until < 0")
    }

    /** uid -> packages for every Android user; falls back to the single-user listing if `--user all` is rejected. */
    private suspend fun packagesByUid(): Map<Int, List<String>> {
        var r = shell.run("pm list packages -U --user all")
        if (!r.isSuccess) r = shell.run("pm list packages -U")
        if (!r.isSuccess) return emptyMap()
        return MagiskFormats.packagesByUid(r.out)
    }

    // Settings -------------------------------------------------------------------------------

    override suspend fun settings(): Outcome<Map<String, Int>> = guarded(Capability.SU_SETTINGS) {
        select("SELECT * FROM settings").map { DEFAULT_SETTINGS + MagiskFormats.settings(it) }
    }

    override suspend fun setSetting(key: String, value: Int): Outcome<Unit> = guarded(Capability.SU_SETTINGS) {
        if (!Quote.isValidSettingKey(key)) return@guarded invalid("Invalid setting key")
        execSql("REPLACE INTO settings (key,value) VALUES('${Quote.sqlText(key)}',$value)")
    }

    // DenyList -------------------------------------------------------------------------------

    override suspend fun denyList(): Outcome<List<DenyEntry>> = guarded(Capability.DENYLIST) {
        val r = shell.run("magisk --denylist ls")
        if (!r.isSuccess) return@guarded fail(r)
        Outcome.ok(MagiskFormats.denyList(r.out))
    }

    override suspend fun addDeny(entry: DenyEntry): Outcome<Unit> = guarded(Capability.DENYLIST) {
        denyCommand("add", entry)
    }

    override suspend fun removeDeny(entry: DenyEntry): Outcome<Unit> = guarded(Capability.DENYLIST) {
        denyCommand("rm", entry)
    }

    private suspend fun denyCommand(verb: String, entry: DenyEntry): Outcome<Unit> {
        if (!Quote.isValidPackageName(entry.packageName)) return invalid("Invalid package name")
        if (!Quote.isValidProcessName(entry.process)) return invalid("Invalid process name")
        return unitOf(shell.run("magisk --denylist $verb ${Quote.arg(entry.packageName)} ${Quote.arg(entry.process)}"))
    }

    override suspend fun setDenylistEnforced(enforced: Boolean): Outcome<Unit> = guarded(Capability.DENYLIST) {
        unitOf(shell.run("magisk --denylist " + if (enforced) "enable" else "disable"))
    }

    // Modules --------------------------------------------------------------------------------

    override suspend fun modules(): Outcome<List<Module>> = guarded(Capability.MODULES) {
        val ls = shell.run("ls -1 $MODULES_DIR_ARG")
        if (!ls.isSuccess) {
            // No folder yet means no modules, not a failure.
            return@guarded if (ls.err.contains("No such file", ignoreCase = true)) Outcome.ok(emptyList()) else fail(ls)
        }
        val out = ArrayList<Module>()
        for (name in ls.stdout.map { it.trim() }.filter { Quote.isValidModuleId(it) }) {
            val dir = Quote.arg("$MODULES_DIR/$name")
            val entries = shell.run("ls -A1 $dir")
            if (!entries.isSuccess) continue // folder vanished or unreadable
            val prop = shell.run("cat ${Quote.arg("$MODULES_DIR/$name/module.prop")}")
            // Magisk's own module id is the folder name; a differing `id=` line must not redirect commands.
            val props = (if (prop.isSuccess) ModuleProp.parse(prop.out) else emptyMap()) + ("id" to name)
            ModuleProp.toModule(props, ModuleFlags.fromEntries(entries.stdout.map { it.trim() }))?.let(out::add)
        }
        Outcome.ok(out.sortedBy { it.name.lowercase() })
    }

    override suspend fun setModuleEnabled(id: String, enabled: Boolean): Outcome<Unit> = guarded(Capability.MODULES) {
        flag(id, "disable", present = !enabled)
    }

    override suspend fun setModuleRemoved(id: String, removed: Boolean): Outcome<Unit> = guarded(Capability.MODULES) {
        flag(id, "remove", present = removed)
    }

    private suspend fun flag(id: String, name: String, present: Boolean): Outcome<Unit> {
        if (!Quote.isValidModuleId(id)) return invalid("Invalid module id")
        val dir = Quote.arg("$MODULES_DIR/$id")
        val file = Quote.arg("$MODULES_DIR/$id/$name")
        val op = if (present) "touch $file" else "rm -f $file"
        return unitOf(shell.run("[ -d $dir ] && $op"))
    }

    override fun runAction(id: String): Flow<ShellEvent> {
        if (Capability.MODULE_ACTION !in capabilities) return refuse("module action")
        if (!Quote.isValidModuleId(id)) return refuse("Invalid module id", EXIT_INVALID)
        // Same environment the Magisk app gives action scripts: BOOTMODE and standalone busybox.
        return shell.stream(
            "cd ${Quote.arg("$MODULES_DIR/$id")} && BOOTMODE=true ASH_STANDALONE=1 $BUSYBOX sh ./action.sh",
        )
    }

    override fun installModule(zipPath: String): Flow<ShellEvent> {
        val path = runCatching { Quote.path(zipPath) }.getOrNull()
            ?: return refuse("Invalid zip path", EXIT_INVALID)
        return shell.stream("magisk --install-module $path")
    }

    override suspend fun createSystemlessHosts(): Outcome<Unit> = guarded(Capability.SYSTEMLESS_HOSTS) {
        val dir = Quote.arg("$MODULES_DIR/hosts")
        val hosts = Quote.arg("$MODULES_DIR/hosts/system/etc")
        val prop = Quote.arg("$MODULES_DIR/hosts/module.prop")
        val update = Quote.arg("$MODULES_DIR/hosts/update")
        val body = Quote.arg(HOSTS_PROP)
        unitOf(
            shell.run(
                "[ -d $dir ] || { mkdir -p $hosts && printf '%s\\n' $body > $prop && " +
                    "cp /system/etc/hosts $hosts/hosts && touch $update; }",
            ),
        )
    }

    // Logs -----------------------------------------------------------------------------------

    /**
     * Reads the su log the official Magisk app keeps (`sulogs.db`). Stock Magisk 31.1 only fills it
     * when that app is installed. With no app (no database) or no `sqlite3` binary the history is not
     * recorded at all: that is [OpError.Unavailable], not an empty list.
     */
    override suspend fun suLog(): Outcome<List<SuLogEntry>> = guarded(Capability.SU_LOG) {
        val sql = "SELECT time,fromUid,fromPid,toUid,action,packageName,appName,context,gids,command " +
            "FROM logs ORDER BY time DESC"
        val r = shell.run("if [ -f $SU_LOG_DB ]; then sqlite3 -separator '|' $SU_LOG_DB ${Quote.arg(sql)}; else exit $EXIT_NO_LOG; fi")
        if (r.exitCode == EXIT_NO_LOG || r.exitCode == EXIT_NOT_FOUND) return@guarded Outcome.err(OpError.Unavailable("Usage history"))
        if (!r.isSuccess) return@guarded fail(r)
        Outcome.ok(r.stdout.mapNotNull(::suLogRow))
    }

    override suspend fun clearSuLog(): Outcome<Unit> = guarded(Capability.SU_LOG) {
        unitOf(shell.run("if [ -f $SU_LOG_DB ]; then sqlite3 $SU_LOG_DB ${Quote.arg("DELETE FROM logs")}; fi"))
    }

    private fun suLogRow(line: String): SuLogEntry? {
        val f = line.split('|', limit = 10)
        if (f.size < 10) return null
        return SuLogEntry(
            timeMillis = f[0].toLongOrNull() ?: return null,
            fromUid = f[1].toIntOrNull() ?: return null,
            fromPid = f[2].toIntOrNull() ?: return null,
            toUid = f[3].toIntOrNull() ?: return null,
            action = when (f[4].toIntOrNull() ?: return null) {
                1 -> SuAction.DENY
                2 -> SuAction.ALLOW
                3 -> SuAction.RESTRICT
                else -> SuAction.ASK
            },
            packageName = f[5],
            appName = f[6],
            seContext = f[7],
            gids = f[8],
            command = f[9],
        )
    }

    override suspend fun engineLog(): Outcome<List<LogLine>> = guarded(Capability.ENGINE_LOG) {
        val r = shell.run("cat $LOG_FILE_ARG")
        when {
            r.isSuccess -> Outcome.ok(MagiskFormats.logLines(r.out))
            // Magisk has not written a log yet.
            r.err.contains("No such file", ignoreCase = true) -> Outcome.ok(emptyList())
            else -> fail(r)
        }
    }

    override suspend fun clearEngineLog(): Outcome<Unit> = guarded(Capability.ENGINE_LOG) {
        unitOf(shell.run("if [ -f $LOG_FILE_ARG ]; then : > $LOG_FILE_ARG; fi"))
    }

    /** Follows the engine log from now on; ends when the shell stream ends. */
    override fun refusedAttempts(): Flow<RefusedAttempt> {
        if (Capability.REFUSED_ATTEMPTS !in capabilities) return flowOf()
        val zone = clock.zone
        return shell.stream("tail -n 0 -F $LOG_FILE_ARG")
            .filterIsInstance<ShellEvent.Line>()
            .mapNotNull { if (it.isError) null else refused(it.text, zone) }
    }

    override val refusedLogSpec: RefusedLogSpec? =
        if (Capability.REFUSED_ATTEMPTS in capabilities) RefusedLogSpec(LOG_FILE, """su: request rejected \((\d+)\)""") else null

    // The log has no year: assume the current one, and the previous one for a December line read in January.
    private fun refused(line: String, zone: ZoneId): RefusedAttempt? {
        val now = clock.instant()
        val year = now.atZone(zone).year
        val a = MagiskFormats.refusedAttempt(line, year, zone) ?: return null
        return if (a.timeMillis > now.toEpochMilli() + DAY_MS) {
            MagiskFormats.refusedAttempt(line, year - 1, zone)
        } else {
            a
        }
    }

    // Boot image work: Magisk's own scripts -------------------------------------------------------

    override suspend fun bootTarget(): Outcome<BootTarget> {
        val s = scripts ?: return unsupported(Capability.INSTALL_DIRECT)
        if (!shell.isRootAvailable()) return Outcome.err(OpError.NoRoot())
        return s.bootTarget()
    }

    override fun install(options: InstallOptions): Flow<ShellEvent> {
        val capability = when (options.method) {
            InstallMethod.PATCH_FILE -> Capability.INSTALL_PATCH
            InstallMethod.DIRECT -> Capability.INSTALL_DIRECT
            InstallMethod.INACTIVE_SLOT -> Capability.INSTALL_INACTIVE_SLOT
        }
        val s = scripts
        if (s == null || capability !in capabilities) return refuse("install")
        if (!validPath(options.engineZip)) return refuse("Invalid package path", EXIT_INVALID)
        val image = options.sourceImage
        if (options.method == InstallMethod.PATCH_FILE && (image == null || !validPath(image))) {
            return refuse("Invalid boot image path", EXIT_INVALID)
        }
        val output = options.outputPath
        if (options.method == InstallMethod.PATCH_FILE && (output == null || !validPath(output))) {
            return refuse("Invalid output path", EXIT_INVALID)
        }
        return s.install(options)
    }

    override suspend fun planWrite(kind: WriteKind, engineZip: String, recoveryMode: Boolean): Outcome<WritePlan> {
        val capability = when (kind) {
            WriteKind.DIRECT -> Capability.INSTALL_DIRECT
            WriteKind.INACTIVE_SLOT -> Capability.INSTALL_INACTIVE_SLOT
            WriteKind.RESTORE -> Capability.RESTORE_STOCK
            WriteKind.UNINSTALL -> Capability.UNINSTALL
        }
        val s = scripts
        if (s == null || capability !in capabilities) return unsupported(capability)
        if (!validPath(engineZip)) return invalid("Invalid package path")
        if (!shell.isRootAvailable()) return Outcome.err(OpError.NoRoot())
        return s.planWrite(kind, engineZip, recoveryMode)
    }

    override fun restoreStock(engineZip: String, expected: WritePlan): Flow<ShellEvent> =
        scriptFlow(Capability.RESTORE_STOCK, "restore stock", engineZip) { it.restore(engineZip, expected) }

    override fun uninstall(engineZip: String, expected: WritePlan): Flow<ShellEvent> =
        scriptFlow(Capability.UNINSTALL, "uninstall", engineZip) { it.uninstall(engineZip, expected) }

    override fun fixEnvironment(engineZip: String): Flow<ShellEvent> =
        scriptFlow(Capability.FIX_ENVIRONMENT, "fix environment", engineZip) { it.fixEnvironment(engineZip) }

    private fun scriptFlow(
        capability: Capability,
        what: String,
        engineZip: String,
        run: (MagiskScripts) -> Flow<ShellEvent>,
    ): Flow<ShellEvent> {
        val s = scripts
        if (s == null || capability !in capabilities) return refuse(what)
        if (!validPath(engineZip)) return refuse("Invalid package path", EXIT_INVALID)
        return run(s)
    }

    private fun validPath(path: String) = runCatching { Quote.path(path) }.isSuccess

    // Reboot ---------------------------------------------------------------------------------

    override suspend fun reboot(target: RebootTarget): Outcome<Unit> {
        val reason = when (target) {
            RebootTarget.SYSTEM -> ""
            RebootTarget.SOFT -> {
                if (Capability.REBOOT_SOFT !in capabilities) return unsupported(Capability.REBOOT_SOFT)
                "userspace"
            }
            RebootTarget.RECOVERY -> "recovery"
            RebootTarget.BOOTLOADER -> "bootloader"
            RebootTarget.DOWNLOAD -> "download"
            RebootTarget.SAFE_MODE -> {
                if (Capability.REBOOT_SAFE_MODE !in capabilities) return unsupported(Capability.REBOOT_SAFE_MODE)
                // Magisk's safe mode is the `bootloop` counter at 2: its post-fs-data stage then skips modules.
                val set = execSql("REPLACE INTO settings (key,value) VALUES('${SettingKey.BOOTLOOP}',2)")
                if (set is Outcome.Err) return set
                ""
            }
        }
        // KEYCODE_POWER first so recovery does not show a bogus "Factory data reset" message (as Magisk does).
        if (target == RebootTarget.RECOVERY) shell.run("/system/bin/input keyevent 26")
        val arg = if (reason.isEmpty()) "" else " $reason"
        return unitOf(shell.run("/system/bin/svc power reboot$arg || /system/bin/reboot$arg"))
    }

    // Helpers --------------------------------------------------------------------------------

    private suspend fun select(sql: String): Outcome<List<Map<String, String>>> {
        val r = shell.run("magisk --sqlite ${Quote.arg(sql)}")
        return if (r.isSuccess) Outcome.ok(SqliteRows.parse(r.out)) else fail(r)
    }

    private suspend fun execSql(sql: String): Outcome<Unit> = unitOf(shell.run("magisk --sqlite ${Quote.arg(sql)}"))

    private fun unitOf(r: ShellResult): Outcome<Unit> = if (r.isSuccess) Outcome.unit else fail(r)

    private fun fail(r: ShellResult): Outcome.Err =
        Outcome.Err(OpError.CommandFailed(r.exitCode, r.err.ifBlank { r.out }))

    private fun invalid(message: String): Outcome.Err = Outcome.Err(OpError.InvalidInput(message))

    private fun refuse(what: String, code: Int = EXIT_UNSUPPORTED): Flow<ShellEvent> =
        flowOf(ShellEvent.Line("Not supported: $what", isError = true), ShellEvent.Exit(code))

    private fun Boolean.toInt() = if (this) 1 else 0

    companion object {
        const val EXIT_UNSUPPORTED = 126
        const val EXIT_INVALID = 2
        private const val EXIT_NO_LOG = 66
        private const val EXIT_NOT_FOUND = 127

        private const val USER_RANGE = 100_000
        private const val FIRST_APPLICATION_UID = 10_000
        private const val DAY_MS = 86_400_000L
        private const val MODULES_DIR = "/data/adb/modules"
        private const val MODULES_DIR_ARG = "'$MODULES_DIR'"
        private const val BUSYBOX = "/data/adb/magisk/busybox"
        private const val LOG_FILE = "/cache/magisk.log"
        private const val LOG_FILE_ARG = "'$LOG_FILE'"
        private const val SU_LOG_DB = "'/data/user_de/0/com.topjohnwu.magisk/databases/sulogs.db'"
        private const val HOSTS_PROP =
            "id=hosts\nname=Systemless Hosts\nversion=1.0\nversionCode=1\nauthor=Magisk\n" +
                "description=Magisk app built-in systemless hosts module"

        /** Stored values the engine assumes when a row is missing. */
        val DEFAULT_SETTINGS: Map<String, Int> = linkedMapOf(
            SettingKey.ZYGISK to 0,
            SettingKey.MULTIUSER_MODE to 0,
            SettingKey.MOUNT_NAMESPACE to 1,
            SettingKey.SU_RESTRICT to 0,
            SettingKey.SU_NOTIFICATION to 1,
            SettingKey.BOOTLOOP to 0,
            "root_access" to 3,
        )

        /** Magisk stores system uids (appId below 10000) as the bare appId, every other uid in full. */
        fun normalizeUid(uid: Int): Int {
            val appId = uid % USER_RANGE
            return if (appId < FIRST_APPLICATION_UID) appId else uid
        }

        /**
         * The key of the policy row for [uid] (Magisk's su daemon, `uid_granted_root`): owner-only has rows
         * for the owner's apps only (null for any other user), owner-managed keys every user's copy of an
         * app by its app id, user-independent keys by the full uid. System uids are always the bare app id.
         */
        fun policyUid(uid: Int, mode: MultiuserMode): Int? {
            if (mode == MultiuserMode.OWNER_ONLY && uid / USER_RANGE != 0) return null
            val keyed = if (mode == MultiuserMode.OWNER_MANAGED) uid % USER_RANGE else uid
            return normalizeUid(keyed)
        }

        /** The uid for [appId] in Android user [userId]. */
        fun uidOf(userId: Int, appId: Int): Int = userId * USER_RANGE + appId
    }
}
