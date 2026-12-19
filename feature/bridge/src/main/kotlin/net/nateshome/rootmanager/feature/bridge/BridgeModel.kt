package net.nateshome.rootmanager.feature.bridge

import kotlinx.serialization.Serializable

/**
 * The Hardware bridge's one shared vocabulary: which USB devices count as "flashing hardware", how a device is
 * matched, and the plain-text config the root helper and the system_server hooks both read. The app writes the
 * config from [BridgeSettings]; nothing else decides what is listed, so the three parts cannot disagree.
 */

/** Vendor and product id of a USB device. */
@Serializable
data class UsbId(val vid: Int, val pid: Int) {
	/** `0e8d:0003`, the form used in the config, the event log and the screen. */
	val text: String get() = "%04x:%04x".format(vid, pid)

	companion object {
		fun parse(text: String): UsbId? {
			val p = text.trim().lowercase().split(':')
			if (p.size != 2) return null
			val vid = p[0].takeIf { it.length == 4 }?.toIntOrNull(16) ?: return null
			val pid = p[1].takeIf { it.length == 4 }?.toIntOrNull(16) ?: return null
			return UsbId(vid, pid)
		}
	}
}

/** Class, subclass and protocol of one USB interface. */
@Serializable
data class IfaceClass(val cls: Int, val sub: Int, val proto: Int) {
	val text: String get() = "%02x/%02x/%02x".format(cls, sub, proto)

	companion object {
		fun parse(text: String): IfaceClass? {
			val p = text.trim().lowercase().split('/')
			if (p.size != 3) return null
			val v = p.map { it.takeIf { s -> s.length == 2 }?.toIntOrNull(16) ?: return null }
			return IfaceClass(v[0], v[1], v[2])
		}
	}
}

/** What the system knows about a plugged-in device when it decides. */
data class DeviceSignature(val id: UsbId, val ifaces: List<IfaceClass> = emptyList())

/** One device type with its own switch. [patterns] are matched by [matchesPattern]. */
enum class DeviceKind(val id: String, val label: String, val inSentence: String, val hint: String, val patterns: List<String>) {
	MEDIATEK("mediatek", "MediaTek", "MediaTek", "BootROM, Preloader and ADB modes", listOf("0e8d:0003", "0e8d:2000", "0e8d:2001", "0e8d:201c", "0e8d:3000")),
	EDL("edl", "Qualcomm EDL", "Qualcomm EDL", "Emergency download mode, 9008", listOf("05c6:9008")),
	ESP("esp", "ESP32", "ESP32", "Espressif boards and chips", listOf("303a:*")),
	// Rockchip's own vendor id, but only its rockusb interface: the same vendor id also carries ADB (ff/42/01) and
	// fastboot (ff/42/03), which stay untouched.
	ROCKCHIP("rockchip", "Rockchip", "Rockchip", "MaskROM and Loader modes", listOf("2207:*:ff/06/05")),
	SERIAL(
		"serial", "Serial adapters", "serial adapters", "FTDI, CP210x, CH340 and Prolific",
		listOf("0403:*", "10c4:ea60", "10c4:ea70", "10c4:ea71", "1a86:7522", "1a86:7523", "1a86:55d4", "1a86:5523", "067b:2303", "067b:23a3")
	);

	companion object {
		fun of(id: String): DeviceKind? = entries.firstOrNull { it.id == id }
	}
}

/** The name the config uses for the devices a user added by hand. */
const val CUSTOM_KIND = "custom"

/**
 * `vvvv:pppp`, `vvvv:*` (any product of a vendor), `class:cc/ss/pp` (any device with such an interface), or
 * either of the first two followed by `:cc/ss/pp` (that device or vendor, and only with such an interface).
 * Same rule in Kotlin, in the hooks and in the helper script.
 */
fun matchesPattern(pattern: String, device: DeviceSignature): Boolean {
	val p = pattern.trim().lowercase()
	if (p.startsWith("class:")) {
		val want = IfaceClass.parse(p.removePrefix("class:")) ?: return false
		return device.ifaces.any { it == want }
	}
	val parts = p.split(':')
	if (parts.size != 2 && parts.size != 3) return false
	val vid = parts[0].takeIf { it.length == 4 }?.toIntOrNull(16) ?: return false
	if (vid != device.id.vid) return false
	if (parts[1] != "*" && (parts[1].length != 4 || parts[1].toIntOrNull(16) != device.id.pid)) return false
	if (parts.size == 2) return true
	val want = IfaceClass.parse(parts[2]) ?: return false
	return device.ifaces.any { it == want }
}

/** A device the user added from "Recently plugged in". [name] is what it called itself then. */
@Serializable
data class CustomDevice(val id: UsbId, val name: String = "")

/** What the user chose: device types, devices added by hand, and which browsers may use the hardware. */
@Serializable
data class BridgeSettings(
	val types: Set<DeviceKind> = DeviceKind.entries.toSet(),
	val custom: List<CustomDevice> = emptyList(),
	val browsers: Set<String> = setOf(DEFAULT_BROWSER),
	/** Device types this settings file has already offered. A file saved before a type existed lacks it. */
	val offered: Set<DeviceKind> = FIRST_KINDS
) {
	/** Turns on device types added since these settings were saved; a type the user turned off stays off. */
	fun withNewKinds(): BridgeSettings {
		val added = DeviceKind.entries - offered
		return if (added.isEmpty()) this else copy(types = types + added, offered = DeviceKind.entries.toSet())
	}

	companion object {
		const val DEFAULT_BROWSER = "com.android.chrome"

		/** The types of the first release, before [offered] was saved. Never add to this set. */
		private val FIRST_KINDS = setOf(DeviceKind.MEDIATEK, DeviceKind.EDL, DeviceKind.ESP, DeviceKind.SERIAL)
	}
}

/** One browser the bridge may serve: its package and the name shown. */
data class Browser(val packageName: String, val label: String)

/** Chromium browsers that offer WebUSB, in the order the screen shows them. Only installed ones are listed. */
val KNOWN_BROWSERS = listOf(
	Browser("com.android.chrome", "Chrome"),
	Browser("com.chrome.beta", "Chrome Beta"),
	Browser("com.chrome.dev", "Chrome Dev"),
	Browser("com.chrome.canary", "Chrome Canary"),
	Browser("org.chromium.chrome", "Chromium"),
	Browser("com.microsoft.emmx", "Edge"),
	Browser("com.brave.browser", "Brave"),
	Browser("com.vivaldi.browser", "Vivaldi"),
	Browser("com.opera.browser", "Opera")
)

/**
 * The plain-text config both the helper script and the hooks read (`/data/system/hwbridge/config`), one
 * `name=value` line per entry:
 * ```
 * browsers=com.android.chrome,com.chrome.beta
 * mediatek=0e8d:0003,0e8d:2000
 * custom=1234:abcd
 * ```
 * Only turned-on device types get a line. A missing file means the bridge does nothing.
 */
data class BridgeConfig(val browsers: List<String>, val groups: Map<String, List<String>>) {
	/** The name of the first group that lists [device], or null when it is not flashing hardware. */
	fun kindOf(device: DeviceSignature): String? =
		groups.entries.firstOrNull { (_, patterns) -> patterns.any { matchesPattern(it, device) } }?.key

	fun lists(device: DeviceSignature): Boolean = kindOf(device) != null

	fun serves(pkg: String?): Boolean = pkg != null && pkg in browsers

	fun render(): String = buildString {
		append("# Written by the app (Hardware bridge). Do not edit.\n")
		append("browsers=").append(browsers.joinToString(",")).append('\n')
		for ((name, patterns) in groups) append(name).append('=').append(patterns.joinToString(",")).append('\n')
	}

	companion object {
		private val RESERVED = setOf("browsers")

		fun of(settings: BridgeSettings): BridgeConfig = BridgeConfig(
			browsers = settings.browsers.sorted(),
			groups = buildMap {
				for (k in DeviceKind.entries) if (k in settings.types) put(k.id, k.patterns)
				if (settings.custom.isNotEmpty()) put(CUSTOM_KIND, settings.custom.map { it.id.text })
			}
		)

		fun parse(text: String): BridgeConfig {
			val browsers = mutableListOf<String>()
			val groups = linkedMapOf<String, List<String>>()
			for (raw in text.lineSequence()) {
				val line = raw.trim()
				if (line.isEmpty() || line.startsWith('#')) continue
				val eq = line.indexOf('=')
				if (eq <= 0) continue
				val key = line.substring(0, eq).trim()
				val values = line.substring(eq + 1).split(',').map { it.trim() }.filter { it.isNotEmpty() }
				if (key == "browsers") browsers += values else if (key !in RESERVED && values.isNotEmpty()) groups[key] = values
			}
			return BridgeConfig(browsers, groups)
		}
	}
}

/**
 * The serial number a listed device without one is given: the same for every device of that vendor and
 * product id. Chrome only remembers a permission for a device that has a serial; a device without one asks
 * again on every plug-in. A shared serial means one remembered permission per kind of hardware (two identical
 * boards look like one device to a page, which is what flashing tools expect anyway).
 */
fun syntheticSerial(id: UsbId): String = "BRIDGE-%04X-%04X".format(id.vid, id.pid)

/**
 * Interfaces the bridge never touches (the screen says "Left alone" instead of offering Add): keyboards and mice,
 * storage, audio, video, printers, hubs, wireless, and network adapters (CDC network control and its data interface).
 */
fun isLeftAlone(ifaces: List<IfaceClass>): Boolean {
	if (ifaces.isEmpty()) return false
	val network = ifaces.any { it.cls == 0x02 && it.sub in NETWORK_SUBCLASSES }
	return ifaces.all { it.cls in LEFT_ALONE || (it.cls == 0x02 && it.sub in NETWORK_SUBCLASSES) || (it.cls == 0x0a && network) }
}

private val LEFT_ALONE = setOf(0x01, 0x03, 0x06, 0x07, 0x08, 0x09, 0x0e, 0xe0)
private val NETWORK_SUBCLASSES = setOf(0x06, 0x0d, 0x0e)

/** Where the bridge keeps its files. The hooks run inside system_server, which reads and writes here. */
object BridgeFiles {
	const val DIR = "/data/system/hwbridge"
	const val CONFIG = "$DIR/config"

	/** One `vid:pid` per listed device that is plugged in now. Missing or empty: nothing is. */
	const val ACTIVE = "$DIR/active"
	const val EVENTS = "$DIR/events"

	/** The hooks write their revision here when system_server starts, so the app can tell they loaded. */
	const val ALIVE = "$DIR/alive"

	/** One line per hook (`id|state|count|detail`), written next to [ALIVE]: what was installed and what was not. */
	const val HOOKS = "$DIR/hooks"

	/** Bump when the hooks change, so the app can say "restart to load the update". */
	const val HOOK_REVISION = 4

	/** Helper module version code that carries `bridge.sh`. */
	const val HELPER_VERSION_CODE = 8
}
