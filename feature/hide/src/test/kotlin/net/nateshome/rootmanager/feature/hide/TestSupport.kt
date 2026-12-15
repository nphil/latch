package net.nateshome.rootmanager.feature.hide

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.shell.ShellResult
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.util.concurrent.TimeUnit

/** A real `sh` on the test machine: the scripts are tested as shell, against folders under a temp "data" dir. */
class LocalSh : RootShell {
	override suspend fun isRootAvailable() = true

	override suspend fun run(command: String): ShellResult {
		val p = ProcessBuilder("sh", "-c", command).redirectErrorStream(false).start()
		p.outputStream.close()
		val out = p.inputStream.bufferedReader().readText()
		val err = p.errorStream.bufferedReader().readText()
		val code = p.waitFor()
		return ShellResult(code, out.lines().dropLastWhile { it.isEmpty() }, err.lines().dropLastWhile { it.isEmpty() })
	}

	override fun stream(command: String): Flow<ShellEvent> = flow {
		val r = run(command)
		r.stdout.forEach { emit(ShellEvent.Line(it)) }
		emit(ShellEvent.Exit(r.exitCode))
	}
}

/**
 * [inner] with a meddler: the first [times] writes of HMA-OSS's settings find the file changed since
 * they were read, like HMA-OSS rewriting it. [hold] pauses a write until it is completed.
 */
class MeddlingShell(private val inner: RootShell, private val file: File, var times: Int = 0) : RootShell by inner {
	var writes = 0
	var hold: kotlinx.coroutines.CompletableDeferred<Unit>? = null

	override suspend fun run(command: String): ShellResult {
		if ("config.json.edit" in command) {
			hold?.await()
			writes++
			if (times > 0) { times--; file.appendText("\n") }
		}
		return inner.run(command)
	}
}

/** Builds the folders a device has under /data, inside [root]. */
class DeviceDir(val root: File) {
	fun module(id: String, version: String, vararg flags: String, pending: String? = null) {
		val dir = File(root, "adb/modules/$id").apply { mkdirs() }
		File(dir, "module.prop").writeText("id=$id\nname=$id\nversion=$version\nversionCode=1\n")
		flags.forEach { File(dir, it).writeText("") }
		pending?.let {
			val up = File(root, "adb/modules_update/$id").apply { mkdirs() }
			File(up, "module.prop").writeText("id=$id\nversion=$it\nversionCode=2\n")
		}
	}

	/** Only a pending install, no module folder yet. */
	fun pendingOnly(id: String, version: String) {
		val up = File(root, "adb/modules_update/$id").apply { mkdirs() }
		File(up, "module.prop").writeText("id=$id\nversion=$version\nversionCode=2\n")
	}

	fun hma(config: String?, workMode: Int?, name: String = "hide_my_applist_abc123def456ghi7"): File {
		val dir = File(root, "misc/$name").apply { mkdirs() }
		config?.let { File(dir, "config.json").writeText(it) }
		workMode?.let { File(dir, "status.json").writeText("""{"workMode":$it,"managerUid":10200}""") }
		return dir
	}
}

fun resourceText(name: String): String =
	DeviceDir::class.java.classLoader!!.getResourceAsStream(name)!!.use { it.readBytes().decodeToString() }

/** An OkHttp client that answers from [handler] without any network. */
fun fakeClient(handler: (Request) -> Response): OkHttpClient =
	OkHttpClient.Builder().addInterceptor(Interceptor { handler(it.request()) }).callTimeout(5, TimeUnit.SECONDS).build()

fun Request.answer(code: Int, body: String = "", vararg headers: Pair<String, String>): Response =
	Response.Builder().request(this).protocol(Protocol.HTTP_1_1).code(code).message("x")
		.body(body.toResponseBody("application/json".toMediaType()))
		.apply { headers.forEach { (k, v) -> header(k, v) } }.build()

fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }
