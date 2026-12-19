package net.nateshome.rootmanager.feature.bridge

import net.nateshome.rootmanager.core.shell.Quote

/** The root commands the screen runs, and the reading of what they print. */
object BridgeCommands {
	private const val HELPER = "/data/adb/modules/rootmanager_helper"

	/** Writes [text] to [path] in the bridge folder, as a file the system process can read (the folder is its own). */
	fun write(path: String, text: String): String {
		val dir = BridgeFiles.DIR
		val tmp = "$path.tmp"
		return "mkdir -p ${Quote.path(dir)} && chown 1000:1000 ${Quote.path(dir)} && chmod 755 ${Quote.path(dir)} && " +
			"printf %s ${Quote.arg(text)} > ${Quote.path(tmp)} && chown 1000:1000 ${Quote.path(tmp)} && chmod 644 ${Quote.path(tmp)} && " +
			"mv -f ${Quote.path(tmp)} ${Quote.path(path)} && " +
			"touch ${Quote.path(BridgeFiles.EVENTS)} && chown 1000:1000 ${Quote.path(BridgeFiles.EVENTS)} && chmod 666 ${Quote.path(BridgeFiles.EVENTS)}; " +
			"restorecon -R ${Quote.path(dir)} > /dev/null 2>&1; true"
	}

	/** One read of everything the screen shows, in sections that start with `@@name`. */
	val read: String = listOf(
		"echo @@helper", "grep -s '^versionCode=' $HELPER/module.prop", "[ -e $HELPER/disable ] && echo disabled",
		"echo @@alive", "cat ${Quote.path(BridgeFiles.ALIVE)} 2>/dev/null; echo",
		"echo @@hooks", "cat ${Quote.path(BridgeFiles.HOOKS)} 2>/dev/null",
		"echo @@config", "cat ${Quote.path(BridgeFiles.CONFIG)} 2>/dev/null",
		"echo @@active", "cat ${Quote.path(BridgeFiles.ACTIVE)} 2>/dev/null",
		"echo @@events", "tail -n 200 ${Quote.path(BridgeFiles.EVENTS)} 2>/dev/null"
	).joinToString("; ") + "; true"

	/** What one [read] printed. */
	data class Reading(val helper: HelperCheck, val alive: Int?, val hooks: List<HookStatus>, val config: String, val attached: Int, val events: List<BridgeEvent>)

	fun parse(lines: List<String>): Reading {
		val sections = HashMap<String, MutableList<String>>()
		var current: MutableList<String>? = null
		for (line in lines) {
			if (line.startsWith("@@")) current = sections.getOrPut(line.removePrefix("@@")) { mutableListOf() } else current?.add(line)
		}
		val helperLines = sections["helper"].orEmpty()
		val code = helperLines.firstOrNull { it.startsWith("versionCode=") }?.substringAfter('=')?.trim()?.toIntOrNull()
		val helper = when {
			code == null || "disabled" in helperLines -> HelperCheck.MISSING
			code < BridgeFiles.HELPER_VERSION_CODE -> HelperCheck.OUTDATED
			else -> HelperCheck.READY
		}
		return Reading(
			helper,
			sections["alive"].orEmpty().firstOrNull { it.isNotBlank() }?.trim()?.toIntOrNull(),
			HookStatus.parseAll(sections["hooks"].orEmpty().joinToString("\n")),
			sections["config"].orEmpty().joinToString("\n"),
			sections["active"].orEmpty().count { it.isNotBlank() },
			BridgeEvent.parseAll(sections["events"].orEmpty().joinToString("\n"))
		)
	}
}
