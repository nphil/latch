/*
 * The channel between a module page and the host.
 *
 * `addJavascriptInterface` would hand the bridge to every frame of the page, including frames
 * from other origins, and the host cannot tell which frame called. So the bridge is not exposed
 * that way. Instead:
 *  - a small script ([BridgeShim]) is injected by `addDocumentStartJavaScript` into the module's
 *    own origin only and builds the `ksu` object (same API as KernelSU's) from it;
 *  - calls that return nothing travel through `addWebMessageListener`, which reports the sender's
 *    origin and whether it is the main frame ([MessageGate]);
 *  - calls that return a value (`ksu.moduleInfo()`, `ksu.io()...`) must be synchronous, which a
 *    message channel cannot do, so they use a synchronous request to `/internal/rpc` on the
 *    module's origin, answered by the host ([RpcEndpoint]) only when it carries this session's
 *    secret token. Frames of other origins never receive the script, so never learn the token.
 */
package net.nateshome.rootmanager.feature.webui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.security.MessageDigest
import java.security.SecureRandom

/** Marks the methods a page may call. Nothing else on the bridge objects is reachable. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class Rpc

object RpcToken {
    private val random = SecureRandom()

    fun generate(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
}

/** Calls `@Rpc` methods by name. [command] is `target.method`; see [receiver] for the targets. */
class BridgeRpc(private val bridge: KsuBridge, private val downloads: Any) {

    /** Runs [command] with [argsJson] (a JSON array) and returns `{"r":value}` or `{"e":"message"}`. */
    fun invoke(command: String, argsJson: String?): String {
        val reply = try {
            JsonObject(mapOf("r" to call(command, parseArgs(argsJson))))
        } catch (e: RpcException) {
            JsonObject(mapOf("e" to JsonPrimitive(e.message)))
        }
        return reply.toString()
    }

