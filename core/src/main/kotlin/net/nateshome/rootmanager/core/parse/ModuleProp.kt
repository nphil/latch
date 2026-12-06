package net.nateshome.rootmanager.core.parse

import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.shell.Quote

/** State of a module folder, from the names of the entries inside it. */
data class ModuleFlags(
    val disabled: Boolean = false,
    val remove: Boolean = false,
    val update: Boolean = false,
    val action: Boolean = false,
    val webUi: Boolean = false,
) {
    companion object {
        /** From a directory listing of `/data/adb/modules/<id>` (names only). */
        fun fromEntries(names: Collection<String>) = ModuleFlags(
            disabled = "disable" in names,
            remove = "remove" in names,
            update = "update" in names,
            action = "action.sh" in names,
            webUi = "webroot" in names,
        )
    }
}

/** Parser for the `module.prop` format (shared by Magisk-style module systems). */
object ModuleProp {
    /** `key=value` lines; blank lines, `#` comments and lines without `=` are skipped. CRLF is tolerated. */
    fun parse(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            if (key.isEmpty()) continue
            out[key] = line.substring(eq + 1).trim()
        }
        return out
    }

    /** Builds a [Module]; null when `id` is missing or fails validation (such a folder is ignored). */
    fun toModule(props: Map<String, String>, flags: ModuleFlags): Module? {
        val id = props["id"] ?: return null
        if (!Quote.isValidModuleId(id)) return null
        return Module(
            id = id,
            name = props["name"].orEmpty().ifEmpty { id },
            version = props["version"].orEmpty(),
            versionCode = props["versionCode"]?.toIntOrNull() ?: -1,
            author = props["author"].orEmpty(),
            description = props["description"].orEmpty(),
            enabled = !flags.disabled,
            pendingRemove = flags.remove,
            pendingUpdate = flags.update,
            hasAction = flags.action,
            hasWebUi = flags.webUi,
            updateJson = props["updateJson"]?.takeIf { it.isNotEmpty() },
        )
    }
}
