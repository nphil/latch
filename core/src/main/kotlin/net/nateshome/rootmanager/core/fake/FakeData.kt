package net.nateshome.rootmanager.core.fake

import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.engine.BackupState
import net.nateshome.rootmanager.core.engine.BootImage
import net.nateshome.rootmanager.core.engine.BootTarget
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.InstallDefaults
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.LogLevel
import net.nateshome.rootmanager.core.engine.LogLine
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.engine.SuAction
import net.nateshome.rootmanager.core.engine.SuLogEntry
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.xposed.FrameworkStatus
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.core.xposed.XModule

/**
 * Realistic sample data for previews, screenshots and tests. It mirrors the reduced fixtures
 * (Magisk 31.1, five modules, Vector 2.2). Nothing here is real device data.
 */
object FakeData {
    /** Fixed "now" (epoch millis) so screenshots are stable: 2026-12-05 15:50:00 UTC. */
    const val NOW_MILLIS = 1_796_485_800_000L

    val magiskStatus = EngineStatus(
        installed = true,
        version = "31.1",
        versionCode = 31100,
        zygisk = true,
        denylistEnforced = false,
        ramdisk = true,
        path = "/debug_ramdisk",
    )

    /** A newer engine release, for the update card. */
    val magiskUpdate = Update(current = "31.1", latest = "31.2", url = "https://github.com/topjohnwu/Magisk/releases/tag/v31.2")

    val magiskSettings: Map<String, Int> = mapOf(
        SettingKey.ZYGISK to 1,
        SettingKey.ROOT_ACCESS to 3,
        SettingKey.BOOTLOOP to 0,
        SettingKey.MULTIUSER_MODE to 0,
        SettingKey.MOUNT_NAMESPACE to 1,
        SettingKey.SU_RESTRICT to 0,
        SettingKey.SU_NOTIFICATION to 2,
    )

    /** Five modules. Flags mirror the fixtures; one is disabled, three have action and web UI. */
    val modules = listOf(
        Module(
            id = "AshLooper", name = "AshReXcue BootLoop Protector", version = "10.1", versionCode = 201,
            author = "AshBorn (@Ripper_Hybrid)",
            description = "Status: Mode DM | Threshold: 2 boots | Timeout: 25s | Stability: On (60s)",
            enabled = true, hasAction = true, hasWebUi = true,
            updateJson = "https://ashrexcue.pages.dev/assets/update.json",
        ),
        Module(
            id = "encore", name = "Encore Tweaks", version = "5.2.2 (1571-47cdb70-main)", versionCode = 1571,
            author = "Rem01Gaming", description = "[Tweaks applied successfully] Special performance module for your device.",
            enabled = true, hasAction = true, hasWebUi = true,
            updateJson = "https://encore.rem01gaming.dev/api/update.json",
        ),
        Module(
            id = "qs_icon_fix", name = "QS Icon Fix (Extra dim, Mic access)", version = "1.0", versionCode = 1,
            author = "Sample Author",
            description = "Redraws the Extra dim and Mic access Quick Settings icons. Resource overlay only; remove the module to revert.",
            enabled = false,
        ),
        Module(
            id = "stevenblock", name = "StevenBlock", version = "v2.0", versionCode = 2000,
            author = "mikropsoft", description = "hBlock + 1 add-on, 495,870 domains blocked",
            enabled = true, hasAction = true, hasWebUi = true,
            updateJson = "https://raw.githubusercontent.com/mikropsoft/StevenBlock/main/update.json",
        ),
        Module(
            id = "zygisk_vector", name = "Vector", version = "v2.2 (3080-88f8e1fa-JingMatrix-Vector)", versionCode = 3080,
            author = "JingMatrix",
            description = "A modern, Xposed-compatible framework for Android application hooking.",
            enabled = true, hasAction = true,
            updateJson = "https://raw.githubusercontent.com/JingMatrix/Vector/master/zygisk/update.json",
        ),
    )

    /** Newer module versions, keyed by module id (for the update queue). */
    val moduleUpdates = mapOf(
        "stevenblock" to Update("v2.0", "v2.1", "https://example.org/stevenblock-v2.1.zip"),
    )

    val grants = listOf(
        Grant(10350, listOf("com.termux"), Policy.ALLOW, until = 0, logging = true, notify = true),
        Grant(10328, listOf("com.example.shell"), Policy.ALLOW, until = 0, logging = true, notify = false),
        Grant(10322, listOf("com.example.files", "com.example.files.pro"), Policy.ALLOW, until = 0),
        Grant(10323, listOf("com.example.backup"), Policy.RESTRICT, until = 0),
        Grant(10324, listOf("com.example.tweaker"), Policy.ALLOW, until = NOW_MILLIS / 1000 + 600),
        Grant(10291, listOf("com.example.adblock"), Policy.DENY, until = 0, notify = false),
        Grant(10357, listOf("com.example.probe"), Policy.DENY),
    )

    /** Apps for the grants and DenyList rows: shared uid (10322), a second user (1010402), system and core. */
    val apps = listOf(
        AppInfo("com.termux", "Terminal", 10350, installTime = 100, updateTime = 400),
        AppInfo("com.example.shell", "Shell Tools", 10328, installTime = 200, updateTime = 200),
        AppInfo("com.example.files", "Files", 10322, installTime = 300, updateTime = 300),
        AppInfo("com.example.files.pro", "Files Pro", 10322, installTime = 301, updateTime = 301),
        AppInfo("com.example.backup", "Backup", 10323, installTime = 150, updateTime = 500),
        AppInfo("com.example.tweaker", "Tweaker", 10324, installTime = 50, updateTime = 60),
        AppInfo("com.example.adblock", "Ad Block", 10291),
        AppInfo("com.example.probe", "Probe", 10357),
        AppInfo("com.example.bank", "Bank", 10400, processes = listOf("com.example.bank", "com.example.bank:service", "com.example.bank:push")),
        AppInfo("com.example.wallet", "Wallet", 10401),
        AppInfo("com.example.maps", "Maps", 10402),
        AppInfo("com.example.maps", "Maps", 1010402),
        AppInfo("com.example.mail", "Mail", 10403),
        AppInfo("com.android.settings", "Settings", 1000, isSystem = true),
        AppInfo("android", "Android System", 1000, isSystem = true, isCore = true),
    )

    val denyList = listOf(
        DenyEntry("com.example.bank", "com.example.bank"),
        DenyEntry("com.example.bank", "com.example.bank:service"),
        DenyEntry("com.example.wallet", "com.example.wallet"),
    )

    val suLog = listOf(
        SuLogEntry(NOW_MILLIS - 60_000, 10350, 8102, 0, "com.termux", "Terminal", "/system/bin/sh", SuAction.ALLOW, "u:r:untrusted_app:s0", "3003,9997"),
        SuLogEntry(NOW_MILLIS - 3_600_000, 10357, 7710, 0, "com.example.probe", "Probe", "/system/bin/sh", SuAction.DENY, "u:r:untrusted_app:s0"),
        SuLogEntry(NOW_MILLIS - 7_200_000, 10323, 6120, 0, "com.example.backup", "Backup", "/system/bin/tar", SuAction.RESTRICT, "u:r:untrusted_app:s0"),
    )

    val engineLog = listOf(
        LogLine("12-05 15:34:52.101", 1574, 1574, LogLevel.INFO, "Magisk 31.1(31100) daemon started"),
        LogLine("12-05 15:34:52.490", 1574, 1596, LogLevel.INFO, "** post-fs-data mode running"),
        LogLine("12-05 15:34:53.035", 1574, 1596, LogLevel.INFO, "** late_start service mode running"),
        LogLine("12-05 15:35:03.256", 1574, 1596, LogLevel.INFO, "** boot-complete triggered"),
        LogLine("12-05 15:35:04.073", 1574, 1596, LogLevel.WARN, "su: request rejected (10357)"),
    )

    val vectorStatus = FrameworkStatus(
        version = "2.2", versionCode = 3080, apiVersion = 102, enabledModules = 6, statusNotification = true,
    )

    val xModules = listOf(
        XModule("com.example.app1", 10291, enabled = false),
        XModule("com.example.app2", 10317, enabled = true),
        XModule("com.example.app3", 10330, enabled = true),
        XModule("com.example.app4", 10292, enabled = true),
        XModule("com.example.app5", 10300, enabled = true),
        XModule("com.example.app6", 10332, enabled = true),
        XModule("com.example.app7", 10356, enabled = false),
        XModule("com.example.app8", 10357, enabled = true),
    )

    /** Scope per module package; modules not listed have an empty scope. */
    val xScopes: Map<String, List<ScopeEntry>> = mapOf(
        "com.example.app2" to listOf(
            ScopeEntry.FRAMEWORK,
            ScopeEntry("com.android.settings"),
            ScopeEntry("com.android.systemui"),
            ScopeEntry("com.android.camera"),
        ),
        "com.example.app3" to listOf(ScopeEntry("com.android.phone"), ScopeEntry("com.android.incallui")),
        "com.example.app5" to listOf(ScopeEntry("com.android.thememanager")),
    )

    val vectorLog = listOf(
        "[ 2026-12-05T15:34:55.120 W/Vector ] daemon started, version 2.2 (3080)",
        "[ 2026-12-05T15:35:06.442 I/Vector ] module com.example.app2 loaded in com.android.settings",
        "[ 2026-12-05T15:35:06.980 I/Vector ] module com.example.app2 loaded in com.android.systemui",
    )

    /** Console lines for a module action or install. */
    val bootTarget = BootTarget(
        active = BootImage("init_boot_b", "/dev/block/by-name/init_boot_b", "_b"),
        inactive = BootImage("init_boot_a", "/dev/block/by-name/init_boot_a", "_a"),
        backup = BackupState(true, "/data/magisk_backup_5f3c0a1d2e9b8c7a6d5e4f3a2b1c0d9e8f7a6b5c", emptyList()),
        defaults = InstallDefaults(keepVerity = true),
    )

    fun consoleLines(title: String): List<String> = listOf(
        "- $title",
        "- Checking environment",
        "- Working",
        "- Done",
    )
}
