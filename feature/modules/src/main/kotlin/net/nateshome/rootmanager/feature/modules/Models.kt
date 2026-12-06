package net.nateshome.rootmanager.feature.modules

import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.XModule
import java.io.File

enum class ModuleKind { ROOT, XPOSED }

/** One row of the shared list: a root module or an Xposed module. */
data class ModuleItem(
	/** Unique across both kinds (`root:id`, `xposed:package`). */
	val key: String,
	/** Module id (root) or package name (Xposed). */
	val id: String,
	val kind: ModuleKind,
	val name: String,
	val version: String = "",
	val author: String = "",
	val description: String = "",
	val enabled: Boolean = true,
	val pendingRemove: Boolean = false,
	val pendingUpdate: Boolean = false,
	val hasAction: Boolean = false,
	val hasWebUi: Boolean = false,
	val update: Update? = null,
	/** Apps an Xposed module hooks; null when unknown. */
	val scopeCount: Int? = null,
) {
	/** The change only takes effect after a reboot. */
	val needsReboot: Boolean get() = pendingRemove || pendingUpdate
}

/** How the list is ordered. GROUPED keeps root modules above Xposed ones. */
enum class ModuleSort(val label: String) { GROUPED("Type"), NAME("Name") }

enum class ModuleFilter(val label: String) {
	ALL("All"),
	ROOT("Root"),
	XPOSED("Xposed"),
	UPDATES("Updates"),
	DISABLED("Disabled");

	fun matches(item: ModuleItem): Boolean = when (this) {
		ALL -> true
		ROOT -> item.kind == ModuleKind.ROOT
		XPOSED -> item.kind == ModuleKind.XPOSED
		UPDATES -> item.update != null
		DISABLED -> !item.enabled
	}
}

/**
 * Builds the combined list: root modules first, then Xposed modules, each by name.
 * [updates] is keyed by root module id. [appLabel] gives an Xposed module's app name, if known.
 */
fun moduleItems(
	root: List<Module>,
	xposed: List<XModule>,
	updates: Map<String, Update> = emptyMap(),
	appLabel: (String) -> String? = { null },
	scopeCounts: Map<String, Int> = emptyMap(),
): List<ModuleItem> {
	val rootItems = root.map {
		ModuleItem(
			key = "root:${it.id}", id = it.id, kind = ModuleKind.ROOT, name = it.name, version = it.version,
			author = it.author, description = it.description, enabled = it.enabled,
			pendingRemove = it.pendingRemove, pendingUpdate = it.pendingUpdate,
			hasAction = it.hasAction, hasWebUi = it.hasWebUi, update = updates[it.id],
		)
	}.sortedBy { it.name.lowercase() }
	val xItems = xposed.map {
		val label = appLabel(it.packageName)
		ModuleItem(
			key = "xposed:${it.packageName}", id = it.packageName, kind = ModuleKind.XPOSED,
			name = label ?: it.packageName, description = if (label != null) it.packageName else "",
			enabled = it.enabled, scopeCount = scopeCounts[it.packageName],
		)
	}.sortedBy { it.name.lowercase() }
	return rootItems + xItems
}

/** What the list and detail show. Controls the app cannot honour are false here, so the UI hides them. */
data class ModulesState(
	val items: List<ModuleItem>,
	val filter: ModuleFilter = ModuleFilter.ALL,
	val capabilities: Set<Capability> = Capability.entries.toSet(),
	val frameworkCapabilities: Set<FrameworkCapability> = FrameworkCapability.entries.toSet(),
	/** An Xposed framework is present. */
	val hasFramework: Boolean = false,
	/** Something changed that only applies after a reboot. */
	val rebootPending: Boolean = false,
	/** A zip source for updates is wired, so the Update button can work. */
	val canUpdate: Boolean = false,
	val canOpenWebUi: Boolean = false,
	val canOpenScope: Boolean = false,
	val canBrowse: Boolean = false,
	/** One short failure to show once. */
	val message: String? = null,
	val sort: ModuleSort = ModuleSort.GROUPED,
	val reverse: Boolean = false,
	/** Modules with an update come first. */
	val pinUpdates: Boolean = false,
	/** Enabled modules come first. */
	val pinEnabled: Boolean = false,
	/** Keys of the modules picked for a bulk change; empty means not selecting. */
	val selection: Set<String> = emptySet(),
) {
	val visible: List<ModuleItem> = run {
		val byName = compareBy<ModuleItem> { it.name.lowercase() }
		val base = if (sort == ModuleSort.GROUPED) compareBy<ModuleItem> { it.kind.ordinal }.then(byName) else byName
		val order = if (reverse) base.reversed() else base
		val pins = compareBy<ModuleItem>({ if (pinUpdates && it.update != null) 0 else 1 }, { if (pinEnabled && it.enabled) 0 else 1 })
		items.filter(filter::matches).sortedWith(pins.then(order))
	}
	val selecting: Boolean get() = selection.isNotEmpty()

	fun count(f: ModuleFilter): Int = items.count(f::matches)
	val canInstall: Boolean get() = Capability.MODULE_INSTALL in capabilities
	val canRunAction: Boolean get() = Capability.MODULE_ACTION in capabilities
	val canScope: Boolean get() = hasFramework && FrameworkCapability.SCOPE in frameworkCapabilities && canOpenScope
}

enum class JobKind { INSTALL, ACTION }

sealed interface JobPhase {
	data object Queued : JobPhase
	data object Running : JobPhase
	data object Done : JobPhase
	data class Failed(val exitCode: Int?, val reason: String? = null) : JobPhase

	val finished: Boolean get() = this is Done || this is Failed
}

/** One streamed run: a module install or an action script. */
data class ConsoleJob(
	val id: Int,
	val title: String,
	val kind: JobKind,
	val phase: JobPhase,
	val lines: List<AnsiLine> = emptyList(),
	val xposedPackage: String? = null,
)

data class ConsoleState(
	val jobs: List<ConsoleJob> = emptyList(),
	val open: Boolean = false,
	val selected: Int = 0,
) {
	/** Something is queued or running, so leaving the screen needs a warning. */
	val running: Boolean get() = jobs.any { !it.phase.finished }
	val current: ConsoleJob? get() = jobs.getOrNull(selected)
}

/** A zip to install: [copyTo] writes it to a cache file (from a content URI or a download). */
/** [xposedPackage] is set when the file installs an Xposed module, so the result card can offer "Turn on and choose apps". */
class ZipSource(val name: String, val xposedPackage: String? = null, val copyTo: suspend (File) -> Outcome<Unit>)

/** Downloads a module update zip. The app wires this to the discover feature's downloader. */
fun interface ZipFetcher {
	suspend fun fetch(url: String, dest: File): Outcome<Unit>
}

/**
 * Screens this feature cannot open itself. A null callback hides its control.
 * [onReboot] null means the ViewModel reboots through the engine.
 */
data class ModulesCallbacks(
	val onOpenWebUi: ((moduleId: String) -> Unit)? = null,
	val onOpenScope: ((packageName: String) -> Unit)? = null,
	val onBrowse: (() -> Unit)? = null,
	val onReboot: (() -> Unit)? = null,
	/** Result-card next step after an install; [kind] is "module", "xposed" or "engine", [key] its id or package. */
	val onInstallResult: ((kind: String, key: String) -> Unit)? = null,
)
