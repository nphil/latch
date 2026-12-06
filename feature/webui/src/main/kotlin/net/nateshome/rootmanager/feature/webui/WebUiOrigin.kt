/*
 * Origin gating and webroot path handling for the WebUI host.
 *
 * Derived from the KernelSU manager's WebUI host (https://github.com/tiann/KernelSU,
 * manager/app/src/main/java/me/weishu/kernelsu/ui/webui/), Copyright (C) KernelSU contributors,
 * licensed GPL-3.0. Adapted for this app.
 */
package net.nateshome.rootmanager.feature.webui

import net.nateshome.rootmanager.core.shell.Quote
import java.net.URI
import java.security.MessageDigest

/** What to do with a URL the WebView wants to open. */
enum class UrlKind {
    /** A page served from the module's own folder and origin: keeps the `ksu` bridge. */
    MODULE,

    /** A web, mail or phone link: handed to the system, never loaded in the WebView. */
    EXTERNAL,

    /** Anything else (other schemes, malformed URLs): dropped. */
    BLOCKED,
}

/**
 * The web origin of one module's pages: `https://<label>.mui.invalid`, where the label is made
 * from the module id plus a hash of it. Each module therefore has its own `localStorage`,
 * IndexedDB and cookies, and a page can only ever be mistaken for its own module.
 *
 * The `.invalid` top-level domain can never resolve, so a request that somehow escaped the
 * host's interception would fail instead of reaching the network. Requests to this origin are
 * answered from the module's `webroot/` and never leave the device.
 */
class ModuleOrigin private constructor(val moduleId: String, val host: String) {
    /** `https://<label>.mui.invalid`, as used for allowed-origin rules and `{domain}`. */
    val origin: String get() = "${WebUiOrigin.SCHEME}://$host"
    val home: String get() = "$origin/index.html"

    /**
     * True only for `https://<this module's host>[:443]/...` with no user info. Anything that
     * does not parse strictly (backslashes, spaces, control characters, odd authorities) is false.
     */
    fun isModuleUrl(url: String?): Boolean {
        if (url == null) return false
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return false
        }
        if (!WebUiOrigin.SCHEME.equals(uri.scheme, ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        val h = uri.host ?: return false
        if (!host.equals(h, ignoreCase = true)) return false
        if (uri.port != -1 && uri.port != 443) return false
        val authority = uri.rawAuthority ?: return false
        return authority.equals(h, ignoreCase = true) || authority.equals("$h:443", ignoreCase = true)
    }

    /** [text] is exactly this origin (what WebView reports as the source of a message), without path or query. */
    fun isOrigin(text: String?): Boolean {
        if (!isModuleUrl(text)) return false
        val uri = URI(text!!)
        return (uri.rawPath.isNullOrEmpty() || uri.rawPath == "/") && uri.rawQuery == null && uri.rawFragment == null
    }

    fun classify(url: String?): UrlKind {
        if (isModuleUrl(url)) return UrlKind.MODULE
        return WebUiOrigin.classifyForeign(url)
    }

    companion object {
        private const val MAX_SLUG = 40
        private const val HASH_HEX = 20

        /** Throws [IllegalArgumentException] when [moduleId] is not a valid module id. */
        fun of(moduleId: String): ModuleOrigin = ModuleOrigin(Quote.moduleId(moduleId), "${label(moduleId)}.${WebUiOrigin.DOMAIN}")

        /**
         * A valid DNS label that is unique per id: the id lower-cased with everything but letters
         * and digits turned into `-` (readable in debugging), then 80 bits of its SHA-256. Ids that
         * differ only by case, `.`, `_` or `-` get different labels.
         */
        fun label(moduleId: String): String {
            val slug = moduleId.lowercase()
                .map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }
                .joinToString("")
                .replace(Regex("-+"), "-")
                .trim('-')
                .take(MAX_SLUG)
                .trimEnd('-')
                .ifEmpty { "m" }
            val digest = MessageDigest.getInstance("SHA-256").digest(moduleId.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }.take(HASH_HEX)
            return "$slug-$hex"
        }
    }
}

/** Constants and URL rules that do not depend on the module. */
object WebUiOrigin {
    const val SCHEME = "https"

    /** Parent domain of every module origin. Never resolves (RFC 2606), so nothing can leak to the network. */
    const val DOMAIN = "mui.invalid"

    /** Scheme of `ksu://icon/<package>` app icon URLs. */
    const val ICON_SCHEME = "ksu"
    const val ICON_HOST = "icon"