    /** A message from the page: `{"c": command, "a": args}`. The result is dropped (these calls return nothing). */
    fun invokeMessage(data: String) {
        if (data.length > MAX_MESSAGE_CHARS) return
        val obj = try {
            Json.parseToJsonElement(data) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return
        val command = (obj["c"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
        val args = obj["a"] as? JsonArray ?: return
        try {
            call(command, args)
        } catch (_: RpcException) {
            // Nothing to tell the page: these calls have no result.
        }
    }

    private fun parseArgs(argsJson: String?): JsonArray {
        if (argsJson == null) return JsonArray(emptyList())
        if (argsJson.length > MAX_MESSAGE_CHARS) throw RpcException("arguments too large")
        return try {
            Json.parseToJsonElement(argsJson) as? JsonArray
        } catch (_: Exception) {
            null
        } ?: throw RpcException("arguments must be a JSON array")
    }

    private fun call(command: String, args: JsonArray): JsonElement {
        val dot = command.lastIndexOf('.')
        if (dot <= 0 || dot == command.length - 1) throw RpcException("bad command")
        val target = command.substring(0, dot)
        val name = command.substring(dot + 1)
        if (!methodName.matches(name) || args.size > MAX_ARGS) throw RpcException("bad command")
        val (receiver, rest) = receiver(target, args)
        val candidates = receiver.javaClass.methods.filter {
            it.name == name && it.parameterCount == rest.size && it.isAnnotationPresent(Rpc::class.java)
        }
        if (candidates.isEmpty()) throw RpcException("no such method")
        var failure: RpcException? = null
        for (method in candidates) {
            val values = try {
                convert(method, rest)
            } catch (e: RpcException) {
                failure = e
                continue
            }
            return try {
                encode(method.invoke(receiver, *values))
            } catch (e: InvocationTargetException) {
                throw RpcException(e.targetException.message ?: "failed")
            } catch (e: IllegalAccessException) {
                throw RpcException("no such method")
            }
        }
        throw failure ?: RpcException("bad arguments")
    }

    private fun receiver(target: String, args: List<JsonElement>): Pair<Any, List<JsonElement>> = when (target) {
        "ksu" -> bridge to args
        "ksu_download" -> downloads to args
        "pm" -> (bridge.pm() ?: throw RpcException("denied")) to args
        "io" -> (bridge.io() ?: throw RpcException("denied")) to args
        "io.File" -> {
            val path = (args.firstOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw RpcException("bad path")
            (bridge.io() ?: throw RpcException("denied")).File(path) to args.drop(1)
        }
        "io.FileInputStream" -> (bridge.io() ?: throw RpcException("denied")).FileInputStream() to args
        "io.FileOutputStream" -> (bridge.io() ?: throw RpcException("denied")).FileOutputStream() to args
        "io.RandomAccessFile" -> (bridge.io() ?: throw RpcException("denied")).RandomAccessFile() to args
        else -> throw RpcException("no such target")
    }

    private fun convert(method: Method, args: List<JsonElement>): Array<Any?> = Array(args.size) { i ->
        val type = method.parameterTypes[i]
        val element = args[i]
        if (element is JsonNull) {
            if (type.isPrimitive) throw RpcException("bad arguments")
            return@Array null
        }
        val p = element as? JsonPrimitive ?: throw RpcException("bad arguments")
        when (type) {
            String::class.java -> p.content
            java.lang.Boolean.TYPE -> p.booleanOrNull ?: throw RpcException("bad arguments")
            java.lang.Integer.TYPE -> number(p).toInt()
            java.lang.Long.TYPE -> p.content.toLongOrNull() ?: number(p).toLong()
            java.lang.Float.TYPE -> number(p).toFloat()
            java.lang.Double.TYPE -> number(p)
            else -> throw RpcException("bad arguments")
        }
    }

    private fun number(p: JsonPrimitive): Double = if (p.isString) throw RpcException("bad arguments") else p.content.toDoubleOrNull() ?: throw RpcException("bad arguments")

    private fun encode(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is Boolean -> JsonPrimitive(value)
        is String -> JsonPrimitive(value)
        is Number -> if (value.toDouble().isFinite()) JsonPrimitive(value) else JsonNull
        else -> JsonNull
    }

    private class RpcException(message: String) : Exception(message)

    companion object {
        const val MAX_MESSAGE_CHARS = 4 * 1024 * 1024
        private const val MAX_ARGS = 8
        private val methodName = Regex("[A-Za-z][A-Za-z0-9]*")
    }
}

/** Decides whether a message from the page may be acted on. */
object MessageGate {
    /** Only the module's own main frame, while the page shown is the module's. */
    fun accept(origin: ModuleOrigin, sourceOrigin: String?, isMainFrame: Boolean, bridgeAllowed: Boolean): Boolean =
        isMainFrame && bridgeAllowed && origin.isOrigin(sourceOrigin)
}

/** Answers the synchronous bridge calls (`GET /internal/rpc?t=<token>&c=<command>&a=<args>`). */
class RpcEndpoint(private val rpc: BridgeRpc, private val session: WebUiSession) {
    /**
     * [isMainFrame] is the request's own type (a page navigating here), not the frame that
     * made it; the secret token is what ties a call to the injected script.
     */
    fun handle(httpMethod: String, isMainFrame: Boolean, token: String?, command: String?, argsJson: String?): WebResponseData {
        if (httpMethod != "GET" || isMainFrame || !session.bridgeAllowed) return WebResponseData.error(403, "Forbidden")
        val expected = session.rpcToken.toByteArray(Charsets.UTF_8)
        if (token == null || !MessageDigest.isEqual(token.toByteArray(Charsets.UTF_8), expected)) return WebResponseData.error(403, "Forbidden")
        if (command == null) return WebResponseData.error(400, "Bad Request")
        val body = rpc.invoke(command, argsJson).toByteArray(Charsets.UTF_8)
        return WebResponseData(
            200,
            "OK",
            "application/json",
            "utf-8",
            mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"),
            body,
        )
    }

    companion object {
        const val PATH = "/internal/rpc"
    }
}

/** The script that builds `ksu` and `ksu_download` for a module's own main frame. */
object BridgeShim {
    /** Name of the message channel object (`addWebMessageListener`). */
    const val CHANNEL = "ksuNative"

    fun script(token: String): String = TEMPLATE.replace("__TOKEN__", token).replace("__SPEC__", spec().toString())

    /**
     * For each target, each `@Rpc` method name with the argument counts of its overloads that
     * return nothing (those go through the message channel for `ksu` and `ksu_download`).
     */
    internal fun spec(): JsonObject = JsonObject(
        mapOf(
            "ksu" to methods(KsuBridge::class.java, posted = true),
            "download" to methods(DownloadBridge::class.java, posted = true),
            "io" to methods(KsuIo::class.java, posted = false),
            "file" to methods(KsuIo.FileInterface::class.java, posted = false),
            "fileInputStream" to methods(KsuIo.FileInputStreamInterface::class.java, posted = false),
            "fileOutputStream" to methods(KsuIo.FileOutputStreamInterface::class.java, posted = false),
            "randomAccessFile" to methods(KsuIo.RandomAccessFileInterface::class.java, posted = false),
            "pm" to methods(KsuPm::class.java, posted = false),
        ),
    )

    private fun methods(type: Class<*>, posted: Boolean): JsonObject {
        val byName = type.methods.filter { it.isAnnotationPresent(Rpc::class.java) }.groupBy { it.name }
        return JsonObject(
            byName.toSortedMap().mapValues { (_, overloads) ->
                val counts = if (posted) overloads.filter { it.returnType == Void.TYPE }.map { it.parameterCount }.distinct().sorted() else emptyList()
                JsonArray(counts.map(::JsonPrimitive))
            },
        )
    }

    private val TEMPLATE = """
(function () {
  'use strict';
  if (window.top !== window || window.ksu) return;
  var TOKEN = '__TOKEN__';
  var SPEC = __SPEC__;
  var channel = window.ksuNative;
  var slice = Array.prototype.slice;
  function rpc(command, args) {
    var xhr = new XMLHttpRequest();
    try {
      xhr.open('GET', '/internal/rpc?t=' + TOKEN + '&c=' + encodeURIComponent(command) + '&a=' + encodeURIComponent(JSON.stringify(args)), false);
      xhr.send(null);
    } catch (e) {
      return undefined;
    }
    if (xhr.status !== 200) return undefined;
    var reply;
    try {
      reply = JSON.parse(xhr.responseText);
    } catch (e) {
      return undefined;
    }
    return reply && Object.prototype.hasOwnProperty.call(reply, 'r') ? reply.r : undefined;
  }
  function post(command, args) {
    if (channel) channel.postMessage(JSON.stringify({ c: command, a: args }));
  }
  function bind(target, spec, prefix, canPost) {
    var out = {};
    Object.keys(spec).forEach(function (name) {
      var posted = spec[name];
      out[name] = function () {
        var args = prefix.concat(slice.call(arguments));
        if (canPost && posted.indexOf(arguments.length) >= 0) {
          post(target + '.' + name, args);
          return undefined;
        }
        return rpc(target + '.' + name, args);
      };
    });
    return out;
  }
  var io = bind('io', SPEC.io, [], false);
  io.File = function (path) {
    var file = bind('io.File', SPEC.file, [String(path)], false);
    file.toString = function () { return String(path); };
    return file;
  };
  io.FileInputStream = function () { return bind('io.FileInputStream', SPEC.fileInputStream, [], false); };
  io.FileOutputStream = function () { return bind('io.FileOutputStream', SPEC.fileOutputStream, [], false); };
  io.RandomAccessFile = function () { return bind('io.RandomAccessFile', SPEC.randomAccessFile, [], false); };
  var pm = bind('pm', SPEC.pm, [], false);
  var ksu = bind('ksu', SPEC.ksu, [], true);
  ksu.io = function () { return io; };
  ksu.pm = function () { return pm; };
  window.ksu = ksu;
  window.ksu_download = bind('ksu_download', SPEC.download, [], true);
})();
""".trimStart()
}
