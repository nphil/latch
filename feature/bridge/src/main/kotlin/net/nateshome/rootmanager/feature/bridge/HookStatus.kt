package net.nateshome.rootmanager.feature.bridge

import kotlinx.serialization.Serializable

/** How one system hook stands, as the module reports it in `/data/system/hwbridge/hooks`. */
@Serializable
enum class HookState(val word: String) {
	/** Installed and working. */
	ON("on"),

	/** The class or method it needs is not in this firmware. */
	MISSING("missing"),

	/** Installing it failed. */
	ERROR("error"),

	/** Installed, but it threw while running; the system carries on with stock behaviour for that call. */
	FAILING("failing"),

	/** Switched off by the module after repeated failures; stock behaviour from then on. */
	DISABLED("disabled")
}

/**
 * One line of `hooks`: `id|state|count|detail`. [id] is one of [HookIds]; [count] is how many methods are hooked;
 * [detail] is plain text (what was not found, or the error). Written by the module, read by the screen.
 */
@Serializable
data class HookStatus(val id: String, val state: HookState, val count: Int = 0, val detail: String = "") {
	fun render(): String = "$id|${state.word}|$count|${detail.replace('|', '/').replace('\n', ' ').take(MAX_DETAIL)}"

	/** True when the hook does its job. */
	val healthy: Boolean get() = state == HookState.ON

	/** What the screen says is wrong, in plain words; null when [healthy]. */
	val problem: String?
		get() = when (state) {
			HookState.ON -> null
			HookState.MISSING -> "not supported on this firmware"
			HookState.ERROR -> "could not start" + detailSuffix()
			HookState.FAILING -> "keeps failing" + detailSuffix() + ", stock Android is used"
			HookState.DISABLED -> "stopped after repeated failures, stock Android is used"
		}

	private fun detailSuffix() = if (detail.isEmpty()) "" else " ($detail)"

	companion object {
		private const val MAX_DETAIL = 120

		fun parse(line: String): HookStatus? {
			val f = line.trim().split('|')
			if (f.size < 3) return null
			val state = HookState.entries.firstOrNull { it.word == f[1] } ?: return null
			return HookStatus(f[0].ifEmpty { return null }, state, f[2].toIntOrNull() ?: return null, f.drop(3).joinToString("|"))
		}

		fun parseAll(text: String): List<HookStatus> = text.lineSequence().mapNotNull { parse(it) }.toList()
	}
}

/** The hooks the module installs. */
object HookIds {
	const val PERMISSION = "permission"
	const val SERIAL = "serial"
	const val PICKER = "picker"
	const val FREEZER = "freezer"
	const val GREEZE = "greeze"
	const val KILL = "kill"
	const val ATTACH = "attach"

	/** Without these two a browser cannot use a flashing device, so the bridge is not "ready". */
	val CORE = listOf(PERMISSION, SERIAL)

	fun label(id: String): String = when (id) {
		PERMISSION -> "Permission without the dialog"
		SERIAL -> "Serial number"
		PICKER -> "Skip Open with"
		FREEZER -> "Keep awake (Android)"
		GREEZE -> "Keep awake (Xiaomi)"
		KILL -> "Keep from being closed"
		ATTACH -> "Free the port before Chrome sees it"
		else -> id
	}
}
