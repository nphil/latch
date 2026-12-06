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

/** The script policy the host puts on every page that has the bridge. Modules cannot loosen it. */
object HostPolicy {
    /**
     * Scripts only from the module's own files plus inline (module pages ship inline scripts and
     * handlers); no `eval`, no remote or `data:`/`blob:` script, no other-origin frames (the
     * bridge is only attached to the module's own origin, and a frame from elsewhere could
     * otherwise be handed script that runs next to it). Data may still be fetched over HTTPS.
     */
    const val CSP = "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; " +
        "img-src 'self' data: blob: ksu: https:; media-src 'self' data: blob: https:; font-src 'self' data:; " +
        "connect-src 'self' ksu: https:; frame-src 'self'; worker-src 'self'; object-src 'none'; " +
        "base-uri 'self'; form-action 'self'"

    /** Responses a browser may run script from, so the policy must be on them (also SVG and XHTML documents). */
    fun isDocumentLike(mime: String): Boolean = mime.substringBefore(';').trim().lowercase() in documentTypes

    private val documentTypes = setOf("text/html", "application/xhtml+xml", "image/svg+xml", "text/xml", "application/xml")
}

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
     * wins over glob patterns. `{domain}` becomes the page origin of [origin].
     *
     * Pages that can run script ([documentLike]) always get the host's own
     * [HostPolicy.CSP]. A module's `Content-Security-Policy` header (or the legacy
     * `contentSecurityPolicy` key) is sent as a second policy; browsers enforce every policy
     * they are sent, so a module can tighten the rules but never relax them. Headers that
     * describe the body (type, length, encoding) are the host's, not the module's.
     */
    fun headersFor(fileName: String, documentLike: Boolean, origin: ModuleOrigin): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        val table = values["responseHeaders"] as? JsonObject
        val matched = table?.get(fileName) as? JsonObject
            ?: table?.entries?.firstOrNull { (pattern, element) -> element is JsonObject && globToRegex(pattern).matches(fileName) }?.value as? JsonObject
        matched?.forEach { (name, value) ->
            val text = (value as? JsonPrimitive)?.content?.replace("{domain}", origin.origin) ?: return@forEach
            if (isHeaderSafe(name) && isHeaderSafe(text) && name.trim().lowercase() !in reservedHeaders) headers[name] = text
        }
        if (documentLike) {
            val userKey = headers.keys.firstOrNull { it.equals("Content-Security-Policy", ignoreCase = true) }
            val extra = (userKey?.let { headers.remove(it) } ?: contentSecurityPolicy?.replace("{domain}", origin.origin))?.trim()
            headers["Content-Security-Policy"] = if (extra.isNullOrEmpty() || extra == "*") HostPolicy.CSP else "${HostPolicy.CSP}, $extra"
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

        private val reservedHeaders = setOf("content-type", "content-length", "content-encoding", "transfer-encoding", "set-cookie", "set-cookie2")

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
