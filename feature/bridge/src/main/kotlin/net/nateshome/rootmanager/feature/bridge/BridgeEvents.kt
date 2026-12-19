package net.nateshome.rootmanager.feature.bridge

import kotlinx.serialization.Serializable

/**
 * One line of `/data/system/hwbridge/events`, written by the helper script and by the hooks:
 * `time|event|vid:pid|classes|product|kind|actions` (time in epoch seconds; `classes` like `ff/42/03,02/02/01`;
 * `actions` comma-separated tags). Fields a writer does not know stay empty.
 */
@Serializable
data class BridgeEvent(
	val time: Long,
	/** `attach`, `detach` or `hook`. */
	val type: String,
	val id: UsbId,
	val ifaces: List<IfaceClass> = emptyList(),
	val product: String = "",
	/** The config group that listed the device when it happened; null when it was not listed. */
	val kind: String? = null,
	val actions: List<String> = emptyList()
) {
	companion object {
		fun parse(line: String): BridgeEvent? {
			val f = line.trim().split('|')
			if (f.size < 3) return null
			val time = f[0].toLongOrNull() ?: return null
			val type = f[1].takeIf { it == "attach" || it == "detach" || it == "hook" } ?: return null
			val id = UsbId.parse(f[2]) ?: return null
			fun at(i: Int) = f.getOrNull(i).orEmpty()
			return BridgeEvent(
				time, type, id,
				at(3).split(',').mapNotNull { IfaceClass.parse(it) },
				at(4), at(5).ifEmpty { null },
				at(6).split(',').map { it.trim() }.filter { it.isNotEmpty() }
			)
		}

		fun parseAll(text: String): List<BridgeEvent> = text.lineSequence().mapNotNull { parse(it) }.toList()
	}
}

/** What the bridge did for a device, in words. Tags the screen does not know are not shown. */
fun actionLabel(tag: String): String? = when {
	tag == "grant" || tag.startsWith("grant:") -> "Chrome allowed"
	tag == "serial" -> "Serial number added"
	tag == "picker" -> "Open-with skipped"
	tag.startsWith("unbind:") -> "Freed from ${tag.removePrefix("unbind:").substringBefore('@')}"
	tag.startsWith("unbind-failed:") -> tag.removePrefix("unbind-failed:").let {
		"Not freed from ${it.substringBefore('@')}: ${it.substringAfter(':', "error")}"
	}
	tag.startsWith("driver:") -> "Held by ${tag.removePrefix("driver:").substringBefore('@')}"
	tag.startsWith("gate:") -> "Held back ${tag.removePrefix("gate:")} ms until freed"
	tag == "gate-timeout" -> "Shown before it was freed"
	tag == "power" -> "Autosuspend off"
	tag == "keepalive" -> "Chrome and screen kept awake"
	else -> null
}

/** One row of "Recently plugged in": a device, what it was, and what the bridge did. */
data class RecentDevice(
	val id: UsbId,
	val name: String,
	/** The device type's label, "Added by you", or null when the bridge does not list it. */
	val kindLabel: String?,
	val time: Long,
	val attached: Boolean,
	val did: List<String>,
	val leftAlone: Boolean,
	val custom: Boolean
) {
	val listed: Boolean get() = kindLabel != null
}

/** The devices seen lately, newest first, one row per vendor and product id. */
fun recentDevices(events: List<BridgeEvent>, config: BridgeConfig?, limit: Int = 8): List<RecentDevice> {
	val byId = events.groupBy { it.id }
	return byId.mapNotNull { (id, list) ->
		val sorted = list.sortedBy { it.time }
		val lastAttach = sorted.lastOrNull { it.type == "attach" } ?: return@mapNotNull null
		val lastState = sorted.last { it.type == "attach" || it.type == "detach" }
		val mine = sorted.filter { it.type != "detach" && it.time >= lastAttach.time - HOOK_LEAD }
		val ifaces = lastAttach.ifaces
		val kind = config?.kindOf(DeviceSignature(id, ifaces))
		RecentDevice(
			id = id,
			name = sorted.lastOrNull { it.type == "attach" && it.product.isNotEmpty() }?.product ?: "Unknown device",
			kindLabel = kind?.let { if (it == CUSTOM_KIND) "Added by you" else DeviceKind.of(it)?.label },
			time = lastAttach.time,
			attached = lastState.type == "attach",
			did = mine.flatMap { it.actions }.mapNotNull { actionLabel(it) }.distinct(),
			leftAlone = isLeftAlone(ifaces),
			custom = kind == CUSTOM_KIND
		)
	}.sortedByDescending { it.time }.take(limit)
}

/** The hooks can see a device a moment before the script does. */
private const val HOOK_LEAD = 10L
