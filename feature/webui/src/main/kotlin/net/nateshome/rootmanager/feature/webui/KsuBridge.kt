/*
 * The `ksu` object that module pages call.
 *
 * Derived from the KernelSU manager's WebViewInterface.kt (https://github.com/tiann/KernelSU),
 * Copyright (C) KernelSU contributors, licensed GPL-3.0, and WebUI X's KernelSUInterface.kt
 * (https://github.com/MMRLApp/WebUI-X-Portable). Adapted for this app: commands run through the
 * shared root shell with quoted options, and nothing answers once the page left the module's origin.
 */
package net.nateshome.rootmanager.feature.webui

import android.webkit.JavascriptInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import net.nateshome.rootmanager.core.shell.ShellEvent
import java.util.concurrent.atomic.AtomicInteger

class KsuBridge(private val session: WebUiSession) {
    private val io = KsuIo(session)
    private val pm = KsuPm(session)
    private val runningSpawns = AtomicInteger()

    /** Synchronous: the command's output, trimmed. Empty when refused or failed to start. */
    @JavascriptInterface
    fun exec(cmd: String): String {
        if (!session.bridgeAllowed) return ""
        val command = ExecCommands.runCatchingOrNull { ExecCommands.exec(cmd, null) } ?: return ""
        return session.runRoot(command).out.trim()
    }

    @JavascriptInterface
    fun exec(cmd: String, callbackFunc: String) = exec(cmd, null, callbackFunc)

    @JavascriptInterface
    fun exec(cmd: String, options: String?, callbackFunc: String) {
        if (!session.bridgeAllowed || !JsCallbacks.isValidCallbackName(callbackFunc)) return
        val command = try {
            ExecCommands.exec(cmd, options)
        } catch (e: IllegalArgumentException) {
            session.runJs(JsCallbacks.execResult(callbackFunc, 1, "", e.message.orEmpty()))
            return
        }
        session.scope.launch(Dispatchers.IO) {
            val result = try {
                session.shell.run(command)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                session.runJs(JsCallbacks.execResult(callbackFunc, -1, "", e.message.orEmpty()))
                return@launch
            }
            session.runJs(JsCallbacks.execResult(callbackFunc, result.exitCode, result.out, result.err))
        }
    }

    /** [args] is a JSON array; each element reaches the program as one argument. */
    @JavascriptInterface
    fun spawn(command: String, args: String, options: String?, callbackFunc: String) {
        if (!session.bridgeAllowed || !JsCallbacks.isValidCallbackName(callbackFunc)) return
        val line = try {
            ExecCommands.spawn(command, args, options)
        } catch (e: IllegalArgumentException) {
            session.runJs(JsCallbacks.spawnError(callbackFunc, 1, e.message.orEmpty()))
            session.runJs(JsCallbacks.spawnExit(callbackFunc, 1))
            return
        }
        if (runningSpawns.incrementAndGet() > MAX_SPAWNS) {
            runningSpawns.decrementAndGet()
            session.runJs(JsCallbacks.spawnError(callbackFunc, 1, "Too many running commands"))
            session.runJs(JsCallbacks.spawnExit(callbackFunc, 1))
            return
        }
        session.scope.launch(Dispatchers.IO) {
            val errors = ArrayList<String>()
            var code = -1
            try {
                session.shell.stream(line).collect { event ->
                    when (event) {
                        is ShellEvent.Line -> {
                            if (event.isError) errors += event.text
                            session.runJs(JsCallbacks.spawnData(callbackFunc, if (event.isError) "stderr" else "stdout", event.text))
                        }
                        is ShellEvent.Exit -> code = event.code
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors += e.message.orEmpty()
            } finally {
                runningSpawns.decrementAndGet()
            }
            session.runJs(JsCallbacks.spawnExit(callbackFunc, code))
            if (code != 0) session.runJs(JsCallbacks.spawnError(callbackFunc, code, errors.joinToString("\n")))
        }
    }

    @JavascriptInterface
    fun toast(msg: String) {
        if (session.bridgeAllowed) session.host.toast(msg)
    }

    @JavascriptInterface
    fun fullScreen(enable: Boolean) {
        if (!session.bridgeAllowed) return
        session.host.setFullScreen(enable)
        enableEdgeToEdge(enable)
    }

    @JavascriptInterface
    fun enableEdgeToEdge() = enableEdgeToEdge(true)

    @JavascriptInterface
    fun enableEdgeToEdge(enable: Boolean) {
        if (!session.bridgeAllowed) return
        session.insetsEnabled = enable
        session.host.setEdgeToEdge(enable)
    }

    @JavascriptInterface
    fun moduleInfo(): String {
        if (!session.bridgeAllowed) return "{}"
        val module = when (val found = session.lookupBlocking()) {
            is ModuleLookup.Ready -> found.module
            is ModuleLookup.Unavailable -> found.module
            ModuleLookup.NotInstalled -> return """{"moduleDir":${JsCallbacks.quote(session.moduleDir)}}"""
        }
        return ModuleState.infoJson(module, session.moduleDir)
    }

    @Deprecated("Use ksu.pm().listPackages()")
    @JavascriptInterface
    fun listPackages(type: String): String = if (session.bridgeAllowed) pm.listPackages(type) else "[]"

    @JavascriptInterface
    fun listUserPackages(): String = if (session.bridgeAllowed) pm.listPackages("user") else "[]"

    @JavascriptInterface
    fun listSystemPackages(): String = if (session.bridgeAllowed) pm.listPackages("system") else "[]"

    @Deprecated("Use ksu.pm().getPackagesInfo()")
    @JavascriptInterface
    fun getPackagesInfo(packageNamesJson: String): String =
        if (session.bridgeAllowed) PackagesJson.getPackagesInfo(session.host.loadPackages(), packageNamesJson, perUser = false) else "[]"

    @JavascriptInterface
    fun createShortcut(): Boolean = session.bridgeAllowed && runCatching { session.host.createShortcut() }.getOrDefault(false)

    @JavascriptInterface
    fun hasShortcut(): Boolean = session.bridgeAllowed && runCatching { session.host.hasShortcut() }.getOrDefault(false)

    /** True when the shell reports success; for pages that only need a yes or no. */
    @JavascriptInterface
    fun execBool(cmd: String): Boolean {
        if (!session.bridgeAllowed) return false
        val command = ExecCommands.runCatchingOrNull { ExecCommands.exec(cmd, null) } ?: return false
        return session.runRoot(command).isSuccess
    }

    /** This app is not MMRL; pages that branch on this take their generic path. */
    @JavascriptInterface
    fun mmrl(): Boolean = false

    @JavascriptInterface
    fun exit() {
        if (session.bridgeAllowed) session.host.finishPage()
    }

    @JavascriptInterface
    fun io(): KsuIo? = if (session.bridgeAllowed) io else null

    @JavascriptInterface
    fun pm(): KsuPm? = if (session.bridgeAllowed) pm else null

    fun destroy() = io.destroy()

    companion object {
        const val MAX_SPAWNS = 16
    }
}

/** `ksu.pm()`: package lists and details for every user. */
class KsuPm(private val session: WebUiSession) {
    @JavascriptInterface
    fun version(): Int = PackagesJson.PM_VERSION

    @JavascriptInterface
    fun listPackages(type: String): String =
        if (session.bridgeAllowed) PackagesJson.listPackages(session.host.loadPackages(), type) else "[]"

    @JavascriptInterface
    fun getPackagesInfo(packageNamesJson: String): String =
        if (session.bridgeAllowed) PackagesJson.getPackagesInfo(session.host.loadPackages(), packageNamesJson, perUser = true) else "[]"
}
