package net.nateshome.rootmanager.adapter.vector

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import java.util.Properties
import java.util.zip.ZipFile

/*
 * Module discovery. Logic follows Vector's manager (ModuleDetection.kt, GPL-3.0,
 * Copyright (C) JingMatrix and the Vector contributors).
 */

/** What an installed app says about being an Xposed module. */
data class ModuleManifest(
    val isModule: Boolean = false,
    val isLegacy: Boolean = false,
    val minApiVersion: Int = 0,
    val targetApiVersion: Int = 0,
    /** Packages the module asks to hook; the framework is `system`. */
    val scope: List<String> = emptyList(),
    /** [scope] is the outer limit of what may be listed. Never true while [scope] is empty. */
    val staticScope: Boolean = false,
    val description: String = "",
)

/** What a module asks to hook ([ModuleManifest.scope] as scope entries). */
data class RecommendedScope(val packages: List<String>, val staticScope: Boolean) {
    val isEmpty: Boolean get() = packages.isEmpty()

    /** For user [userId]; `system` stays the user-0 framework row. */
    fun entries(userId: Int = 0): List<ScopeEntry> =
        packages.distinct().map { if (it == ScopeEntry.FRAMEWORK_PACKAGE) ScopeEntry.FRAMEWORK else ScopeEntry(it, userId) }

    companion object {
        val NONE = RecommendedScope(emptyList(), staticScope = false)
    }
}

val ModuleManifest.recommendedScope: RecommendedScope
    get() = if (scope.isEmpty()) RecommendedScope.NONE else RecommendedScope(scope, staticScope)

/** Resolves legacy resource ids (`xposedscope` array, `xposeddescription` string). */
interface LegacyResources {
    fun string(id: Int): String?
    fun stringArray(id: Int): List<String>?
}

object ModuleInspector {
    const val MODERN_ENTRY = "META-INF/xposed/java_init.list"
    const val SCOPE_ENTRY = "META-INF/xposed/scope.list"
    const val MODULE_PROP = "META-INF/xposed/module.prop"
    const val LEGACY_MIN_VERSION = "xposedminversion"
    const val LEGACY_SCOPE = "xposedscope"
    const val LEGACY_DESCRIPTION = "xposeddescription"

    /**
     * [metaData] is the manifest `<meta-data>` (values String or Int); [apks] are the split APKs
     * then the base APK; [manifestDescription] is `android:description`, used by modern modules.
     * Each APK is opened at most once; an unreadable one is skipped.
     */
    fun inspect(
        metaData: Map<String, Any?>,
        apks: List<String>,
        manifestDescription: String,
        resources: LegacyResources,
    ): ModuleManifest {
        for (apk in apks) {
            val modern = runCatching { ZipFile(apk).use { readModern(it, manifestDescription) } }.getOrNull()
            if (modern != null) return modern
        }
        if (!metaData.containsKey(LEGACY_MIN_VERSION)) return ModuleManifest()
        return ModuleManifest(
            isModule = true,
            isLegacy = true,
            minApiVersion = legacyMinApi(metaData[LEGACY_MIN_VERSION]),
            scope = legacyScope(metaData[LEGACY_SCOPE], resources),
            description = legacyDescription(metaData[LEGACY_DESCRIPTION], resources),
        )
    }

    private fun readModern(zip: ZipFile, description: String): ModuleManifest? {
        if (zip.getEntry(MODERN_ENTRY) == null) return null
        var minApi = 0
        var targetApi = 0
        var static = false
        zip.getEntry(MODULE_PROP)?.let { entry ->
            // A bad module.prop costs these fields, not the module.
            runCatching {
                val props = Properties().apply { zip.getInputStream(entry).use { load(it) } }
                minApi = props.getProperty("minApiVersion").leadingInt()
                targetApi = props.getProperty("targetApiVersion").leadingInt()
                static = props.getProperty("staticScope") == "true"
            }
        }
        val scope = zip.getEntry(SCOPE_ENTRY)?.let { e ->
            zip.getInputStream(e).bufferedReader().use { r -> r.readLines().map { it.trim() }.filter { it.isNotEmpty() } }
        }.orEmpty()
        // staticScope with nothing named is a packaging mistake: leave the scope open.
        if (static && scope.isEmpty()) static = false
        return ModuleManifest(
            isModule = true,
            minApiVersion = minApi,
            targetApiVersion = targetApi,
            scope = scope,
            staticScope = static,
            description = description.trim(),
        )
    }

    private fun legacyMinApi(raw: Any?): Int = when (raw) {
        is Int -> raw
        is String -> raw.leadingInt() // "93 (for Android 9)"
        else -> 0
    }

    /** Resource id of a string array, or a `;`-separated string. `android` and `system` swap. */
    private fun legacyScope(raw: Any?, resources: LegacyResources): List<String> {
        val list = when (raw) {
            is Int -> if (raw != 0) runCatching { resources.stringArray(raw) }.getOrNull() else null
            is String -> raw.split(';')
            else -> null
        }.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        return list.map {
            when (it) {
                "android" -> ScopeEntry.FRAMEWORK_PACKAGE
                "system" -> "android"
                else -> it
            }
        }
    }

    private fun legacyDescription(raw: Any?, resources: LegacyResources): String = when (raw) {
        is String -> raw.trim()
        is Int -> if (raw == 0) "" else runCatching { resources.string(raw) }.getOrNull()?.trim().orEmpty()
        else -> ""
    }

    private fun String?.leadingInt(): Int = this?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
}

/** One installed Xposed module. */
data class InstalledModule(
    val packageName: String,
    val uid: Int,
    val label: String,
    val versionName: String,
    val manifest: ModuleManifest,
)

/** Finds Xposed modules among installed apps (current user) through [PackageManager]. */
class ModuleDiscovery(private val pm: PackageManager) {
    fun inspect(info: ApplicationInfo): ModuleManifest {
        val meta = info.metaData
        @Suppress("DEPRECATION")
        val map = meta?.keySet()?.associateWith { meta.get(it) }.orEmpty()
        val apks = buildList {
            info.splitSourceDirs?.let { addAll(it) }
            info.sourceDir?.let { add(it) }
        }
        val resources = object : LegacyResources {
            private val res by lazy { pm.getResourcesForApplication(info) }
            override fun string(id: Int) = res.getString(id)
            override fun stringArray(id: Int) = res.getStringArray(id).toList()
        }
        val description = runCatching { info.loadDescription(pm)?.toString() }.getOrNull().orEmpty()
        return ModuleInspector.inspect(map, apks, description, resources)
    }

    fun installed(): List<InstalledModule> {
        val apps = if (Build.VERSION.SDK_INT >= 33) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        }
        return apps.mapNotNull { info ->
            val manifest = inspect(info)
            if (!manifest.isModule) return@mapNotNull null
            InstalledModule(
                packageName = info.packageName,
                uid = info.uid,
                label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(info.packageName),
                versionName = runCatching { pm.getPackageInfo(info.packageName, 0).versionName }.getOrNull().orEmpty(),
                manifest = manifest,
            )
        }.sortedBy { it.label.lowercase() }
    }
}
