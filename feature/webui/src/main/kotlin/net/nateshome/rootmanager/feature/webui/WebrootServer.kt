/*
 * Serves a module's webroot to the WebView by reading the files as root.
 *
 * Derived from the KernelSU manager's SuFilePathHandler.java (https://github.com/tiann/KernelSU)
 * and WebUI X's WebrootPathHandler.kt (https://github.com/MMRLApp/WebUI-X-Portable),
 * Copyright (C) KernelSU and MMRL contributors, licensed GPL-3.0. Adapted for this app: files are
 * read through [RootShell]; a requested path must resolve (symlinks included) to a regular file
 * inside the module's own `webroot/`.
 */
package net.nateshome.rootmanager.feature.webui

import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell
import java.util.Base64

/** One answer for the WebView. [status] 200 carries a body. */
class WebResponseData(
    val status: Int,
    val reason: String,
    val mimeType: String?,
    val encoding: String?,
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    companion object {
        fun error(status: Int, reason: String) =
            WebResponseData(status, reason, "text/plain", "utf-8", emptyMap(), reason.toByteArray(Charsets.UTF_8))
    }
}

/** Builds the root commands that read files; pure so they can be checked without a device. */
object WebrootCommands {
    /** Files bigger than this are refused rather than pulled through the shell as text. */
    const val MAX_FILE_BYTES = 24L * 1024 * 1024

    const val EXIT_OUTSIDE = 43
    const val EXIT_MISSING = 44

    /**
     * Prints the file at `root/rel` as one line of base64, but only when its fully resolved path
     * (symlinks followed) is inside the resolved [root] and it is a regular file of an allowed size.
     * Exit 43: resolves outside [root]. Exit 44: not a readable regular file.
     */
    fun readFile(root: String, rel: String): String {
        val r = Quote.arg(root)
        val f = Quote.arg("$root/$rel")
        return "(r=\$(readlink -f -- $r) && f=\$(readlink -f -- $f) && " +
            "case \"\$f\" in \"\$r\"/*) " +
            "if [ -f \"\$f\" ] && [ \"\$(stat -c %s \"\$f\")\" -le $MAX_FILE_BYTES ]; then base64 -w0 < \"\$f\" || exit $EXIT_MISSING; else exit $EXIT_MISSING; fi ;; " +
            "*) exit $EXIT_OUTSIDE ;; esac)"
    }

    /** Names (relative to [configDir]) of the custom `style/`, `js/head/` and `js/body/` files, one per line. */
    fun listCustomFiles(configDir: String): String =
        "(cd ${Quote.arg(configDir)} 2>/dev/null || exit 0; " +
            "for d in style js/head js/body; do [ -d \"\$d\" ] || continue; " +
            "for f in \"\$d\"/*; do [ -f \"\$f\" ] && echo \"\$f\"; done; done)"

    /** Prints the file at [path]; the exit status tells whether it exists. */
    fun readText(path: String): String = "[ -f ${Quote.arg(path)} ] && cat ${Quote.arg(path)}"
}

/**
 * Answers requests for the module's own origin (`https://<label>.mui.invalid/...`). Nothing outside the module's webroot (and
 * its `.config/{style,js}` custom files) can be returned.
 */
