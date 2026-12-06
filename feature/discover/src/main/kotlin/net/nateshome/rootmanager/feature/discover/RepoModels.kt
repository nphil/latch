package net.nateshome.rootmanager.feature.discover

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome

/*
 * MMRL repository format: `<repo>/json/modules.json`. Field names follow MMRL's `ModulesJson`,
 * `OnlineModule`, `TrackJson` and `VersionItem` (docs/REPO-JSON.md upstream). Every field the
 * file does not guarantee is optional: repositories are written by many people and one odd entry
 * must cost that entry only, never the whole repository.
 */

@Serializable
data class TrackJson(
	val type: String = "UNKNOWN",
	val added: Double? = null,
	val source: String = "",
	val antifeatures: List<String>? = null,
	@SerialName("build_metadata") val buildMetadata: String? = null
)

/** One published zip of a module. [timestamp] is epoch seconds. */
@Serializable
data class VersionItem(
	val timestamp: Double = 0.0,
	val version: String = "",
	val versionCode: Long = 0,
	val zipUrl: String = "",
	val size: Long? = null,
	/** URL of the changelog text for this version (may be empty). */
	val changelog: String = ""
)

/** Per root provider requirements (`manager.magisk` and friends). */
@Serializable
data class ModuleManagerSolution(
	val min: Long? = null,
	val devices: List<String>? = null,
	val arch: List<String>? = null,
	val require: List<String>? = null
)

@Serializable
data class ModuleManager(
	val magisk: ModuleManagerSolution? = null,
	val kernelsu: ModuleManagerSolution? = null,
	val ksunext: ModuleManagerSolution? = null,
	val apatch: ModuleManagerSolution? = null
) {
	operator fun get(platform: String): ModuleManagerSolution? = when (platform.lowercase()) {
		"magisk" -> magisk
		"kernelsu" -> kernelsu
		"ksunext" -> ksunext
		"apatch" -> apatch
		else -> null
	}
}

/** Deprecated `root` field: semver constraints such as `>= 24.0`. */
@Serializable
data class ModuleRoot(val magisk: String? = null, val kernelsu: String? = null, val apatch: String? = null) {
	operator fun get(platform: String): String? = when (platform.lowercase()) {
		"magisk" -> magisk
		"kernelsu" -> kernelsu
		"apatch" -> apatch
		else -> null
	}
}

@Serializable
data class ModuleNote(val title: String? = null, val message: String? = null) {
	val isDeprecated: Boolean get() = title.orEmpty().equals("deprecated", ignoreCase = true)
	val isEmpty: Boolean get() = title.isNullOrBlank() && message.isNullOrBlank()
}

/** Deprecated `features` object; each true entry becomes a [FeatureTag]. */
@Serializable
data class ModuleFeatures(
	val service: Boolean? = null,
	@SerialName("post_fs_data") val postFsData: Boolean? = null,
	val resetprop: Boolean? = null,
	val sepolicy: Boolean? = null,
	val zygisk: Boolean? = null,
	val apks: Boolean? = null,
	val webroot: Boolean? = null,
	@SerialName("post_mount") val postMount: Boolean? = null,
	@SerialName("boot_completed") val bootCompleted: Boolean? = null,
	val action: Boolean? = null
) {
	val tags: List<FeatureTag>
		get() = buildList {
			if (service == true) add(FeatureTag.SERVICE)
			if (postFsData == true) add(FeatureTag.POST_FS_DATA)
			if (resetprop == true) add(FeatureTag.RESETPROP)
			if (sepolicy == true) add(FeatureTag.SEPOLICY)
			if (zygisk == true) add(FeatureTag.ZYGISK)
			if (apks == true) add(FeatureTag.APKS)
			if (webroot == true) add(FeatureTag.WEBUI)
			if (postMount == true) add(FeatureTag.POST_MOUNT)
			if (bootCompleted == true) add(FeatureTag.BOOT_COMPLETED)
			if (action == true) add(FeatureTag.ACTION)
		}
}

/** What a module does at boot or in the manager, with a one-line help text (MMRL wording). */
enum class FeatureTag(val label: String, val help: String) {
	SERVICE("Service", "Runs code later during boot (more system initialized)."),
	POST_FS_DATA("Post FS Data", "Runs code early after boot (partially booted system)."),
	RESETPROP("System properties", "Sets system properties loaded by resetprop."),
	SEPOLICY("SELinux policy", "Adds custom security policies (SEPolicy rules)."),
	ZYGISK("Zygisk", "Interacts with the Zygisk framework to modify apps."),
	APKS("APKs", "Includes additional APKs inside the module."),
	WEBUI("WebUI", "Has a web interface for managing the module."),
	POST_MOUNT("Post mount", "Runs a script after OverlayFS mounts."),
	BOOT_COMPLETED("Boot completed", "Runs a script after boot completes."),
	ACTION("Action", "Lets you run a script with one tap.")
}

