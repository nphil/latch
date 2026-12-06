/*
 * Window insets as CSS variables for module pages.
 *
 * Derived from the KernelSU manager's Insets.kt (https://github.com/tiann/KernelSU), which in
 * turn comes from WebUI-X-Portable (https://github.com/MMRLApp/WebUI-X-Portable).
 * Copyright (C) KernelSU and MMRL contributors, licensed GPL-3.0. Adapted for this app.
 */
package net.nateshome.rootmanager.feature.webui

/** Inset sizes in CSS pixels (device-independent). */
data class Insets(
    val top: Int,
    val bottom: Int,
    val left: Int,
    val right: Int,
) {
    /** Stylesheet text, served at `/internal/insets.css` and injected into HTML pages. */
    val css: String
        get() = buildString {
            appendLine(":root {")
            appendLine("\t--safe-area-inset-top: ${top}px;")
            appendLine("\t--safe-area-inset-right: ${right}px;")
            appendLine("\t--safe-area-inset-bottom: ${bottom}px;")
            appendLine("\t--safe-area-inset-left: ${left}px;")
            appendLine("\t--window-inset-top: var(--safe-area-inset-top, 0px);")
            appendLine("\t--window-inset-bottom: var(--safe-area-inset-bottom, 0px);")
            appendLine("\t--window-inset-left: var(--safe-area-inset-left, 0px);")
            appendLine("\t--window-inset-right: var(--safe-area-inset-right, 0px);")
            appendLine("\t--f7-safe-area-top: var(--window-inset-top, 0px) !important;")
            appendLine("\t--f7-safe-area-bottom: var(--window-inset-bottom, 0px) !important;")
            appendLine("\t--f7-safe-area-left: var(--window-inset-left, 0px) !important;")
            appendLine("\t--f7-safe-area-right: var(--window-inset-right, 0px) !important;")
            append("}")
        }

    /** Script that updates the variables of an already loaded page. */
    val js: String
        get() = "(function() { var s = document.documentElement.style;" +
            " s.setProperty('--safe-area-inset-top', '${top}px');" +
            " s.setProperty('--safe-area-inset-right', '${right}px');" +
            " s.setProperty('--safe-area-inset-bottom', '${bottom}px');" +
            " s.setProperty('--safe-area-inset-left', '${left}px'); })();"

    companion object {
        val Zero = Insets(0, 0, 0, 0)
    }
}

/** Puts text into an HTML document without a parser. */
object HtmlInject {
    private val headOpen = Regex("<head(\\s[^>]*)?>", RegexOption.IGNORE_CASE)
    private val bodyClose = Regex("</body\\s*>", RegexOption.IGNORE_CASE)

    /** Right after the opening `<head>` tag; at the very start when the page has none. */
    fun intoHead(html: String, snippet: String): String {
        if (snippet.isEmpty()) return html
        val m = headOpen.find(html) ?: return snippet + "\n" + html
        return html.substring(0, m.range.last + 1) + "\n" + snippet + html.substring(m.range.last + 1)
    }

    /** Just before the last `</body>`; at the end when the page has none. */
    fun intoBodyEnd(html: String, snippet: String): String {
        if (snippet.isEmpty()) return html
        val m = bodyClose.findAll(html).lastOrNull() ?: return html + "\n" + snippet
        return html.substring(0, m.range.first) + snippet + "\n" + html.substring(m.range.first)
    }
}
