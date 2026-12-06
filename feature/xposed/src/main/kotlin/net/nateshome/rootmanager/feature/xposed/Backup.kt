package net.nateshome.rootmanager.feature.xposed

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.flatMap
import net.nateshome.rootmanager.core.map
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.ScopeEntry
import net.nateshome.rootmanager.core.xposed.XposedFramework
import net.nateshome.rootmanager.core.xposed.supports

/**
 * How a restore went: [restored] modules written, [skipped] named in the file but not installed,
 * [blocked] scope targets left out because they name the root manager itself.
 */
data class RestoreResult(val restored: Int, val skipped: Int, val blocked: Int = 0)

/**
 * Scope and enabled state as JSON text, so a backup is one file the user keeps anywhere
 * (picked through the system file dialog). Works on any framework that lists modules and scopes.
 */
class XposedBackup(private val framework: XposedFramework) {
	/** One module's scope. */
	suspend fun exportScope(module: String): Outcome<String> =
		framework.scope(module).map { entries ->
			pretty(buildJsonObject {
				put("type", SCOPE_TYPE)
				put("version", VERSION)
				put("module", module)
				put("scope", scopeJson(entries))
			})
		}

	/** Reads a one-module backup, checking it belongs to [module]. */
	fun parseScope(module: String, text: String): Outcome<List<ScopeEntry>> = parse(text).flatMap { root ->
		try {
			if (root["type"]?.jsonPrimitive?.content != SCOPE_TYPE) return Outcome.err(OpError.InvalidInput("Not a scope backup"))
			if (root["module"]?.jsonPrimitive?.content != module) {
				return Outcome.err(OpError.InvalidInput("This backup is for another module"))
			}
			Outcome.ok(entries(root.getValue("scope").jsonArray))
		} catch (_: Exception) {
			Outcome.err(OpError.BadOutput("Backup file is damaged"))
		}
	}

	/** Every module with its enabled state and scope. */
	suspend fun exportAll(): Outcome<String> = framework.modules().flatMap { modules ->
		val items = ArrayList<kotlinx.serialization.json.JsonElement>()
		for (m in modules) {
			val scope = if (framework.supports(FrameworkCapability.SCOPE)) {
				when (val r = framework.scope(m.packageName)) {
					is Outcome.Ok -> r.value
					is Outcome.Err -> return@flatMap r
				}
			} else emptyList()
			items += buildJsonObject {
				put("module", m.packageName)
				put("enabled", m.enabled)
				put("scope", scopeJson(scope))
			}
		}
		Outcome.ok(pretty(buildJsonObject {
			put("type", ALL_TYPE)
			put("version", VERSION)
			put("modules", JsonArray(items))
		}))
	}

	/** Writes a whole backup: scope and enabled state for every module that is installed now. */
	suspend fun importAll(text: String): Outcome<RestoreResult> {
		val parsed: List<Triple<String, Boolean, List<ScopeEntry>>> = when (val r = parse(text)) {
			is Outcome.Err -> return r
			is Outcome.Ok -> try {
				if (r.value["type"]?.jsonPrimitive?.content != ALL_TYPE) return Outcome.err(OpError.InvalidInput("Not a full backup"))
				r.value.getValue("modules").jsonArray.map {
					val o = it.jsonObject
					Triple(o.getValue("module").jsonPrimitive.content, o.getValue("enabled").jsonPrimitive.boolean, entries(o.getValue("scope").jsonArray))
				}
			} catch (_: Exception) {
				return Outcome.err(OpError.BadOutput("Backup file is damaged"))
			}
		}
		val installed = when (val r = framework.modules()) {
			is Outcome.Ok -> r.value.associateBy { it.packageName }
			is Outcome.Err -> return r
		}
		var restored = 0
		var skipped = 0
		var blocked = 0
		for ((pkg, enabled, requested) in parsed) {
			val current = installed[pkg]
			if (current == null) { skipped++; continue }
			val scope = requested.filterNot { it.isManager }
			blocked += requested.size - scope.size
			if (framework.supports(FrameworkCapability.SCOPE)) {
				val r = framework.setScope(pkg, scope)
				if (r is Outcome.Err) return r
			}
			if (current.enabled != enabled) {
				val r = framework.setModulesEnabled(listOf(pkg), enabled)
				if (r is Outcome.Err) return r
			}
			restored++
		}
		return Outcome.ok(RestoreResult(restored, skipped, blocked))
	}

	private fun parse(text: String): Outcome<JsonObject> = try {
		Outcome.ok(Json.parseToJsonElement(text).jsonObject)
	} catch (_: SerializationException) {
		Outcome.err(OpError.BadOutput("Not a backup file"))
	} catch (_: IllegalArgumentException) {
		Outcome.err(OpError.BadOutput("Not a backup file"))
	}

	private fun scopeJson(entries: List<ScopeEntry>) = buildJsonArray {
		for (e in entries) add(buildJsonObject { put("package", e.packageName); put("user", e.userId) })
	}

	private fun entries(array: JsonArray) = array.map {
		val o = it.jsonObject
		ScopeEntry(o.getValue("package").jsonPrimitive.content, o.getValue("user").jsonPrimitive.int)
	}

	private fun pretty(o: JsonObject) = Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), o)

	companion object {
		const val VERSION = 1
		const val SCOPE_TYPE = "scope"
		const val ALL_TYPE = "all"
	}
}
