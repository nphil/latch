package net.nateshome.rootmanager.feature.bridge.hook

import net.nateshome.rootmanager.feature.bridge.BridgeFiles
import net.nateshome.rootmanager.feature.bridge.HookState
import net.nateshome.rootmanager.feature.bridge.HookStatus
import java.io.File

/**
 * What the module tells the app about its hooks: one line per hook in `hooks` (see [HookStatus]). Written when the
 * hooks are installed, and rewritten (at most every few seconds) when one starts or stops failing while running.
 * Never throws: a file that cannot be written only means the screen says less.
 */
class HookReport(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
	private val file = File(dir, File(BridgeFiles.HOOKS).name)
	private val installed = LinkedHashMap<String, HookStatus>()

	/** Hooker key (`id/method`) to the last failure it threw. */
	private val failing = HashMap<String, String>()
	private val disabled = HashMap<String, String>()
	private var lastWrite = 0L

	@Synchronized
	fun installed(status: HookStatus) {
		installed[status.id] = status
		write(force = true)
	}

	/** A hooker threw. [off] is true when it has been switched off for good. */
	@Synchronized
	fun failed(key: String, t: Throwable, off: Boolean) {
		val text = describe(t)
		val was = failing.put(key, text)
		if (off) disabled[key] = text
		write(force = was == null || off)
	}

	/** A hooker that had failed worked again. */
	@Synchronized
	fun recovered(key: String) {
		if (failing.remove(key) != null) write(force = false)
	}

	/** The hooks as the app should see them now. */
	@Synchronized
	fun current(): List<HookStatus> = installed.values.map { s ->
		if (s.state != HookState.ON) return@map s
		val prefix = s.id + "/"
		val off = disabled.entries.firstOrNull { it.key.startsWith(prefix) }
		val bad = failing.entries.firstOrNull { it.key.startsWith(prefix) }
		when {
			off != null -> s.copy(state = HookState.DISABLED, detail = off.value)
			bad != null -> s.copy(state = HookState.FAILING, detail = bad.value)
			else -> s
		}
	}

	private fun write(force: Boolean) {
		val now = clock()
		if (!force && now - lastWrite < MIN_GAP_MS) return
		lastWrite = now
		runCatching {
			dir.mkdirs()
			val tmp = File(dir, file.name + ".tmp")
			tmp.writeText(current().joinToString("") { it.render() + "\n" })
			if (!tmp.renameTo(file)) file.writeText(tmp.readText())
		}
	}

	companion object {
		private const val MIN_GAP_MS = 5_000L

		/** "IllegalStateException: text", short enough for one line. */
		fun describe(t: Throwable): String = t.javaClass.simpleName.ifEmpty { "Error" } + (t.message?.takeIf { it.isNotBlank() }?.let { ": " + it.trim().take(60) } ?: "")
	}
}
