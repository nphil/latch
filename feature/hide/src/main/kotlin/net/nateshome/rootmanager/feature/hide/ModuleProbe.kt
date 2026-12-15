package net.nateshome.rootmanager.feature.hide

import net.nateshome.rootmanager.core.parse.ModuleProp
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell

/** Where a hiding module stands. */
enum class ModuleStatus { NOT_INSTALLED, INSTALLED, NEEDS_REBOOT, ACTIVE, PROBLEM }

/** What the device says about one hiding module. [version] counts a pending install as installed. */
data class HideModuleState(
	val entry: HideModuleEntry,
	/** The module folder it lives under, or null when not installed. */
	val moduleId: String?,
	val version: String,
	val status: ModuleStatus,
	val disabled: Boolean = false,
	val note: String? = null
) {
	val installed: Boolean get() = status != ModuleStatus.NOT_INSTALLED
}

/** HMA-OSS's own data folder, found by its random name. [hasConfig]: its manager has saved settings (config.json exists). */
data class HmaData(val dir: String, val workMode: Int?, val hasConfig: Boolean)

data class Probe(val modules: List<HideModuleState>, val hma: HmaData?)

/**
 * Reads module folders and HMA-OSS's status file with one root command. Everything it reads is
 * plain files; nothing is changed. [dataRoot] is `/data` on a device.
 */
class ModuleProbe(private val shell: RootShell, private val dataRoot: String = "/data") {
	suspend fun probe(catalog: HideCatalog): Probe {
		val r = shell.run(command(catalog))
		return parse(catalog, r.stdout)
	}

	internal fun command(catalog: HideCatalog): String {
		val ids = catalog.modules.flatMap { it.moduleIds }.distinct().joinToString(" ") { Quote.moduleId(it) }
		return Scripts.load("probe.sh", "BASE" to Quote.path(dataRoot), "IDS" to ids)
	}

	private class Raw(val id: String) {
		var present = false
		var disabled = false
		var remove = false
		var pending = false
		val prop = StringBuilder()
		val pprop = StringBuilder()
	}

	internal fun parse(catalog: HideCatalog, lines: List<String>): Probe {
		val raws = LinkedHashMap<String, Raw>()
		var cur: Raw? = null
		val hmaDirs = mutableListOf<String>()
		val hmaStatus = StringBuilder()
		var hmaConfig = false
		for (line in lines) {
			when {
				line.startsWith("@") -> cur = Raw(line.substring(1)).also { raws[it.id] = it }
				line.startsWith("hma:") -> hmaDirs += line.removePrefix("hma:")
				line.startsWith("hmaconfig:") -> hmaConfig = line.removePrefix("hmaconfig:") == "yes"
				line.startsWith("hmastatus:") -> hmaStatus.append(line.removePrefix("hmastatus:")).append('\n')
				cur == null -> {}
				line == "present" -> cur.present = true
				line == "disabled" -> cur.disabled = true
				line == "remove" -> cur.remove = true
				line == "pending" -> cur.pending = true
				line.startsWith("prop:") -> cur.prop.append(line.removePrefix("prop:")).append('\n')
				line.startsWith("pprop:") -> cur.pprop.append(line.removePrefix("pprop:")).append('\n')
			}
		}
		// One folder means one config; several would leave the right one unclear, so none is trusted.
		val hma = hmaDirs.singleOrNull()?.takeIf { HmaStore.isHmaDir(it, dataRoot) }
			?.let { HmaData(it, workMode(hmaStatus.toString()), hmaConfig) }
		val states = catalog.modules.map { entry ->
			val raw = entry.moduleIds.mapNotNull { raws[it] }.firstOrNull { it.present || it.pending }
			if (raw == null) HideModuleState(entry, null, "", ModuleStatus.NOT_INSTALLED) else state(entry, raw, hma)
		}
		return Probe(states, hma)
	}

	private fun state(entry: HideModuleEntry, raw: Raw, hma: HmaData?): HideModuleState {
		val installed = ModuleProp.parse(raw.prop.toString())["version"].orEmpty()
		val pending = ModuleProp.parse(raw.pprop.toString())["version"].orEmpty()
		// A module waiting in modules_update is installed as far as updates go: it applies on the next boot.
		val version = if (raw.pending && pending.isNotEmpty()) pending else installed
		fun s(status: ModuleStatus, note: String? = null) = HideModuleState(entry, raw.id, version, status, raw.disabled, note)
		return when {
			raw.pending || raw.remove -> s(ModuleStatus.NEEDS_REBOOT)
			raw.disabled -> s(ModuleStatus.INSTALLED)
			entry.key == HideCatalog.HMA -> when (hma?.workMode) {
				1 -> s(ModuleStatus.ACTIVE)
				2 -> s(ModuleStatus.PROBLEM, "Loaded without its hooks")
				4 -> s(ModuleStatus.PROBLEM, "Crashed while loading")
				// Installed in an earlier boot, but its service has not written a status: not a reboot case.
				else -> s(ModuleStatus.INSTALLED, "Status not reported yet")
			}
			else -> s(ModuleStatus.ACTIVE)
		}
	}

	private fun workMode(text: String): Int? = Regex(""""workMode"\s*:\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
}
