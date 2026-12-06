package net.nateshome.rootmanager.core.xposed

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.flatMap

/**
 * Reads `vector-cli --json` output: `{"data": ..., "isFdAttached": false, "success": true}`,
 * or `{"success": false, "error": "..."}`.
 */
object VectorJson {
    /** Unwraps the envelope; `data` is [JsonObject]/[JsonArray]/null. */
    fun envelope(text: String): Outcome<JsonElement?> {
        val root = try {
            Json.parseToJsonElement(text.trim())
        } catch (e: SerializationException) {
            return Outcome.err(OpError.BadOutput("Not JSON"))
        }
        val obj = root as? JsonObject ?: return Outcome.err(OpError.BadOutput("Not a JSON object"))
        val success = (obj["success"] as? JsonPrimitive)?.booleanOrNull
            ?: return Outcome.err(OpError.BadOutput("Missing success flag"))
        if (!success) {
            val error = (obj["error"] as? JsonPrimitive)?.contentOrNull ?: "Command failed"
            return Outcome.err(OpError.Failed(error))
        }
        return Outcome.ok(obj["data"])
    }

    fun status(text: String): Outcome<FrameworkStatus> = envelope(text).flatMap { data ->
        shaped {
            val o = data!!.jsonObject
            FrameworkStatus(
                version = (o.getValue("Framework Version") as JsonPrimitive).content,
                versionCode = (o.getValue("Version Code") as JsonPrimitive).int,
                apiVersion = (o.getValue("API Version") as JsonPrimitive).int,
                enabledModules = (o.getValue("Enabled Modules") as JsonPrimitive).int,
                statusNotification = (o.getValue("Status Notification") as JsonPrimitive).boolean,
            )
        }
    }

    fun modules(text: String): Outcome<List<XModule>> = envelope(text).flatMap { data ->
        shaped {
            (data as JsonArray).map { e ->
                val o = e.jsonObject
                XModule(
                    packageName = (o.getValue("PACKAGE") as JsonPrimitive).content,
                    uid = (o.getValue("UID") as JsonPrimitive).int,
                    enabled = (o.getValue("STATUS") as JsonPrimitive).content == "enabled",
                )
            }
        }
    }

    fun scope(text: String): Outcome<List<ScopeEntry>> = envelope(text).flatMap { data ->
        shaped {
            (data as JsonArray).map { e ->
                val o = e.jsonObject
                ScopeEntry(
                    packageName = (o.getValue("APP_PACKAGE") as JsonPrimitive).content,
                    userId = (o["USER_ID"] as? JsonPrimitive)?.intOrNull ?: 0,
                )
            }
        }
    }

    /** `config get KEY`: the boolean value. */
    fun config(text: String, key: ConfigKey): Outcome<Boolean> = envelope(text).flatMap { data ->
        shaped {
            val o = data!!.jsonObject
            val got = (o.getValue("KEY") as JsonPrimitive).content
            if (got != key.key) throw SerializationException("Wrong key $got")
            (o.getValue("VALUE") as JsonPrimitive).boolean
        }
    }

    private inline fun <T> shaped(block: () -> T): Outcome<T> = try {
        Outcome.ok(block())
    } catch (e: Exception) {
        // Wrong shape: missing key, wrong type, null data, or not an array/object.
        when (e) {
            is SerializationException, is NoSuchElementException, is ClassCastException,
            is IllegalArgumentException, is IllegalStateException, is NullPointerException ->
                Outcome.err(OpError.BadOutput("Unexpected JSON shape"))
            else -> throw e
        }
    }
}
