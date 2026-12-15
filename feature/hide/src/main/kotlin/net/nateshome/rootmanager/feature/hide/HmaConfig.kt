package net.nateshome.rootmanager.feature.hide

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import net.nateshome.rootmanager.core.shell.Quote

/** How HMA-OSS's config treats one app. */
enum class HmaRule {
	/** HMA-OSS has no entry for the app. */
	NONE,

	/** The rule this app writes: the root tools template is applied. */
	HIDDEN,

	/** The app has an entry in HMA-OSS (made there, say) but this app's root tools template is not applied to it. */
	SCOPED,

	/** The user's own allow-list rule. Left alone; edit it in HMA-OSS. */
	CUSTOM
}

/**
 * Edits of HMA-OSS's `config.json` as JSON trees, so every field this app does not know stays as it
 * was. The shape (kotlinx.serialization, `encodeDefaults`) is documented in the HMA-OSS source
 * (`JsonConfig`, `AppConfig`): `templates` maps a name to `{isWhitelist, appList}` and `scope` maps
 * an app to the rule that app is blind by. A rule here is the template [TEMPLATE] plus the presets
 * [PRESETS], on an app in blacklist mode.
 */
internal object HmaConfig {
	const val TEMPLATE = "Hide root tools"
	val PRESETS = listOf("root_apps", "xposed")

	private val json = Json { prettyPrint = false }

	fun parse(text: String): JsonObject? = try {
		json.parseToJsonElement(text) as? JsonObject
	} catch (e: Exception) {
		null
	}

	fun encode(root: JsonObject): String = json.encodeToString(JsonObject.serializer(), root)

	fun version(root: JsonObject): Int? = (root["configVersion"] as? JsonPrimitive)?.intOrNull

	private fun JsonObject.obj(key: String): JsonObject = this[key] as? JsonObject ?: JsonObject(emptyMap())
	private fun JsonObject.strings(key: String): List<String> =
		(this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

	private fun JsonObject.put(key: String, value: JsonElement): JsonObject =
		JsonObject(LinkedHashMap(this).also { it[key] = value })

	private fun strings(items: Collection<String>) = JsonArray(items.map { JsonPrimitive(it) })

	/** A new rule as HMA-OSS itself would save it: every field, defaults filled in. */
	private fun defaultApp(templates: List<String> = emptyList(), presets: List<String> = emptyList()): JsonObject = JsonObject(
		linkedMapOf(
			"useWhitelist" to JsonPrimitive(false),
			"excludeSystemApps" to JsonPrimitive(true),
			"hideInstallationSource" to JsonPrimitive(false),
			"hideSystemInstallationSource" to JsonPrimitive(false),
			"excludeTargetInstallationSource" to JsonPrimitive(false),
			"invertActivityLaunchProtection" to JsonPrimitive(false),
			"excludeVoldIsolation" to JsonPrimitive(false),
			"restrictedZygotePermissions" to JsonArray(emptyList()),
			"applyTemplates" to strings(templates),
			"applyPresets" to strings(presets),
			"applySettingTemplates" to JsonArray(emptyList()),
			"applySettingsPresets" to JsonArray(emptyList()),
			"extraSettings" to JsonObject(mapOf("settingsList" to JsonArray(emptyList()))),
			"extraAppList" to JsonArray(emptyList()),
			"extraOppositeAppList" to JsonArray(emptyList())
		)
	)

	fun rule(root: JsonObject, pkg: String): HmaRule {
		val entry = root.obj("scope")[pkg] as? JsonObject ?: return HmaRule.NONE
		if ((entry["useWhitelist"] as? JsonPrimitive)?.booleanOrNull == true) return HmaRule.CUSTOM
		return if (TEMPLATE in entry.strings("applyTemplates")) HmaRule.HIDDEN else HmaRule.SCOPED
	}

	/** Apps this app hides root from, per the config. */
	fun hiddenApps(root: JsonObject): Set<String> =
		root.obj("scope").keys.filter { rule(root, it) == HmaRule.HIDDEN }.toSet()

	/** The root tools the template hides (empty when there is no template yet). */
	fun templateApps(root: JsonObject): Set<String> = root.obj("templates").obj(TEMPLATE).strings("appList").toSet()

	fun hasTemplate(root: JsonObject): Boolean = TEMPLATE in root.obj("templates")

	/** Writes the template's app list; other fields of an existing template stay. */
	fun withTemplate(root: JsonObject, apps: Collection<String>): JsonObject {
		val old = root.obj("templates").obj(TEMPLATE)
		val tpl = old.put("isWhitelist", JsonPrimitive(false)).put("appList", strings(apps.toSortedSet()))
		return root.put("templates", root.obj("templates").put(TEMPLATE, tpl))
	}

	/** Hides root tools from [pkg]. Null when it has an allow-list rule ([HmaRule.CUSTOM]), which this does not change. */
	fun addApp(root: JsonObject, pkg: String, templateApps: Collection<String>): JsonObject? {
		require(Quote.isValidPackageName(pkg))
		val scope = root.obj("scope")
		val old = scope[pkg] as? JsonObject
		val entry = when {
			old == null -> defaultApp(listOf(TEMPLATE), PRESETS)
			rule(root, pkg) == HmaRule.CUSTOM -> return null
			TEMPLATE in old.strings("applyTemplates") -> old
			else -> old.put("applyTemplates", strings(old.strings("applyTemplates") + TEMPLATE))
		}
		return withTemplate(root, templateApps).let { it.put("scope", scope.put(pkg, entry)) }
	}

	/** Stops hiding from [pkg]. A rule the user added more to stays, minus this template. */
	fun removeApp(root: JsonObject, pkg: String): JsonObject {
		val scope = root.obj("scope")
		val old = scope[pkg] as? JsonObject ?: return root
		if (TEMPLATE !in old.strings("applyTemplates")) return root
		val rest = old.put("applyTemplates", strings(old.strings("applyTemplates") - TEMPLATE))
		val ours = isOnlyOurs(rest)
		val newScope = JsonObject(LinkedHashMap(scope).also { if (ours) it.remove(pkg) else it[pkg] = rest })
		var out = root.put("scope", newScope)
		// The template goes with its last user, so an unused one never lingers in HMA-OSS's list.
		if (out.obj("scope").values.none { TEMPLATE in ((it as? JsonObject)?.strings("applyTemplates") ?: emptyList()) }) {
			out = out.put("templates", JsonObject(LinkedHashMap(out.obj("templates")).also { it.remove(TEMPLATE) }))
		}
		return out
	}

	/** True when [entry] is what [addApp] makes, once the template is taken out: nothing else set. */
	private fun isOnlyOurs(entry: JsonObject): Boolean {
		val plain = defaultApp()
		if (entry.keys.any { it !in plain.keys }) return false
		for ((k, v) in plain) {
			val have = entry[k] ?: continue
			if (k == "applyPresets") { if (have != v && have != strings(PRESETS)) return false } else if (have != v) return false
		}
		return true
	}
}
