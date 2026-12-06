/*
 * Package lists for `ksu.listPackages`, `ksu.getPackagesInfo` and `ksu.pm()`.
 *
 * Derived from the KernelSU manager's WebViewInterface.kt and pm/KsuPm.kt
 * (https://github.com/tiann/KernelSU), Copyright (C) KernelSU contributors, licensed GPL-3.0.
 * Adapted for this app: the JSON is built from plain entries so it can be tested without a device.
 */
package net.nateshome.rootmanager.feature.webui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One installed package for one user. [uid] is the Linux uid (user id times 100000 plus app id). */
data class PackageEntry(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val label: String,
    val isSystem: Boolean?,
    val uid: Int?,
)

object PackagesJson {
    const val PM_VERSION = 1

    /** `"system"`, `"user"` or anything else for all; sorted, no duplicates. */
    fun listPackages(entries: List<PackageEntry>, type: String): String {
        val names = entries.filter {
            when (type.lowercase()) {
                "system" -> it.isSystem == true
                "user" -> it.isSystem != true
                else -> true
            }
        }.map { it.packageName }.distinct().sorted()
        return JsonArray(names.map { JsonPrimitive(it) }).toString()
    }

    /**
     * [requestedJson] is a JSON array of package names. Unknown names get an error object. With
     * [perUser] (the `pm()` form) a package installed for several users appears once per uid and
     * carries `userId`; the old top-level form gives one entry per name.
     */
    fun getPackagesInfo(entries: List<PackageEntry>, requestedJson: String, perUser: Boolean): String {
        val requested = try {
            (Json.parseToJsonElement(requestedJson) as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        } catch (_: Exception) {
            null
        } ?: return "[]"
        val byName = entries.groupBy { it.packageName }
        return buildJsonArray {
            for (name in requested) {
                if (name == null) continue
                val matches = byName[name]?.sortedBy { it.uid }
                if (matches.isNullOrEmpty()) {
                    add(buildJsonObject {
                        put("packageName", name)
                        put("error", "Package not found or inaccessible")
                    })
                } else {
                    for (entry in if (perUser) matches else matches.take(1)) add(info(entry, perUser))
                }
            }
        }.toString()
    }

    private fun info(entry: PackageEntry, perUser: Boolean): JsonObject = buildJsonObject {
        put("packageName", entry.packageName)
        put("versionName", entry.versionName)
        put("versionCode", entry.versionCode)
        put("appLabel", entry.label)
        put("isSystem", entry.isSystem?.let { JsonPrimitive(it) } ?: JsonNull)
        put("uid", entry.uid?.let { JsonPrimitive(it) } ?: JsonNull)
        if (perUser) put("userId", entry.uid?.let { JsonPrimitive(it / 100_000) } ?: JsonNull)
    }
}
