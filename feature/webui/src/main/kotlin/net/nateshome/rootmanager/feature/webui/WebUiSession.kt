/*
 * One open module page: the state the bridge reads and the way back to the screen.
 *
 * Derived from the KernelSU manager's WebUIState.kt (https://github.com/tiann/KernelSU),
 * Copyright (C) KernelSU contributors, licensed GPL-3.0. Adapted for this app: no Compose state,
 * and no Android types, so the bridge can be tested on the JVM.
 */
package net.nateshome.rootmanager.feature.webui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.shell.ShellResult

/** What the bridge may ask of the screen. Implementations switch to the main thread themselves. */
interface WebUiHost {
    fun toast(message: String)
    fun setFullScreen(enable: Boolean)
    fun setEdgeToEdge(enable: Boolean)

    /** Closes the page. */
    fun finishPage()

    /** Runs [script] in the page. */
    fun runJs(script: String)

    /** Installed packages of the main user; empty when the list cannot be read. */
    fun loadPackages(): List<PackageEntry>

    /** Pins a home-screen shortcut that opens this module's page; true when the launcher accepted the request. */
    fun createShortcut(): Boolean
    fun hasShortcut(): Boolean
}

class WebUiSession(
    val moduleId: String,
    val shell: RootShell,
    val host: WebUiHost,
    val scope: CoroutineScope,
    val modulesDir: String = WebUiPaths.MODULES_DIR,
    /** Secret of this page session for synchronous bridge calls; only the injected bridge script knows it. */
    val rpcToken: String = RpcToken.generate(),
) : BridgeContext {
    val origin: ModuleOrigin = ModuleOrigin.of(moduleId)
    val moduleDir: String = WebUiPaths.moduleDir(moduleId, modulesDir)

    /** True only while the page shown comes from the module's own origin. Read on bridge threads. */
    @Volatile
    override var bridgeAllowed: Boolean = false

    @Volatile
    var insets: Insets = Insets.Zero

    /** The page asked for window insets (`enableEdgeToEdge(true)`, or it loaded insets.css). */
    @Volatile
    var insetsEnabled: Boolean = false

    override fun runRoot(command: String): ShellResult = runBlocking(Dispatchers.IO) { shell.run(command) }

    fun lookupBlocking(): ModuleLookup = runBlocking(Dispatchers.IO) { ModuleState.lookup(shell, moduleId, modulesDir) }

    /** Runs [script] in the page, unless the page is no longer the module's own. */
    fun runJs(script: String) {
        if (bridgeAllowed) host.runJs(script)
    }

    /** Called for every top-level page start; decides whether the bridge may answer. */
    fun onPageUrl(url: String?) {
        bridgeAllowed = origin.isModuleUrl(url)
    }
}
