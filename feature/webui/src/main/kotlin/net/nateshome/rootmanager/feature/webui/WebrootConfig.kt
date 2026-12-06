/*
 * A module's `webroot/config.json` (plus its per-module override file).
 *
 * Derived from WebUI X's WebrootConfig.kt (https://github.com/MMRLApp/WebUI-X-Portable),
 * Copyright (C) MMRL contributors, licensed GPL-3.0. Adapted for this app: read-only, no Compose
 * state, no bundle.mx; only the keys the host acts on are exposed.
 */
package net.nateshome.rootmanager.feature.webui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

class WebrootConfig private constructor(private val values: JsonObject) {

    /** Serve [historyFallbackFile] for paths that do not exist (single-page apps). */
    val historyFallback: Boolean get() = bool("historyFallback", false)
    val historyFallbackFile: String get() = string("historyFallbackFile") ?: "index.html"

    /** Add the insets variables to every HTML page. */
    val autoAddInsets: Boolean get() = bool("autoAddInsets", true)

    /** Send `Cache-Control` for static files. Off unless the module asks, so edits show at once. */
    val caching: Boolean get() = bool("caching", false)
    val cachingMaxAge: Int get() = (values["cachingMaxAge"] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 } ?: 86_400

    /** Window title in the recents list. */
    val title: String? get() = string("title")

    /** Older single-string form of the Content-Security-Policy setting. */
    val contentSecurityPolicy: String? get() = string("contentSecurityPolicy")

    val permissions: List<String>
        get() = (values["permissions"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()

    /**
     * Response headers for [fileName] (the last path segment): an exact `responseHeaders` entry
     * wins over glob patterns. `{domain}` becomes the page origin. A CSP is added to HTML unless
     * the module sets or disables its own.
     */
    fun headersFor(fileName: String, isHtml: Boolean): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        val table = values["responseHeaders"] as? JsonObject
        val matched = table?.get(fileName) as? JsonObject
            ?: table?.entries?.firstOrNull { (pattern, element) -> element is JsonObject && globToRegex(pattern).matches(fileName) }?.value as? JsonObject
        matched?.forEach { (name, value) ->
            val text = (value as? JsonPrimitive)?.content?.replace("{domain}", WebUiOrigin.ORIGIN) ?: return@forEach
            if (isHeaderSafe(name) && isHeaderSafe(text)) headers[name] = text
        }
        val userCsp = headers.keys.firstOrNull { it.equals("Content-Security-Policy", ignoreCase = true) }
        if (userCsp != null && headers[userCsp].isNullOrBlank()) headers.remove(userCsp)
        if (isHtml && userCsp == null) {
            val legacy = contentSecurityPolicy?.trim()
            when {
                legacy == "*" -> Unit // legacy switch: no policy at all
                !legacy.isNullOrEmpty() -> headers["Content-Security-Policy"] = withFrameLimit(legacy.replace("{domain}", WebUiOrigin.ORIGIN))
                else -> headers["Content-Security-Policy"] = FRAME_POLICY
            }
        }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (caching && ext in staticExtensions && headers.keys.none { it.equals("Cache-Control", ignoreCase = true) }) {
            headers["Cache-Control"] = "public, max-age=$cachingMaxAge"
        }
        return headers
    }

    private fun bool(key: String, default: Boolean) = (values[key] as? JsonPrimitive)?.booleanOrNull ?: default
    private fun string(key: String) = (values[key] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content?.takeIf { it.isNotBlank() }

    companion object {
        val Empty = WebrootConfig(JsonObject(emptyMap()))

        /**
         * Frames from other origins would get the bridge too (the platform injects it into every
         * frame), so pages may only embed their own content unless they set a policy themselves.
         */
        const val FRAME_POLICY = "frame-src 'self' blob: data:"

        private val staticExtensions = setOf("js", "cjs", "mjs", "css", "png", "jpg", "jpeg", "gif", "svg", "woff", "woff2")

        /** [base] is `webroot/config.json`; keys in [overrides] (`config.webroot.json`) win. Unreadable text is ignored. */
        fun parse(base: String?, overrides: String? = null): WebrootConfig {
            val merged = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
            for (text in listOf(base, overrides)) {
                if (text.isNullOrBlank()) continue
                val obj = try {
                    Json.parseToJsonElement(text) as? JsonObject
                } catch (_: Exception) {
                    null
                }
                obj?.let { merged.putAll(it) }
            }
            return if (merged.isEmpty()) Empty else WebrootConfig(JsonObject(merged))
        }

        fun withFrameLimit(policy: String): String =
            if (Regex("(^|;)\\s*(frame-src|child-src|default-src)\\b").containsMatchIn(policy)) policy else "${policy.trimEnd(';', ' ')}; $FRAME_POLICY"

        private fun isHeaderSafe(text: String) = text.none { it == '\r' || it == '\n' || it == '\u0000' }

        /** `*` within a segment, `**` across segments, `?`, and `{a,b}` alternatives. */
        fun globToRegex(glob: String): Regex {
            val sb = StringBuilder("^")
            var depth = 0
            var i = 0
            while (i < glob.length) {
                when (val c = glob[i]) {
                    '\\' -> if (++i < glob.length) sb.append(Regex.escape(glob[i].toString()))
                    '*' -> if (i + 1 < glob.length && glob[i + 1] == '*') {
                        sb.append(".*")
                        i++
                    } else {
                        sb.append("[^/]*")
                    }
                    '?' -> sb.append("[^/]")
                    '.' -> sb.append("\\.")
                    '{' -> {
                        depth++
                        sb.append("(?:")
                    }
                    '}' -> if (depth > 0) {
                        depth--
                        sb.append(")")
                    } else {
                        sb.append("\\}")
                    }
                    ',', '|' -> if (depth > 0) sb.append("|") else sb.append(if (c == '|') "\\|" else ",")
                    else -> if (c in "_$^+()[]") sb.append('\\').append(c) else sb.append(c)
                }
                i++
            }
            return sb.append("$").toString().toRegex()
        }
    }
}
