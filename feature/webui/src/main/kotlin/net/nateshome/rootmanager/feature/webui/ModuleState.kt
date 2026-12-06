/*
 * Module lookup and `ksu.moduleInfo()` for the WebUI host.
 *
 * Derived from the KernelSU manager's WebUIActivity/WebViewHelper/WebViewInterface
 * (https://github.com/tiann/KernelSU), Copyright (C) KernelSU contributors, licensed GPL-3.0.
 * Adapted for this app: reads the module folder through [RootShell] and core's module.prop parser.
 */
package net.nateshome.rootmanager.feature.webui

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.parse.ModuleFlags
import net.nateshome.rootmanager.core.parse.ModuleProp
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell

/** Can the WebUI of a module be opened right now? */
sealed interface ModuleLookup {
    /** Installed, enabled, not waiting for a reboot to be removed or updated, and has a `webroot/`. */
    data class Ready(val module: Module) : ModuleLookup

    data object NotInstalled : ModuleLookup

    /** Installed but not usable now; [reason] is a short sentence for a toast. */
    data class Unavailable(val module: Module, val reason: String) : ModuleLookup
}

object ModuleState {
    suspend fun lookup(shell: RootShell, moduleId: String, modulesDir: String = WebUiPaths.MODULES_DIR): ModuleLookup {
        if (!Quote.isValidModuleId(moduleId)) return ModuleLookup.NotInstalled
        val dir = WebUiPaths.moduleDir(moduleId, modulesDir)
        val listing = shell.run("ls -A1 ${Quote.arg(dir)}")
        if (!listing.isSuccess) return ModuleLookup.NotInstalled
        val flags = ModuleFlags.fromEntries(listing.stdout.map { it.trim() })
        val props = shell.run("cat ${Quote.arg("$dir/module.prop")}")
        val parsed = if (props.isSuccess) ModuleProp.parse(props.out) else emptyMap()
        // The folder name is the id; a mismatching `id=` line must not redirect the page to another folder.
        val module = ModuleProp.toModule(parsed + ("id" to moduleId), flags) ?: return ModuleLookup.NotInstalled
        val reason = when {
            !module.hasWebUi -> "${module.name} has no WebUI"
            !module.enabled -> "${module.name} is turned off"
            module.pendingRemove -> "${module.name} is being removed at the next reboot"
            module.pendingUpdate -> "${module.name} updates at the next reboot"
            else -> null
        }
        return if (reason == null) ModuleLookup.Ready(module) else ModuleLookup.Unavailable(module, reason)
    }

    /** Text of `ksu.moduleInfo()`: the module folder plus the fields KernelSU's module list has. */
    fun infoJson(module: Module, moduleDir: String): String = buildJsonObject {
        put("moduleDir", moduleDir)
        put("id", module.id)
        put("name", module.name)
        put("author", module.author)
        put("version", module.version)
        put("versionCode", module.versionCode)
        put("description", module.description)
        put("enabled", module.enabled)
        put("update", module.pendingUpdate)
        put("remove", module.pendingRemove)
        put("updateJson", JsonPrimitive(module.updateJson.orEmpty()))
        put("web", module.hasWebUi)
        put("action", module.hasAction)
    }.toString()

    /** `config.json` of the page and the per-module override file, as text (null when absent). */
    suspend fun readConfig(shell: RootShell, moduleId: String, modulesDir: String = WebUiPaths.MODULES_DIR): WebrootConfig {
        val base = shell.run(WebrootCommands.readText(WebUiPaths.webroot(moduleId, modulesDir) + "/config.json"))
        val overrides = shell.run(WebrootCommands.readText(WebUiPaths.configDir(moduleId) + "/config.webroot.json"))
        return WebrootConfig.parse(base.takeIf { it.isSuccess }?.out, overrides.takeIf { it.isSuccess }?.out)
    }
}
