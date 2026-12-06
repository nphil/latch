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

/** What to do with a URL the WebView wants to open. */
enum class UrlKind {
    /** A page served from the installed module's own folder: keeps the `ksu` bridge. */
    MODULE,

    /** A web, mail or phone link: handed to the system, never loaded in the WebView. */
    EXTERNAL,

    /** Anything else (other schemes, malformed URLs): dropped. */
    BLOCKED,
}

/**
 * The one origin whose pages get the bridge. KernelSU modules expect this host, so it is kept.
 * Requests to it are answered from the module's `webroot/` and never leave the device.
 */
object WebUiOrigin {
    const val SCHEME = "https"
    const val HOST = "mui.kernelsu.org"
    const val ORIGIN = "$SCHEME://$HOST"
    const val HOME = "$ORIGIN/index.html"

    /** Scheme of `ksu://icon/<package>` app icon URLs. */
    const val ICON_SCHEME = "ksu"
    const val ICON_HOST = "icon"

    /** Internal host for spooled blob downloads (served by the download bridge). */
    const val BLOB_DOWNLOAD_HOST = "blob-download.kernelsu.internal"

    private val externalSchemes = setOf("http", "https", "mailto", "tel")

    /**
     * True only for `https://mui.kernelsu.org[:443]/...` with no user info. Anything that does
     * not parse strictly (backslashes, spaces, control characters, odd authorities) is false.
     */
    fun isModuleUrl(url: String?): Boolean {
        if (url == null) return false
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return false
        }
        if (!SCHEME.equals(uri.scheme, ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        val host = uri.host ?: return false
        if (!HOST.equals(host, ignoreCase = true)) return false
        if (uri.port != -1 && uri.port != 443) return false
        val authority = uri.rawAuthority ?: return false
        return authority.equals(host, ignoreCase = true) || authority.equals("$host:443", ignoreCase = true)
    }

    fun classify(url: String?): UrlKind {
        if (url == null) return UrlKind.BLOCKED
        if (isModuleUrl(url)) return UrlKind.MODULE
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return UrlKind.BLOCKED
        }
        val scheme = uri.scheme?.lowercase() ?: return UrlKind.BLOCKED
        if (scheme !in externalSchemes) return UrlKind.BLOCKED
        // Web links need a real host; mailto and tel carry their target in the scheme-specific part.
        if (scheme == "http" || scheme == "https") {
            if (uri.host.isNullOrEmpty() || uri.rawUserInfo != null) return UrlKind.BLOCKED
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