class WebrootServer(
    private val shell: RootShell,
    moduleId: String,
    private val config: WebrootConfig,
    private val insets: () -> Insets = { Insets.Zero },
    private val onInsetsRequested: () -> Unit = {},
    private val colorsCss: () -> String = { "" },
    modulesDir: String = WebUiPaths.MODULES_DIR,
) {
    private val origin = ModuleOrigin.of(moduleId)
    private val webroot = WebUiPaths.webroot(moduleId, modulesDir)
    private val configDir = WebUiPaths.configDir(moduleId)

    /** [path] is the decoded URL path, for example `/index.html`. */
    suspend fun serve(path: String): WebResponseData {
        val rel = WebrootPath.resolve(path) ?: return WebResponseData.error(403, "Forbidden")
        when (rel) {
            "internal/insets.css" -> {
                onInsetsRequested()
                return css(insets().css)
            }
            "internal/colors.css" -> return css(colorsCss())
        }
        if (rel.startsWith("internal/")) return WebResponseData.error(404, "Not Found")
        if (rel.startsWith(".config/")) return serveCustom(rel.removePrefix(".config/"))

        var servedRel = rel
        var bytes = read(webroot, rel)
        if (bytes is Read.Missing && config.historyFallback) {
            val fallback = WebrootPath.resolve("/" + config.historyFallbackFile)
            if (fallback != null) {
                servedRel = fallback
                bytes = read(webroot, fallback)
            }
        }
        return when (bytes) {
            is Read.Outside -> WebResponseData.error(403, "Forbidden")
            is Read.Missing -> WebResponseData.error(404, "Not Found")
            is Read.Data -> respond(servedRel, bytes.bytes)
        }
    }

    private suspend fun respond(rel: String, bytes: ByteArray): WebResponseData {
        val name = rel.substringAfterLast('/')
        val mime = MimeTypes.guess(name)
        val isHtml = mime == "text/html"
        var body = bytes
        if (isHtml) body = injectHtml(String(bytes, Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
        return WebResponseData(200, "OK", mime, MimeTypes.encodingFor(mime), config.headersFor(name, HostPolicy.isDocumentLike(mime), origin), body)
    }

    private suspend fun injectHtml(html: String): String {
        var out = html
        val head = StringBuilder()
        val bodyEnd = StringBuilder()
        if (config.autoAddInsets) {
            onInsetsRequested()
            head.append("<!-- host: insets -->\n<style type=\"text/css\">\n").append(insets().css).append("\n</style>")
        }
        val custom = customTags()
        head.append(custom.first)
        bodyEnd.append(custom.second)
        out = HtmlInject.intoHead(out, head.toString())
        return HtmlInject.intoBodyEnd(out, bodyEnd.toString())
    }

    /** Tags for the module's custom CSS and JS: (head part, end-of-body part). */
    private suspend fun customTags(): Pair<String, String> {
        val result = shell.run(WebrootCommands.listCustomFiles(configDir))
        if (!result.isSuccess) return "" to ""
        return CustomFiles.tags(result.stdout)
    }

    private suspend fun serveCustom(rel: String): WebResponseData {
        // Only the three custom-file folders are reachable, and never a nested walk out of them.
        val allowed = CustomFiles.folders.any { rel.startsWith("$it/") }
        if (!allowed) return WebResponseData.error(404, "Not Found")
        return when (val r = read(configDir, rel)) {
            is Read.Outside -> WebResponseData.error(403, "Forbidden")
            is Read.Missing -> WebResponseData.error(404, "Not Found")
            is Read.Data -> {
                val mime = MimeTypes.guess(rel.substringAfterLast('/'))
                WebResponseData(200, "OK", mime, MimeTypes.encodingFor(mime), emptyMap(), r.bytes)
            }
        }
    }

    private fun css(text: String) =
        WebResponseData(200, "OK", "text/css", "utf-8", emptyMap(), text.toByteArray(Charsets.UTF_8))

    private sealed interface Read {
        class Data(val bytes: ByteArray) : Read
        data object Outside : Read
        data object Missing : Read
    }

    private suspend fun read(root: String, rel: String): Read {
        val result = shell.run(WebrootCommands.readFile(root, rel))
        return when {
            result.isSuccess -> try {
                Read.Data(Base64.getDecoder().decode(result.stdout.joinToString("").trim()))
            } catch (_: IllegalArgumentException) {
                Read.Missing
            }
            result.exitCode == WebrootCommands.EXIT_OUTSIDE -> Read.Outside
            else -> Read.Missing
        }
    }
}

/** Custom CSS and JS from the module's config directory, injected into HTML pages. */
object CustomFiles {
    val folders = listOf("style", "js/head", "js/body")

    // Names end up inside an HTML attribute, so only plain file names are accepted.
    private val safeName = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")

    /** From the lines of [WebrootCommands.listCustomFiles]: (tags for `<head>`, tags for the end of `<body>`). */
    fun tags(lines: List<String>): Pair<String, String> {
        val head = StringBuilder()
        val body = StringBuilder()
        for (line in lines) {
            val folder = folders.firstOrNull { line.startsWith("$it/") } ?: continue
            val name = line.removePrefix("$folder/")
            if (!safeName.matches(name)) continue
            val ext = name.substringAfterLast('.', "").lowercase()
            val url = "/.config/$folder/$name"
            when {
                folder == "style" && ext == "css" ->
                    head.append("\n<link data-user-extension rel=\"stylesheet\" href=\"$url\" type=\"text/css\" />")
                folder != "style" && (ext == "js" || ext == "cjs" || ext == "mjs") -> {
                    val type = if (ext == "mjs") " type=\"module\"" else ""
                    val tag = "\n<script data-user-extension src=\"$url\"$type></script>"
                    if (folder == "js/head") head.append(tag) else body.append(tag)
                }
            }
        }
        return head.toString() to body.toString()
    }
}
