package net.nateshome.rootmanager.feature.engines

import java.io.File

/**
 * Releases that were installed and only take effect after the next reboot. The running engine or
 * framework still reports its old version until then, so without this record the card would offer
 * the same update again and the user would install it twice.
 *
 * A record belongs to one boot: [bootId] changes with every start of the device, so records
 * written before a reboot are ignored (and dropped) afterwards. With no readable boot id nothing
 * is recorded, which only means the update is offered again, as it was before this record existed.
 * Kept in [file] so a restart of the app does not forget it; a null [file] keeps it in memory.
 */
class PendingInstalls(
	private val file: File? = null,
	private val bootId: () -> String = { readBootId() }
) {
	private val lock = Any()

	/** The version of [id] that is installed and waiting for a reboot, or null. */
	fun versionFor(id: String): String? = synchronized(lock) {
		val now = bootId()
		if (now.isEmpty()) return null
		val all = read()
		val current = all.filterValues { it.boot == now }
		if (current.size != all.size) write(current)
		current[id]?.version
	}

	/** [id] was installed at [version]; it applies after the next reboot. */
	fun record(id: String, version: String) = synchronized(lock) {
		val now = bootId()
		if (now.isEmpty() || id.any { it.isWhitespace() } || version.any { it.isWhitespace() }) return@synchronized
		write(read().filterValues { it.boot == now } + (id to Entry(version, now)))
	}

	/** Forgets [id], when the pending install turned out not to apply. */
	fun clear(id: String) = synchronized(lock) {
		val all = read()
		if (id in all) write(all - id)
	}

	private data class Entry(val version: String, val boot: String)

	private var memory: Map<String, Entry> = emptyMap()

	private fun read(): Map<String, Entry> {
		val f = file ?: return memory
		if (!f.isFile) return emptyMap()
		return runCatching {
			f.readLines().mapNotNull { line ->
				val p = line.split('\t')
				if (p.size == 3) p[0] to Entry(p[1], p[2]) else null
			}.toMap()
		}.getOrDefault(emptyMap())
	}

	private fun write(all: Map<String, Entry>) {
		val f = file ?: run { memory = all; return }
		runCatching {
			val tmp = File(f.parentFile, f.name + ".tmp")
			tmp.writeText(all.entries.joinToString("") { (id, e) -> "$id\t${e.version}\t${e.boot}\n" })
			if (!tmp.renameTo(f)) tmp.delete()
		}
	}

	companion object {
		/** The kernel's id of this boot, or empty when it cannot be read. */
		fun readBootId(): String = runCatching { File("/proc/sys/kernel/random/boot_id").readText().trim() }.getOrDefault("")
	}
}
