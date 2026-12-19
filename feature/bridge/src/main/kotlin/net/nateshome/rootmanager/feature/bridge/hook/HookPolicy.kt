package net.nateshome.rootmanager.feature.bridge.hook

import net.nateshome.rootmanager.feature.bridge.BridgeConfig
import net.nateshome.rootmanager.feature.bridge.BridgeFiles
import net.nateshome.rootmanager.feature.bridge.DeviceSignature
import net.nateshome.rootmanager.feature.bridge.readyFileName
import net.nateshome.rootmanager.feature.bridge.syntheticSerial
import java.io.File
import java.io.FileOutputStream

/**
 * Every decision the system_server hooks make, apart from the hooks themselves. Reads the app's config and
 * the helper's "a listed device is plugged in" file, each cached for a moment (the hooks run on hot paths:
 * permission checks and process freezing). Never throws: an unreadable file means "do nothing".
 *
 * The files are in [dir] ([BridgeFiles.DIR] on the device); [clock] is milliseconds.
 */
class HookPolicy(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
	private val configFile = File(dir, "config")
	private val activeFile = File(dir, "active")
	private val eventsFile = File(dir, "events")

	private var config: BridgeConfig? = null
	private var configStamp = -1L
	private var configChecked = 0L
	private var attached = false
	private var attachedChecked = 0L
	private val logged = HashMap<String, Long>()

	/** The current config, or null when there is none (the bridge is then off). */
	@Synchronized
	fun config(): BridgeConfig? {
		val now = clock()
		if (now - configChecked < CACHE_MS && configStamp != -1L) return config
		configChecked = now
		val stamp = if (configFile.isFile) configFile.lastModified() xor (configFile.length() shl 40) else 0L
		if (stamp != configStamp) {
			configStamp = stamp
			config = runCatching { BridgeConfig.parse(configFile.readText()) }.getOrNull()?.takeIf { it.groups.isNotEmpty() }
		}
		return config
	}

	/** Why a device is listed (its config group), or null. Never throws. */
	fun kindOf(device: DeviceSignature): String? = runCatching { config()?.kindOf(device) }.getOrNull()

	/** True for a browser the user chose and a device the bridge lists: the pair that gets the permission and the serial. */
	fun serves(device: DeviceSignature, pkg: String?): Boolean =
		runCatching { config()?.let { it.serves(pkg) && it.lists(device) } == true }.getOrDefault(false)

	/** The serial a listed device without one is given, or null when it needs none or is not served. */
	fun serialFor(device: DeviceSignature, pkg: String?, reported: String?): String? =
		if (!reported.isNullOrEmpty() || !serves(device, pkg)) null else syntheticSerial(device.id)

	/** True while a listed device is plugged in (the helper's file is not empty). */
	@Synchronized
	fun deviceAttached(): Boolean {
		val now = clock()
		if (now - attachedChecked >= ATTACHED_CACHE_MS) {
			attachedChecked = now
			attached = runCatching { activeFile.isFile && activeFile.length() > 0 }.getOrDefault(false)
		}
		return attached
	}

	/** True while a served browser should be kept running: a listed device is plugged in. */
	fun keepAlive(pkg: String?): Boolean = pkg != null && deviceAttached() && runCatching { config()?.serves(pkg) == true }.getOrDefault(false)

	/** The browser packages the user chose; empty without a config. */
	fun browsers(): List<String> = runCatching { config()?.browsers }.getOrNull().orEmpty()

	/** Notes in the event log what a hook did, once per [what] and device per half minute. */
	fun record(device: DeviceSignature, what: String) {
		runCatching {
			val key = device.id.text + what
			val now = clock()
			synchronized(logged) {
				if (now - (logged[key] ?: 0L) < DEDUPE_MS) return
				logged[key] = now
			}
			val kind = kindOf(device).orEmpty()
			dir.mkdirs()
			FileOutputStream(eventsFile, true).use {
				it.write("${now / 1000}|hook|${device.id.text}|||$kind|$what\n".toByteArray())
			}
		}
	}

	/**
	 * Holds a listed device back until the helper says its serial drivers are off it (the `ready-BBB-DDD` file for
	 * the usbfs [address]), so a browser never gets it while cdc_acm still holds an interface. Returns the
	 * milliseconds waited, -1 when [limitMs] ran out, or null when there is nothing to wait for (no helper listening,
	 * an address of another form).
	 */
	fun awaitReady(address: String?, limitMs: Long = GATE_MS, pause: (Long) -> Unit = Thread::sleep): Long? {
		val name = readyFileName(address) ?: return null
		if (!File(dir, "listening").isFile) return null
		val ready = File(dir, name)
		val start = clock()
		while (true) {
			if (ready.exists()) return clock() - start
			if (clock() - start >= limitMs) return -1
			pause(GATE_STEP_MS)
		}
	}

	/** Tells the app which hook revision started, so it can say whether a restart is still needed. */
	fun markAlive() {
		runCatching {
			dir.mkdirs()
			File(dir, "alive").writeText(BridgeFiles.HOOK_REVISION.toString())
		}
	}

	private companion object {
		const val CACHE_MS = 2_000L
		const val ATTACHED_CACHE_MS = 1_000L
		const val DEDUPE_MS = 30_000L

		/** The longest a listed device is held back. A MediaTek preloader waits about 2.7 s for its handshake. */
		const val GATE_MS = 800L
		const val GATE_STEP_MS = 5L
	}
}
