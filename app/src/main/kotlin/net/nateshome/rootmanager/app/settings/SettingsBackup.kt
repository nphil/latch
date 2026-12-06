package net.nateshome.rootmanager.app.settings

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import net.nateshome.rootmanager.core.Brand
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.data.ThemeMode
import net.nateshome.rootmanager.core.data.UpdateChannel

/** The app's own settings as a JSON file, and back. Engine and module state is never in it. */
object SettingsBackup {
	const val VERSION = 1
	private val pretty = Json { prettyPrint = true }

	fun fileName(): String = "${Brand.slug}-settings.json"

	fun encode(s: AppSettings): String = pretty.encodeToString(JsonObject.serializer(), buildJsonObject {
		put("app", Brand.slug)
		put("version", VERSION)
		put("themeMode", s.themeMode.name)
		put("dynamicColor", s.dynamicColor)
		put("requireAuthForGrants", s.requireAuthForGrants)
		put("updateChannel", s.updateChannel.name)
		put("customChannelUrl", s.customChannelUrl)
		put("checkUpdatesInBackground", s.checkUpdatesInBackground)
		put("dnsOverHttps", s.dnsOverHttps)
		put("downloadDir", s.downloadDir)
		put("randomizeOutputNames", s.randomizeOutputNames)
		put("safetyNoticeDismissed", s.safetyNoticeDismissed)
		putJsonArray("ignoredModuleUpdates") { s.ignoredModuleUpdates.sorted().forEach { add(JsonPrimitive(it)) } }
		put("activeEngineId", s.activeEngineId)
	})

	/** The settings in [text], or the reason it is not one of ours. Fields it lacks keep their [base] value. */
	fun decode(text: String, base: AppSettings = AppSettings()): Result<AppSettings> = runCatching {
		val root = Json.parseToJsonElement(text) as? JsonObject ?: error("Not a settings file")
		require(root["app"]?.jsonPrimitive?.contentOrNull == Brand.slug) { "Not a ${Brand.name} settings file" }
		val version = root["version"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: error("No version")
		require(version in 1..VERSION) { "Made by a newer version" }
		val downloadDir = root.string("downloadDir") ?: base.downloadDir
		require(isValidDownloadDir(downloadDir)) { "The download folder in the file is not valid" }
		base.copy(
			themeMode = root.string("themeMode")?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: base.themeMode,
			dynamicColor = root.bool("dynamicColor") ?: base.dynamicColor,
			requireAuthForGrants = root.bool("requireAuthForGrants") ?: base.requireAuthForGrants,
			updateChannel = root.string("updateChannel")?.let { name -> UpdateChannel.entries.firstOrNull { it.name == name } } ?: base.updateChannel,
			customChannelUrl = root.string("customChannelUrl") ?: base.customChannelUrl,
			checkUpdatesInBackground = root.bool("checkUpdatesInBackground") ?: base.checkUpdatesInBackground,
			dnsOverHttps = root.bool("dnsOverHttps") ?: base.dnsOverHttps,
			downloadDir = downloadDir,
			randomizeOutputNames = root.bool("randomizeOutputNames") ?: base.randomizeOutputNames,
			safetyNoticeDismissed = root.bool("safetyNoticeDismissed") ?: base.safetyNoticeDismissed,
			ignoredModuleUpdates = (root["ignoredModuleUpdates"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet() ?: base.ignoredModuleUpdates,
			activeEngineId = root.string("activeEngineId") ?: base.activeEngineId
		)
	}

	/** Empty (the default) or an absolute path with no `..` and no line breaks. */
	fun isValidDownloadDir(path: String): Boolean =
		path.isEmpty() || (path.startsWith("/") && '\n' !in path && '\r' !in path && path.split('/').none { it == ".." })

	private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
	private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
}