@Serializable
data class OnlineModule(
	val id: String,
	val name: String = id,
	val version: String = "",
	val versionCode: Long = 0,
	val author: String = "",
	val description: String? = null,
	val track: TrackJson = TrackJson(),
	val stars: Int? = null,
	val versions: List<VersionItem> = emptyList(),
	val maxApi: Int? = null,
	val minApi: Int? = null,
	val size: Long? = null,
	val categories: List<String>? = null,
	val icon: String? = null,
	val homepage: String? = null,
	val donate: String? = null,
	val support: String? = null,
	val cover: String? = null,
	val screenshots: List<String>? = null,
	val license: String? = null,
	/** URL of the readme (markdown). */
	val readme: String? = null,
	val verified: Boolean? = null,
	val require: List<String>? = null,
	val arch: List<String>? = null,
	val devices: List<String>? = null,
	val manager: ModuleManager? = null,
	val root: ModuleRoot? = null,
	val note: ModuleNote? = null,
	val features: ModuleFeatures? = null
) {
	/** The repository's own claim ("verified": true). Nothing here checks it; never present it as a local check. */
	val isListedVerified: Boolean get() = verified == true
	val hasLicense: Boolean get() = !license.isNullOrBlank() && !license.equals("UNKNOWN", ignoreCase = true)
	val antifeatures: List<String> get() = track.antifeatures.orEmpty()

	/** Newest zip: the highest version code among [versions] that has a usable address. */
	val latestVersion: VersionItem?
		get() = versions.filter { it.zipUrl.isNotBlank() }.maxByOrNull { it.versionCode }

	/** Newest publish time in epoch seconds, from the versions, else when the module was added. */
	val updatedSeconds: Double
		get() = versions.maxOfOrNull { it.timestamp } ?: (track.added ?: 0.0)

	/** Size of the newest zip, else the module's own figure. */
	val sizeBytes: Long?
		get() = latestVersion?.size ?: size

	/** The requirements that apply to [platform]: top-level fields win over `manager.<platform>`. */
	fun requirements(platform: String): ModuleManagerSolution {
		val m = manager?.get(platform)
		return ModuleManagerSolution(
			min = m?.min,
			devices = devices?.takeIf { it.isNotEmpty() } ?: m?.devices?.takeIf { it.isNotEmpty() },
			arch = arch?.takeIf { it.isNotEmpty() } ?: m?.arch?.takeIf { it.isNotEmpty() },
			require = require?.takeIf { it.isNotEmpty() } ?: m?.require?.takeIf { it.isNotEmpty() }
		)
	}
}

/** One entry of MMRL's blacklist (`api/blacklist.json`, or a `blacklist` array inside a repository). */
@Serializable
data class BlacklistEntry(
	val id: String = "",
	val source: String = "",
	val notes: String? = null,
	val antifeatures: List<String>? = null
) {
	val isValid: Boolean get() = id.isNotBlank() && source.isNotBlank()

	/**
	 * MMRL rule: an entry whose only reason is `NoSourceSince` is not worth a warning.
	 */
	val isWorthWarning: Boolean
		get() = isValid && !(antifeatures?.size == 1 && antifeatures.single() == "NoSourceSince")
}

/**
 * A parsed repository. [skipped] counts module entries that could not be read.
 * [formatVersion] is `metadata.version`; MMRL reads only 1.
 */
data class RepoIndex(
	val name: String,
	val modules: List<OnlineModule>,
	val formatVersion: Int = 1,
	val timestamp: Double = 0.0,
	val submission: String? = null,
	val website: String? = null,
	val donate: String? = null,
	val support: String? = null,
	val cover: String? = null,
	val description: String? = null,
	val blacklist: List<BlacklistEntry> = emptyList(),
	val skipped: Int = 0
) {
	val isCompatible: Boolean get() = formatVersion == RepoJson.SUPPORTED_FORMAT
}

object RepoJson {
	const val SUPPORTED_FORMAT = 1

	/** Where a repository keeps its index, relative to the repository address. */
	const val INDEX_PATH = "json/modules.json"

	val json = Json {
		ignoreUnknownKeys = true
		isLenient = true
		coerceInputValues = true
		explicitNulls = false
	}

	/** Parses `modules.json`. Unreadable module entries are skipped, not fatal. */
	fun parse(text: String): Outcome<RepoIndex> {
		val root = try {
			json.parseToJsonElement(text).jsonObject
		} catch (e: Exception) {
			return bad("Not a repository file")
		}
		val array = root["modules"] as? JsonArray ?: return bad("No modules list in the repository file")
		var skipped = 0
		val seen = HashSet<String>()
		val modules = ArrayList<OnlineModule>(array.size)
		for (element in array) {
			val module = try {
				json.decodeFromJsonElement(OnlineModule.serializer(), element)
			} catch (e: Exception) {
				null
			}
			// Duplicate ids would crash keyed lists and double-count; the first entry wins.
			if (module == null || module.id.isBlank() || !seen.add(module.id)) skipped++ else modules += module
		}
		val metadata = root["metadata"] as? JsonObject
		return Outcome.Ok(
			RepoIndex(
				name = root.string("name").orEmpty(),
				modules = modules,
				formatVersion = (metadata?.get("version") as? JsonPrimitive)?.intOrNull ?: 0,
				timestamp = (metadata?.get("timestamp") as? JsonPrimitive)?.doubleOrNull ?: 0.0,
				submission = root.string("submission"),
				website = root.string("website"),
				donate = root.string("donate"),
				support = root.string("support"),
				cover = root.string("cover"),
				description = root.string("description"),
				blacklist = (root["blacklist"] as? JsonArray)?.let(::blacklistOf).orEmpty(),
				skipped = skipped
			)
		)
	}

	/** Parses MMRL's `blacklist.json` (a bare array). */
	fun parseBlacklist(text: String): Outcome<List<BlacklistEntry>> = try {
		Outcome.Ok(blacklistOf(json.parseToJsonElement(text).jsonArray))
	} catch (e: Exception) {
		bad("Not a blacklist file")
	}

	private fun blacklistOf(array: JsonArray): List<BlacklistEntry> = array.mapNotNull {
		try {
			json.decodeFromJsonElement(BlacklistEntry.serializer(), it).takeIf { e -> e.isValid }
		} catch (e: Exception) {
			null
		}
	}

	private fun JsonObject.string(key: String): String? =
		(this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

	private fun bad(message: String): Outcome.Err = Outcome.Err(OpError.BadOutput(message))
}
