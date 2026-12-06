package net.nateshome.rootmanager.feature.webui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PackagesJsonTest {
    private val apps = listOf(
        PackageEntry("com.zeta", "1.0", 10, "Zeta", isSystem = false, uid = 10050),
        PackageEntry("com.android.settings", "16", 36, "Settings", isSystem = true, uid = 1000),
        PackageEntry("com.alpha", "2.0", 20, "Alpha", isSystem = false, uid = 10051),
        PackageEntry("com.alpha", "2.0", 20, "Alpha", isSystem = false, uid = 1010051),
        PackageEntry("com.unknown", "?", 1, "Unknown", isSystem = null, uid = null),
    )

    private fun names(json: String) = (Json.parseToJsonElement(json) as JsonArray).map { (it as JsonPrimitive).content }
    private fun objects(json: String) = (Json.parseToJsonElement(json) as JsonArray).map { it as JsonObject }

    @Test fun listsAreSortedDistinctAndFilteredByType() {
        assertEquals(listOf("com.alpha", "com.unknown", "com.zeta"), names(PackagesJson.listPackages(apps, "user")))
        assertEquals(listOf("com.android.settings"), names(PackagesJson.listPackages(apps, "system")))
        assertEquals(listOf("com.alpha", "com.android.settings", "com.unknown", "com.zeta"), names(PackagesJson.listPackages(apps, "all")))
        assertEquals(names(PackagesJson.listPackages(apps, "all")), names(PackagesJson.listPackages(apps, "anything")))
        assertEquals(names(PackagesJson.listPackages(apps, "system")), names(PackagesJson.listPackages(apps, "SYSTEM")))
    }

    @Test fun unknownPackagesGetAnErrorEntry() {
        val result = objects(PackagesJson.getPackagesInfo(apps, """["com.zeta","com.missing"]""", perUser = false))
        assertEquals(2, result.size)
        assertEquals("Zeta", (result[0]["appLabel"] as JsonPrimitive).content)
        assertEquals("com.missing", (result[1]["packageName"] as JsonPrimitive).content)
        assertEquals("Package not found or inaccessible", (result[1]["error"] as JsonPrimitive).content)
    }

    @Test fun legacyFormHasOneEntryPerNameAndNoUserId() {
        val result = objects(PackagesJson.getPackagesInfo(apps, """["com.alpha"]""", perUser = false))
        assertEquals(1, result.size)
        assertEquals(false, result[0].containsKey("userId"))
        assertEquals("10051", (result[0]["uid"] as JsonPrimitive).content)
    }

    @Test fun perUserFormListsEveryUser() {
        val result = objects(PackagesJson.getPackagesInfo(apps, """["com.alpha"]""", perUser = true))
        assertEquals(listOf("0", "10"), result.map { (it["userId"] as JsonPrimitive).content })
        assertEquals(listOf("10051", "1010051"), result.map { (it["uid"] as JsonPrimitive).content })
    }

    @Test fun unknownSystemFlagIsNull() {
        val entry = objects(PackagesJson.getPackagesInfo(apps, """["com.unknown"]""", perUser = true)).single()
        assertEquals("null", entry["isSystem"].toString())
        assertEquals("null", entry["uid"].toString())
    }

    @Test fun badRequestGivesEmptyList() {
        assertEquals("[]", PackagesJson.getPackagesInfo(apps, "not json", perUser = false))
        assertEquals("[]", PackagesJson.getPackagesInfo(apps, """{"a":1}""", perUser = false))
        assertEquals("[]", PackagesJson.getPackagesInfo(apps, """[1,null]""", perUser = false))
        assertTrue(PackagesJson.getPackagesInfo(apps, "[]", perUser = true) == "[]")
    }
}
