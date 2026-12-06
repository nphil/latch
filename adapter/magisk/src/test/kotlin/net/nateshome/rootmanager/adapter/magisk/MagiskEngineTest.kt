package net.nateshome.rootmanager.adapter.magisk

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.GRANT_CHANGED
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.InstallMethod
import net.nateshome.rootmanager.core.engine.InstallOptions
import net.nateshome.rootmanager.core.engine.MultiuserMode
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.BackupState
import net.nateshome.rootmanager.core.engine.BootImage
import net.nateshome.rootmanager.core.engine.WriteKind
import net.nateshome.rootmanager.core.engine.WritePlan
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.engine.SuAction
import net.nateshome.rootmanager.core.shell.FakeShell
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.ShellEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class MagiskEngineTest {
    private fun fixture(name: String) =
        MagiskEngineTest::class.java.classLoader!!.getResourceAsStream("fixtures/$name")!!
            .use { it.readBytes().decodeToString() }

    // 2026-12-05 16:00:00 UTC
    private val clock = Clock.fixed(Instant.parse("2026-12-05T16:00:00Z"), ZoneOffset.UTC)
    private val shell = FakeShell()
    private val engine = MagiskEngine(shell, clock)

    private fun sql(q: String) = "magisk --sqlite ${Quote.arg(q)}"
    private fun <T> Outcome<T>.err() = (this as Outcome.Err).error
    private fun <T> Outcome<T>.ok() = (this as Outcome.Ok).value

    // ---- status (MG-01, MG-02, MG-38) ----

    private fun installedShell() {
        shell.reply("magisk -v", "31.1:MAGISK:R\n")
        shell.reply("magisk -V", "31100\n")
        shell.reply("magisk --path", "/debug_ramdisk\n")
        shell.reply(sql("SELECT * FROM settings"), fixture("settings.txt"))
        shell.reply("magisk --denylist status", "", exitCode = 1)
        shell.reply("getprop ro.boot.slot_suffix", "_b\n")
    }

    @Test fun statusReadsVersionZygiskAndRamdisk() = runBlocking {
        installedShell()
        val s = engine.status().ok()
        assertTrue(s.installed)
        assertEquals("31.1", s.version)
        assertEquals(31100, s.versionCode)
        assertEquals("/debug_ramdisk", s.path)
        assertTrue(s.zygisk)
        assertFalse(s.denylistEnforced)
        assertTrue(s.ramdisk)
    }

    @Test fun denylistStatusTextWinsOverExitCode() = runBlocking {
        installedShell()
        shell.reply("magisk --denylist status", "Denylist is enforced\n", exitCode = 0)
        assertTrue(engine.status().ok().denylistEnforced)
        shell.reply("magisk --denylist status", "Denylist is not enforced\n", exitCode = 0)
        assertFalse(engine.status().ok().denylistEnforced)
    }

    @Test fun legacySystemAsRootHasNoRamdisk() = runBlocking {
        installedShell()
        shell.reply("getprop ro.boot.slot_suffix", "")
        shell.reply("getprop ro.build.system_root_image", "true\n")
        assertFalse(engine.status().ok().ramdisk)
    }

    @Test fun missingMagiskIsNotInstalledNotAnError() = runBlocking {
        // no replies: every command exits 127
        assertEquals(false, engine.status().ok().installed)
    }

    @Test fun statusWithoutRootIsNoRoot() = runBlocking {
        shell.rootAvailable = false
        assertTrue(engine.status().err() is OpError.NoRoot)
    }

    @Test fun garbageVersionCodeBecomesMinusOne() = runBlocking {
        installedShell()
        shell.reply("magisk -V", "not a number\n")
        assertEquals(-1, engine.status().ok().versionCode)
    }

    // ---- grants (MG-18..MG-27) ----

    @Test fun grantsFromFixtureMapPackagesAndSkipMalformedRows() = runBlocking {
        shell.reply(
            sql("SELECT * FROM policies"),
            fixture("policies.txt") + "uid=notanumber|policy=2\ngarbage\nuid=1010357|policy=3|until=1900000000|logging=0|notification=0\n",
        )
        shell.reply(
            "pm list packages -U --user all",
            fixture("packages.txt") + "package:com.example.app10357 uid:10357\n" +
                "package:com.example.app10357 uid:1010357\n",
        )
        val grants = engine.grants().ok()
        assertEquals(18 + 1, grants.size)
        val owner = grants.first { it.uid == 10357 }
        assertEquals(listOf("com.example.app10357"), owner.packages)
        assertTrue(owner.isAllowed)
        val user10 = grants.first { it.uid == 1010357 }
        assertEquals(listOf("com.example.app10357"), user10.packages)
        assertTrue(user10.isRestricted)
        assertEquals(1900000000L, user10.until)
        assertFalse(user10.logging)
        assertFalse(user10.notify)
    }

    @Test fun grantFallsBackToOwnersPackagesWhenUserListingLacksThem() = runBlocking {
        shell.reply(sql("SELECT * FROM policies"), "uid=1010357|policy=2|until=0|logging=1|notification=1\n")
        shell.reply("pm list packages -U --user all", "", exitCode = 1, stderr = "bad option")
        shell.reply("pm list packages -U", "package:com.example.app10357 uid:10357\n")
        assertEquals(listOf("com.example.app10357"), engine.grants().ok().single().packages)
    }

    @Test fun grantsListFailureIsCommandFailed() = runBlocking {
        shell.reply(sql("SELECT * FROM policies"), "", exitCode = 1, stderr = "db locked")
        val e = engine.grants().err() as OpError.CommandFailed
        assertEquals(1, e.exitCode)
        assertEquals("db locked", e.stderr)
    }

    @Test fun grantWithoutPackageListingStillLists() = runBlocking {
        shell.reply(sql("SELECT * FROM policies"), "uid=10357|policy=2|until=0|logging=1|notification=1\n")
        shell.reply("pm list packages -U --user all", "", exitCode = 1)
        shell.reply("pm list packages -U", "", exitCode = 1)
        assertEquals(emptyList<String>(), engine.grants().ok().single().packages)
    }

    private suspend fun assertSql(expected: String, block: suspend () -> Outcome<Unit>) {
        shell.reply(sql(expected), "")
        assertTrue(block() is Outcome.Ok)
        assertEquals(listOf(sql(expected)), shell.commands.filter { it != sql("SELECT * FROM settings") })
        shell.clearCommands()
    }

    private fun multiuser(mode: Int) = shell.reply(sql("SELECT * FROM settings"), "key=multiuser_mode|value=$mode\n")

    @Test fun setGrantWritesOneReplaceRow() = runBlocking {
        multiuser(2)
        assertSql("REPLACE INTO policies (uid,policy,until,logging,notification) VALUES(10357,2,0,1,1)") {
            engine.setGrant(Grant(uid = 10357, policy = Policy.ALLOW))
        }
        assertSql("REPLACE INTO policies (uid,policy,until,logging,notification) VALUES(1010357,3,1765000000,0,0)") {
            engine.setGrant(Grant(1010357, policy = Policy.RESTRICT, until = 1765000000, logging = false, notify = false))
        }
    }

    private val updateSql = "UPDATE policies SET policy=3,until=0,logging=1,notification=1 WHERE uid=10357 AND " +
        "policy=2 AND until=0 AND logging=1 AND notification=1"
    private val rowSql = "SELECT * FROM policies WHERE uid=10357"
    private val allowed = Grant(10357, policy = Policy.ALLOW)

    @Test fun updateGrantChangesTheRowOnlyWhileItStillHasTheValuesRead() = runBlocking {
        multiuser(2)
        shell.reply(sql(updateSql), "")
        shell.reply(sql(rowSql), "uid=10357|policy=3|until=0|logging=1|notification=1\n")
        assertTrue(engine.updateGrant(allowed, allowed.copy(policy = Policy.RESTRICT)) is Outcome.Ok)
        // Never a REPLACE: a row deleted meanwhile must stay deleted.
        assertTrue(shell.commands.none { it.contains("REPLACE") })
    }

    @Test fun updateGrantFailsWhenTheRowWasRevokedOrChanged() = runBlocking {
        multiuser(2)
        shell.reply(sql(updateSql), "")
        shell.reply(sql(rowSql), "")
        assertEquals(OpError.Failed(GRANT_CHANGED), engine.updateGrant(allowed, allowed.copy(policy = Policy.RESTRICT)).err())
        shell.reply(sql(rowSql), "uid=10357|policy=1|until=0|logging=1|notification=1\n")
        assertEquals(OpError.Failed(GRANT_CHANGED), engine.updateGrant(allowed, allowed.copy(policy = Policy.RESTRICT)).err())
    }

    @Test fun updateGrantRejectsBadInputBeforeAnyCommand() = runBlocking {
        assertTrue(engine.updateGrant(allowed, allowed.copy(uid = 10358)).err() is OpError.InvalidInput)
        assertTrue(engine.updateGrant(allowed, allowed.copy(policy = Policy.QUERY)).err() is OpError.InvalidInput)
        assertTrue(engine.updateGrant(allowed, allowed.copy(until = -1)).err() is OpError.InvalidInput)
        assertEquals(emptyList<String>(), shell.commands)
    }

    @Test fun systemUidsAreStoredAsBareAppId() = runBlocking {
        multiuser(2)
        assertSql("REPLACE INTO policies (uid,policy,until,logging,notification) VALUES(2000,1,0,1,1)") {
            engine.setGrant(Grant(uid = 2000, policy = Policy.DENY))
        }
        assertSql("DELETE FROM policies WHERE uid=2000") { engine.revokeGrant(1002000) }
        assertEquals(1010357, MagiskEngine.uidOf(10, 10357))
    }

    @Test fun grantWithQueryPolicyDeletesTheRow() = runBlocking {
        multiuser(2)
        assertSql("DELETE FROM policies WHERE uid=10357") { engine.setGrant(Grant(10357, policy = Policy.QUERY)) }
    }

    @Test fun ownerManagedKeysEveryUsersCopyByAppId() = runBlocking {
        multiuser(1)
        assertSql("REPLACE INTO policies (uid,policy,until,logging,notification) VALUES(10357,2,0,1,1)") {
            engine.setGrant(Grant(uid = 1010357, policy = Policy.ALLOW))
        }
        assertSql("REPLACE INTO policies (uid,policy,until,logging,notification) VALUES(10357,1,0,1,1)") {
            engine.setGrant(Grant(uid = 10357, policy = Policy.DENY))
        }
        assertSql("DELETE FROM policies WHERE uid=10357") { engine.revokeGrant(1010357) }
    }

    @Test fun ownerOnlyHasPolicyRowsForTheOwnersAppsOnly() = runBlocking {
        multiuser(0)
        assertSql("REPLACE INTO policies (uid,policy,until,logging,notification) VALUES(10357,2,0,1,1)") {
            engine.setGrant(Grant(uid = 10357, policy = Policy.ALLOW))
        }
        assertTrue(engine.setGrant(Grant(1010357, policy = Policy.ALLOW)).err() is OpError.InvalidInput)
        assertTrue(engine.revokeGrant(1010357).err() is OpError.InvalidInput)
        assertEquals(emptyList<String>(), shell.commands.filter { it.contains("policies") })
    }

    @Test fun anUnreadableOrMissingModeIsOwnerOnlyLikeMagisksDefault() = runBlocking {
        shell.reply(sql("SELECT * FROM settings"), "")
        assertTrue(engine.setGrant(Grant(1010357, policy = Policy.ALLOW)).err() is OpError.InvalidInput)
        shell.reply(sql("SELECT * FROM settings"), "", exitCode = 1, stderr = "locked")
        assertTrue(engine.setGrant(Grant(10357, policy = Policy.ALLOW)).err() is OpError.CommandFailed)
    }

    @Test fun policyKeyFollowsTheMultiuserMode() {
        assertEquals(1010357, MagiskEngine.policyUid(1010357, MultiuserMode.USER))
        assertEquals(10357, MagiskEngine.policyUid(1010357, MultiuserMode.OWNER_MANAGED))
        assertEquals(10357, MagiskEngine.policyUid(10357, MultiuserMode.OWNER_ONLY))
        assertEquals(null, MagiskEngine.policyUid(1010357, MultiuserMode.OWNER_ONLY))
        assertEquals(2000, MagiskEngine.policyUid(1002000, MultiuserMode.USER))
        assertEquals(null, MagiskEngine.policyUid(1002000, MultiuserMode.OWNER_ONLY))
    }

    @Test fun invalidGrantsRunNothing() = runBlocking {
        assertTrue(engine.setGrant(Grant(-1, policy = Policy.ALLOW)).err() is OpError.InvalidInput)
        assertTrue(engine.setGrant(Grant(10357, policy = Policy.ALLOW, until = -5)).err() is OpError.InvalidInput)
        assertTrue(engine.revokeGrant(-3).err() is OpError.InvalidInput)
        assertEquals(emptyList<String>(), shell.commands)
    }

    @Test fun grantWriteFailureSurfaces() = runBlocking {
        multiuser(2)
        shell.reply(sql("DELETE FROM policies WHERE uid=10357"), "", exitCode = 2, stderr = "readonly database")
        assertEquals(OpError.CommandFailed(2, "readonly database"), engine.revokeGrant(10357).err())
    }

    @Test fun pruneDeletesExpiredRowsAtTheClockTime() = runBlocking {
        val now = clock.instant().epochSecond
        assertSql("DELETE FROM policies WHERE (until > 0 AND until < $now) OR until < 0") { engine.pruneExpiredGrants() }
    }

    // ---- settings (MG-30..MG-33, MG-37) ----

    @Test fun settingsMergeStoredRowsOverDefaults() = runBlocking {
        shell.reply(sql("SELECT * FROM settings"), fixture("settings.txt") + "key=mnt_ns|value=2\nkey=bad|value=x\n")
        val s = engine.settings().ok()
        assertEquals(1, s[SettingKey.ZYGISK])
        assertEquals(2, s[SettingKey.MOUNT_NAMESPACE])
        assertEquals(0, s[SettingKey.MULTIUSER_MODE])
        assertEquals(3, s["root_access"])
        assertFalse("bad" in s)
    }

    @Test fun setSettingQuotesKeyAndRejectsBadKeys() = runBlocking {
        assertSql("REPLACE INTO settings (key,value) VALUES('zygisk',0)") { engine.setSetting(SettingKey.ZYGISK, 0) }
        assertTrue(engine.setSetting("x'); DROP TABLE policies;--", 1).err() is OpError.InvalidInput)
        assertTrue(engine.setSetting("Zygisk", 1).err() is OpError.InvalidInput)
        assertEquals(emptyList<String>(), shell.commands)
    }

    // ---- denylist (MG-38, MG-40..MG-42) ----

    @Test fun denyListParsesRowsAndDropsMalformedOnes() = runBlocking {
        shell.reply("magisk --denylist ls", "com.bank.app|com.bank.app\ncom.bank.app|com.bank.app:remote\nnopipe\n|x\n")
        assertEquals(
            listOf(DenyEntry("com.bank.app", "com.bank.app"), DenyEntry("com.bank.app", "com.bank.app:remote")),
            engine.denyList().ok(),
        )
    }

    @Test fun emptyDenyListFixtureIsEmpty() = runBlocking {
        shell.reply("magisk --denylist ls", fixture("denylist.txt"))
        assertEquals(emptyList<DenyEntry>(), engine.denyList().ok())
    }

    @Test fun denyAddRemoveEnableDisable() = runBlocking {
        shell.reply("magisk --denylist add 'com.bank.app' 'com.bank.app:remote'", "")
        shell.reply("magisk --denylist rm 'com.bank.app' 'com.bank.app'", "")
        shell.reply("magisk --denylist enable", "")
        shell.reply("magisk --denylist disable", "", exitCode = 1, stderr = "daemon not running")
        assertTrue(engine.addDeny(DenyEntry("com.bank.app", "com.bank.app:remote")) is Outcome.Ok)
        assertTrue(engine.removeDeny(DenyEntry("com.bank.app", "com.bank.app")) is Outcome.Ok)
        assertTrue(engine.setDenylistEnforced(true) is Outcome.Ok)
        assertTrue(engine.setDenylistEnforced(false).err() is OpError.CommandFailed)
        assertEquals(emptyList<String>(), shell.unmatched)
    }

    @Test fun denyRejectsUncheckedNames() = runBlocking {
        assertTrue(engine.addDeny(DenyEntry("a b", "x")).err() is OpError.InvalidInput)
        assertTrue(engine.addDeny(DenyEntry("com.x.y", "p; reboot")).err() is OpError.InvalidInput)
        assertTrue(engine.removeDeny(DenyEntry("com.x.y", "$(id)")).err() is OpError.InvalidInput)
        assertEquals(emptyList<String>(), shell.commands)
    }

    // ---- modules (MG-43..MG-49) ----

    private fun moduleDir(id: String, entries: String, prop: String?) {
        shell.reply("ls -A1 '/data/adb/modules/$id'", entries)
        if (prop != null) shell.reply("cat '/data/adb/modules/$id/module.prop'", prop)
    }

    @Test fun modulesCombinePropsAndFlagFiles() = runBlocking {
        shell.reply("ls -1 '/data/adb/modules'", "encore\nqs_icon_fix\nghost\nlost+found\nbad name\n")
        moduleDir("encore", "action.sh\nmodule.prop\nservice.sh\nwebroot\n", fixture("modules/encore/module.prop"))
        moduleDir("qs_icon_fix", "disable\nmodule.prop\nremove\nupdate\n", fixture("modules/qs_icon_fix/module.prop"))
        moduleDir("ghost", "system\n", null) // no module.prop: still listed under its folder name
        val mods = engine.modules().ok()
        assertEquals(listOf("encore", "ghost", "qs_icon_fix"), mods.map { it.id })
        val encore = mods[0]
        assertEquals("Encore Tweaks", encore.name)
        assertEquals(1571, encore.versionCode)
        assertTrue(encore.enabled && encore.hasAction && encore.hasWebUi)
        assertEquals("https://encore.rem01gaming.dev/api/update.json", encore.updateJson)
        assertEquals("ghost", mods[1].name)
        val qs = mods[2]
        assertTrue(!qs.enabled && qs.pendingRemove && qs.pendingUpdate && !qs.hasAction)
    }

    @Test fun folderNameWinsOverPropId() = runBlocking {
        shell.reply("ls -1 '/data/adb/modules'", "folder\n")
        moduleDir("folder", "module.prop\n", "id=other\nname=Other\n")
        assertEquals("folder", engine.modules().ok().single().id)
    }

    @Test fun unreadableModuleFolderIsSkipped() = runBlocking {
        shell.reply("ls -1 '/data/adb/modules'", "a1\nb2\n")
        shell.reply("ls -A1 '/data/adb/modules/a1'", "", exitCode = 1, stderr = "denied")
        moduleDir("b2", "module.prop\n", "id=b2\nname=Bee\n")
        assertEquals(listOf("b2"), engine.modules().ok().map { it.id })
    }

    @Test fun noModulesFolderMeansEmptyOtherFailuresSurface() = runBlocking {
        shell.reply("ls -1 '/data/adb/modules'", "", exitCode = 1, stderr = "ls: /data/adb/modules: No such file or directory")
        assertEquals(emptyList<Any>(), engine.modules().ok())
        shell.reply("ls -1 '/data/adb/modules'", "", exitCode = 1, stderr = "Permission denied")
        assertTrue(engine.modules().err() is OpError.CommandFailed)
    }

    @Test fun enableDisableRemoveRestoreTouchFlagFiles() = runBlocking {
        val d = "[ -d '/data/adb/modules/encore' ] && "
        shell.reply(d + "touch '/data/adb/modules/encore/disable'", "")
        shell.reply(d + "rm -f '/data/adb/modules/encore/disable'", "")
        shell.reply(d + "touch '/data/adb/modules/encore/remove'", "")
        shell.reply(d + "rm -f '/data/adb/modules/encore/remove'", "")
        assertTrue(engine.setModuleEnabled("encore", false) is Outcome.Ok)
        assertTrue(engine.setModuleEnabled("encore", true) is Outcome.Ok)
        assertTrue(engine.setModuleRemoved("encore", true) is Outcome.Ok)
        assertTrue(engine.setModuleRemoved("encore", false) is Outcome.Ok)
        assertEquals(emptyList<String>(), shell.unmatched)
    }

    @Test fun missingModuleFolderFailsTheFlagChange() = runBlocking {
        shell.reply("[ -d '/data/adb/modules/gone' ] && touch '/data/adb/modules/gone/disable'", "", exitCode = 1)
        assertTrue(engine.setModuleEnabled("gone", false).err() is OpError.CommandFailed)
    }

    @Test fun moduleIdsAreValidatedBeforeAnyCommand() = runBlocking {
        for (bad in listOf("../x", "a b", "x;rm -rf /", "", "9lives")) {
            assertTrue(engine.setModuleEnabled(bad, true).err() is OpError.InvalidInput)
            assertTrue(engine.setModuleRemoved(bad, true).err() is OpError.InvalidInput)
            val ev = engine.runAction(bad).toList()
            assertEquals(ShellEvent.Exit(MagiskEngine.EXIT_INVALID), ev.last())
        }
        assertEquals(emptyList<String>(), shell.commands)
    }

    @Test fun actionStreamsOutputThenExit() = runBlocking {
        val cmd = "cd '/data/adb/modules/encore' && BOOTMODE=true ASH_STANDALONE=1 /data/adb/magisk/busybox sh ./action.sh"
        shell.reply(cmd, "Cleaning up\nDone\n", exitCode = 3, stderr = "warn")
        val ev = engine.runAction("encore").toList()
        assertEquals(
            listOf(
                ShellEvent.Line("Cleaning up"), ShellEvent.Line("Done"),
                ShellEvent.Line("warn", isError = true), ShellEvent.Exit(3),
            ),
            ev,
        )
    }

    @Test fun installModuleUsesMagiskInstallerAndQuotesPath() = runBlocking {
        shell.reply("magisk --install-module '/sdcard/Download/it'\\''s.zip'", "- Done\n")
        val ev = engine.installModule("/sdcard/Download/it's.zip").toList()
        assertEquals(listOf<ShellEvent>(ShellEvent.Line("- Done"), ShellEvent.Exit(0)), ev)
        assertEquals(
            ShellEvent.Exit(MagiskEngine.EXIT_INVALID),
            engine.installModule("relative.zip").toList().last(),
        )
        assertEquals(
            ShellEvent.Exit(MagiskEngine.EXIT_INVALID),
            engine.installModule("/sdcard/../data/x.zip").toList().last(),
        )
    }

    @Test fun systemlessHostsCreatesModuleOnlyWhenAbsent() = runBlocking {
        assertTrue(engine.createSystemlessHosts().err() is OpError.CommandFailed) // 127: nothing recorded
        val cmd = shell.commands.single()
        assertTrue(cmd.startsWith("[ -d '/data/adb/modules/hosts' ] || {"))
        assertTrue(cmd.contains("cp /system/etc/hosts '/data/adb/modules/hosts/system/etc'/hosts"))
        assertTrue(cmd.contains("touch '/data/adb/modules/hosts/update'"))
    }

    // ---- logs (MG-34..MG-36) ----

    @Test fun engineLogParsesFixtureOldestFirst() = runBlocking {
        shell.reply("cat '/cache/magisk.log'", fixture("magisk_log.txt"))
        val log = engine.engineLog().ok()
        assertTrue(log.size > 20)
        assertEquals("03-11 17:44:58.488", log.first().timestamp)
        assertTrue(log.any { it.message == "su: request rejected (10357)" })
    }

    @Test fun missingEngineLogIsEmptyOtherErrorsSurface() = runBlocking {
        shell.reply("cat '/cache/magisk.log'", "", exitCode = 1, stderr = "cat: /cache/magisk.log: No such file or directory")
        assertEquals(emptyList<Any>(), engine.engineLog().ok())
        shell.reply("cat '/cache/magisk.log'", "", exitCode = 1, stderr = "Permission denied")
        assertTrue(engine.engineLog().err() is OpError.CommandFailed)
    }

    @Test fun clearEngineLogTruncatesTheFile() = runBlocking {
        val cmd = "if [ -f '/cache/magisk.log' ]; then : > '/cache/magisk.log'; fi"
        shell.reply(cmd, "")
        assertTrue(engine.clearEngineLog() is Outcome.Ok)
        assertEquals(listOf(cmd), shell.commands)
    }

    private val suLogCmd = "if [ -f '/data/user_de/0/com.topjohnwu.magisk/databases/sulogs.db' ]; then sqlite3 -separator '|' " +
        "'/data/user_de/0/com.topjohnwu.magisk/databases/sulogs.db' " +
        "'SELECT time,fromUid,fromPid,toUid,action,packageName,appName,context,gids,command FROM logs ORDER BY time DESC'; else exit 66; fi"

    @Test fun suLogRowsMapActionsAndKeepPipesInCommand() = runBlocking {
        shell.reply(
            suLogCmd,
            "1765000000000|1010357|4242|0|2|com.example.app10357|App|u:r:magisk:s0|1065,3003|sh -c 'a|b'\n" +
                "1764999000000|10300|77|0|1|com.example.x|X|u:r:su:s0||id\n" +
                "1764998000000|10301|78|0|3|com.example.y|Y|ctx|0|id\n" +
                "1764997000000|10302|79|0|0|com.example.z|Z|ctx|0|id\n" +
                "truncated|row\n" +
                "x|1|2|3|2|p|a|c|g|cmd\n",
        )
        val rows = engine.suLog().ok()
        assertEquals(4, rows.size)
        assertEquals(1010357, rows[0].fromUid)
        assertEquals(SuAction.ALLOW, rows[0].action)
        assertEquals("sh -c 'a|b'", rows[0].command)
        assertEquals("1065,3003", rows[0].gids)
        assertEquals(listOf(SuAction.ALLOW, SuAction.DENY, SuAction.RESTRICT, SuAction.ASK), rows.map { it.action })
    }

    @Test fun suLogWithoutDatabaseOrSqliteIsUnavailableNotEmpty() = runBlocking {
        shell.reply(suLogCmd, "", exitCode = 66) // no sulogs.db: the official app is gone
        assertEquals(OpError.Unavailable("Usage history"), engine.suLog().err())
        shell.reply(suLogCmd, "", exitCode = 127, stderr = "sqlite3: not found")
        assertEquals(OpError.Unavailable("Usage history"), engine.suLog().err())
        shell.reply(suLogCmd, "") // database present, no rows: a genuinely empty log
        assertEquals(emptyList<Any>(), engine.suLog().ok())
        shell.reply(suLogCmd, "", exitCode = 1, stderr = "database is locked")
        assertEquals(OpError.CommandFailed(1, "database is locked"), engine.suLog().err())
    }

    // ---- refused attempts (D3) ----

    @Test fun refusedAttemptsAreParsedFromTheFollowedLog() = runBlocking {
        shell.reply(
            "tail -n 0 -F '/cache/magisk.log'",
            "12-05 15:35:04.073  1574  1596 W : su: request rejected (10357)\n" +
                "12-05 15:35:05.000  1574  1596 I : * Running service scripts\n" +
                "12-05 15:35:06.500  1574  8102 W : su: request rejected (1010357)\n" +
                "12-05 15:35:07.500  1574  8102 W : su: request rejected (x)\n",
            stderr = "tail: noise",
        )
        val a = engine.refusedAttempts().toList()
        assertEquals(listOf(10357, 1010357), a.map { it.uid })
        assertEquals(Instant.parse("2026-12-05T15:35:04.073Z").toEpochMilli(), a[0].timeMillis)
    }

    @Test fun decemberLineReadInJanuaryBelongsToLastYear() = runBlocking {
        val jan = MagiskEngine(shell, Clock.fixed(Instant.parse("2027-01-01T00:00:10Z"), ZoneOffset.UTC))
        shell.reply("tail -n 0 -F '/cache/magisk.log'", "12-31 23:59:50.000  1  1 W : su: request rejected (10357)\n")
        assertEquals(
            Instant.parse("2026-12-31T23:59:50Z").toEpochMilli(),
            jan.refusedAttempts().toList().single().timeMillis,
        )
    }

    @Test fun refusedLogSpecNamesTheLogAndReadsTheUidTheEngineReads() {
        val spec = engine.refusedLogSpec!!
        assertEquals("/cache/magisk.log", spec.path)
        assertEquals(10357, spec.uidOf("12-05 15:35:04.073  1574  1596 W : su: request rejected (10357)"))
        assertEquals(null, spec.uidOf("12-05 15:35:04.073  1574  1596 W : su: request rejected (x)"))
        assertEquals(null, spec.uidOf("12-05 15:35:05.000  1574  1596 I : * Running service scripts"))
    }

    // ---- reboot ----

    @Test fun rebootTargets() = runBlocking {
        for ((t, arg) in listOf(
            RebootTarget.SYSTEM to "", RebootTarget.SOFT to " userspace", RebootTarget.BOOTLOADER to " bootloader",
            RebootTarget.DOWNLOAD to " download",
        )) {
            shell.reply("/system/bin/svc power reboot$arg || /system/bin/reboot$arg", "")
            assertTrue(engine.reboot(t) is Outcome.Ok)
        }
        shell.reply("/system/bin/input keyevent 26", "")
        shell.reply("/system/bin/svc power reboot recovery || /system/bin/reboot recovery", "")
        shell.clearCommands()
        assertTrue(engine.reboot(RebootTarget.RECOVERY) is Outcome.Ok)
        assertEquals("/system/bin/input keyevent 26", shell.commands.first())
        assertEquals(emptyList<String>(), shell.unmatched)
    }

    @Test fun safeModeSetsBootloopCounterBeforeRebooting() = runBlocking {
        val set = sql("REPLACE INTO settings (key,value) VALUES('bootloop',2)")
        shell.reply(set, "")
        shell.reply("/system/bin/svc power reboot || /system/bin/reboot", "")
        assertTrue(engine.reboot(RebootTarget.SAFE_MODE) is Outcome.Ok)
        assertEquals(set, shell.commands.first())
    }

    @Test fun safeModeDoesNotRebootWhenTheCounterCannotBeWritten() = runBlocking {
        shell.reply(sql("REPLACE INTO settings (key,value) VALUES('bootloop',2)"), "", exitCode = 1, stderr = "locked")
        assertTrue(engine.reboot(RebootTarget.SAFE_MODE).err() is OpError.CommandFailed)
        assertEquals(1, shell.commands.size)
    }

    // ---- scope ----

    @Test fun bootImageWorkIsNotOfferedWithoutTheScriptRunner() = runBlocking {
        for (c in listOf(Capability.INSTALL_PATCH, Capability.INSTALL_DIRECT, Capability.INSTALL_INACTIVE_SLOT,
            Capability.RESTORE_STOCK, Capability.UNINSTALL, Capability.FIX_ENVIRONMENT)) {
            assertFalse(c in engine.capabilities)
        }
        for (flow in listOf(
            engine.restoreStock(APK, plan), engine.uninstall(APK, plan), engine.fixEnvironment(APK),
            engine.install(InstallOptions(InstallMethod.DIRECT, APK)),
        )) {
            assertEquals(ShellEvent.Exit(MagiskEngine.EXIT_UNSUPPORTED), flow.toList().last())
        }
        assertEquals(emptyList<String>(), shell.commands)
        assertTrue(engine.bootTarget().err() is OpError.Unsupported)
    }

    private val plan = WritePlan(WriteKind.RESTORE, listOf(BootImage("boot_b", "/dev/block/by-name/boot_b", "_b")), BackupState(present = false))

    private companion object {
        const val APK = "/data/local/tmp/Magisk.apk"
    }
}