    /** Internal host for spooled blob downloads (the page clicks a link to it; the download is saved by the host). */
    const val BLOB_DOWNLOAD_HOST = "blob-download.kernelsu.internal"

    private val externalSchemes = setOf("http", "https", "mailto", "tel")

    /** For URLs that are not the module's own: web, mail and phone links open outside; the rest is dropped. */
    fun classifyForeign(url: String?): UrlKind {
        if (url == null) return UrlKind.BLOCKED
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return UrlKind.BLOCKED
        }
        val scheme = uri.scheme?.lowercase() ?: return UrlKind.BLOCKED
        if (scheme !in externalSchemes) return UrlKind.BLOCKED
        // Web links need a real host; mailto and tel carry their target in the scheme-specific part.
        if (scheme == "http" || scheme == "https") {
            val host = uri.host
            if (host.isNullOrEmpty() || uri.rawUserInfo != null) return UrlKind.BLOCKED
            // Another module's page (or the spool host) is never opened in a browser either.
            if (host.endsWith(".$DOMAIN", ignoreCase = true) || host.equals(BLOB_DOWNLOAD_HOST, ignoreCase = true)) return UrlKind.BLOCKED
        }
        return UrlKind.EXTERNAL
    }

    /** `ksu://icon/<package>`: the package name, or null when it is not an icon URL or not a valid package. */
    fun iconPackage(scheme: String?, host: String?, path: String?): String? {
        if (!ICON_SCHEME.equals(scheme, ignoreCase = true) || !ICON_HOST.equals(host, ignoreCase = true)) return null
        val name = path?.removePrefix("/") ?: return null
        return name.takeIf { Quote.isValidPackageName(it) }
    }
}

/** Where a module lives on the device. */
object WebUiPaths {
    const val MODULES_DIR = "/data/adb/modules"

    /** Per-module config directory (custom CSS and JS, `config.webroot.json`), as WebUI X lays it out. */
    const val CONFIG_BASE = "/data/adb/.config"

    fun moduleDir(moduleId: String, modulesDir: String = MODULES_DIR): String =
        "$modulesDir/${Quote.moduleId(moduleId)}"

    fun webroot(moduleId: String, modulesDir: String = MODULES_DIR): String =
        moduleDir(moduleId, modulesDir) + "/webroot"

    fun configDir(moduleId: String): String = "$CONFIG_BASE/${Quote.moduleId(moduleId)}"
}

/** Turns a requested URL path into a safe path relative to the webroot, or refuses it. */
object WebrootPath {
    private const val MAX_DECODE_ROUNDS = 4

    /**
     * [rawPath] is the URL path (normally already decoded by the platform, but encoded text is
     * handled too). Returns the relative path with no leading slash, `.` and empty segments
     * dropped, and `index.html` for the root or a trailing slash. Returns null for anything that
     * could leave the webroot: a `..` segment at any decoding depth (`%2e%2e`, `%252e%252e`,
     * `..%2f`), backslashes, NUL and other control characters.
     */
    fun resolve(rawPath: String): String? {
        var current = rawPath
        for (round in 0..MAX_DECODE_ROUNDS) {
            if (isUnsafe(current)) return null
            val decoded = percentDecode(current) ?: break
            if (decoded == current) break
            if (round == MAX_DECODE_ROUNDS) return null // still changing: refuse rather than guess
            current = decoded
        }
        val trailingSlash = rawPath.isEmpty() || rawPath.endsWith("/")
        val segments = rawPath.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty() || trailingSlash) return (segments + "index.html").joinToString("/")
        return segments.joinToString("/")
    }

    private fun isUnsafe(text: String): Boolean {
        if (text.any { it == '\\' || it.code < 0x20 || it.code == 0x7f }) return true
        return text.split('/').any { it == ".." }
    }

    /** One round of percent-decoding as UTF-8; null when [text] has no valid escape to decode. */
    private fun percentDecode(text: String): String? {
        if ('%' !in text) return null
        val out = java.io.ByteArrayOutputStream(text.length)
        var i = 0
        var changed = false
        while (i < text.length) {
            val c = text[i]
            if (c == '%' && i + 2 < text.length && hex(text[i + 1]) >= 0 && hex(text[i + 2]) >= 0) {
                out.write(hex(text[i + 1]) * 16 + hex(text[i + 2]))
                i += 3
                changed = true
            } else {
                val cp = text.codePointAt(i)
                out.write(String(Character.toChars(cp)).toByteArray(Charsets.UTF_8))
                i += Character.charCount(cp)
            }
        }
        return if (changed) String(out.toByteArray(), Charsets.UTF_8) else null
    }

    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}
