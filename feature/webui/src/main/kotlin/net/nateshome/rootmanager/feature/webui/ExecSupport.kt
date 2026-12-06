/*
 * Command building and JavaScript callback text for `ksu.exec` and `ksu.spawn`.
 *
 * Derived from the KernelSU manager's WebViewInterface.kt (https://github.com/tiann/KernelSU),
 * Copyright (C) KernelSU contributors, licensed GPL-3.0. Adapted for this app: options and
 * arguments are quoted with the shared helper instead of being spliced into the command.
 */
package net.nateshome.rootmanager.feature.webui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.nateshome.rootmanager.core.shell.Quote

/** Options of `exec` and `spawn`: working directory and extra environment. */
data class ExecOptions(
    val cwd: String? = null,
    val env: List<Pair<String, String>> = emptyList(),
) {
    companion object {
        private val envName = Regex("[A-Za-z_][A-Za-z0-9_]*")

        /**
         * [json] is the `JSON.stringify(options)` text from the page: null, empty, `null` and `{}`
         * mean no options. Throws [IllegalArgumentException] for anything else that is not an
         * object with a string `cwd` and an `env` object with valid variable names.
         */
        fun parse(json: String?): ExecOptions {
            if (json.isNullOrBlank()) return ExecOptions()
            val element = try {
                Json.parseToJsonElement(json)
            } catch (e: Exception) {
                throw IllegalArgumentException("Options are not valid JSON")
            }
            if (element is JsonNull) return ExecOptions()
            val obj = element as? JsonObject ?: throw IllegalArgumentException("Options must be an object")
            val cwd = when (val v = obj["cwd"]) {
                null, is JsonNull -> null
                is JsonPrimitive -> v.content.takeIf { it.isNotEmpty() }
                else -> throw IllegalArgumentException("cwd must be a string")
            }
            val env = when (val v = obj["env"]) {
                null, is JsonNull -> emptyList()
                is JsonObject -> v.entries.map { (name, value) ->
                    require(envName.matches(name)) { "Invalid environment variable name" }
                    require(value is JsonPrimitive && value !is JsonNull) { "Environment values must be strings" }
                    name to value.content
                }
                else -> throw IllegalArgumentException("env must be an object")
            }
            return ExecOptions(cwd, env)
        }
    }
}

object ExecCommands {
    /**
     * `(` options, command `)` as a subshell, so a `cd` or `export` can never leak into the next
     * command when the root shell is shared, and with stdin closed so a command that reads input
     * cannot swallow the shell's own. A missing working directory stops the command (exit 1)
     * instead of running it somewhere else.
     */
    fun exec(command: String, optionsJson: String?): String = wrap(ExecOptions.parse(optionsJson), plain(command))

    /** Like [exec] with [argsJson] (a JSON array) appended: each element quoted as one argument. */
    fun spawn(command: String, argsJson: String?, optionsJson: String?): String {
        val options = ExecOptions.parse(optionsJson)
        val args = parseArgs(argsJson)
        val line = if (args.isEmpty()) plain(command) else plain(command) + " " + args.joinToString(" ") { Quote.arg(it) }
        return wrap(options, line)
    }

    fun parseArgs(argsJson: String?): List<String> {
        if (argsJson.isNullOrBlank()) return emptyList()
        val element = try {
            Json.parseToJsonElement(argsJson)
        } catch (e: Exception) {
            throw IllegalArgumentException("Arguments are not valid JSON")
        }
        if (element is JsonNull) return emptyList()
        val array = element as? JsonArray ?: throw IllegalArgumentException("Arguments must be an array")
        return array.map {
            require(it is JsonPrimitive && it !is JsonNull) { "Arguments must be strings or numbers" }
            it.content
        }
    }

    /** [block]'s value, or null when it rejects its input (the page gets nothing back). */
    inline fun <T> runCatchingOrNull(block: () -> T): T? = try {
        block()
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun plain(command: String): String {
        require(command.isNotBlank()) { "Empty command" }
        require('\u0000' !in command) { "Command contains NUL" }
        return command
    }

    private fun wrap(options: ExecOptions, line: String): String = buildString {
        append("(\n")
        options.cwd?.let { append("cd ").append(Quote.arg(it)).append(" || exit 1\n") }
        for ((name, value) in options.env) append("export ").append(name).append('=').append(Quote.arg(value)).append('\n')
        append(line).append("\n) </dev/null")
    }
}

/** JavaScript the host runs in the page to deliver results. */
object JsCallbacks {
    // A global function or property path such as `exec_callback_1_2` or `window.cb`; nothing that could carry code.
    private val callbackName = Regex("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*")

    fun isValidCallbackName(name: String): Boolean = name.length <= 200 && callbackName.matches(name)

    /** A JavaScript string literal for [text]. */
    fun quote(text: String): String = JsonPrimitive(text).toString()

    fun execResult(callback: String, code: Int, stdout: String, stderr: String): String {
        require(isValidCallbackName(callback)) { "Invalid callback name" }
        return "(function() { try { $callback($code, ${quote(stdout)}, ${quote(stderr)}); } catch(e) { console.error(e); } })();"
    }

    /** [stream] is `stdout` or `stderr`. */
    fun spawnData(callback: String, stream: String, data: String): String {
        require(isValidCallbackName(callback)) { "Invalid callback name" }
        require(stream == "stdout" || stream == "stderr") { "Invalid stream" }
        return "(function() { try { $callback.$stream.emit('data', ${quote(data)}); } catch(e) { console.error('emitData', e); } })();"
    }

    fun spawnExit(callback: String, code: Int): String {
        require(isValidCallbackName(callback)) { "Invalid callback name" }
        return "(function() { try { $callback.emit('exit', $code); } catch(e) { console.error('emitExit', e); } })();"
    }

    fun spawnError(callback: String, code: Int, message: String): String {
        require(isValidCallbackName(callback)) { "Invalid callback name" }
        return "(function() { try { var err = new Error(); err.exitCode = $code; err.message = ${quote(message)}; $callback.emit('error', err); } catch(e) { console.error('emitErr', e); } })();"
    }
}
