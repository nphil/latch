package net.nateshome.rootmanager.feature.hide

import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.supports
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell

/** What is missing when an app is hidden in one place or in some processes only. */
enum class HideGap(val note: String) {
	APP_LIST_ONLY("App list only"),
	TRACES_ONLY("Magisk traces only"),
	SOME_PROCESSES("Some processes only"),
	ROOT_TOOLS("Root tools not hidden")
}

/** An app and where it is hidden. */
data class HideRow(
	val app: AppInfo,
	/** In the Magisk DenyList with every process. */
	val denyListed: Boolean,
	/** On the DenyList with some of its processes only. */
	val denyPartial: Boolean,
	val hma: HmaRule,
	/** Holds a root grant: hiding it would take that away. */
	val holdsRoot: Boolean,
	val layers: Layers
) {
	private val denyOk get() = if (layers.denyList) denyListed else true
	private val appListOk get() = if (layers.appList) hma == HmaRule.HIDDEN || hma == HmaRule.CUSTOM else true

	/** Hidden in at least one place. */
	val any: Boolean get() = (layers.denyList && (denyListed || denyPartial)) || (layers.appList && hma != HmaRule.NONE)

	/** Hidden everywhere this device can: every DenyList process, and the root tools in HMA-OSS. */
	val hidden: Boolean get() = layers.any && denyOk && appListOk

	/** Hidden in one place, or in some processes, only. */
	val partial: Boolean get() = any && !hidden

	val gap: HideGap? get() = when {
		!partial -> null
		layers.denyList && !denyListed && denyPartial -> HideGap.SOME_PROCESSES
		layers.denyList && !denyListed -> HideGap.APP_LIST_ONLY
		layers.appList && hma == HmaRule.NONE -> HideGap.TRACES_ONLY
		else -> HideGap.ROOT_TOOLS
	}
}

/** Which kinds of hiding work on this device right now. */
data class Layers(val denyList: Boolean, val appList: Boolean, val appListNote: String?, val appListSetup: Boolean = false) {
	val any: Boolean get() = denyList || appList
}

data class HideApps(val rows: List<HideRow>, val layers: Layers, val denyEnforced: Boolean)

/** The access to HMA-OSS's config, or why there is none. */
internal sealed interface HmaAccess {
	class Open(val snapshot: HmaSnapshot) : HmaAccess
	/** [needsSetup]: the module runs, but its manager has not saved any settings yet. */
	class Closed(val reason: String, val needsSetup: Boolean = false) : HmaAccess
}

/** Apps that must keep seeing everything: hiding root from Play Services breaks Play Integrity and updates. */
internal val ProtectedPackages = setOf("com.google.android.gms", "com.google.android.gsf", "com.android.vending")

/** Root tools every hidden app should not see, besides this app and the apps that hold root. */
internal val KnownRootTools = listOf("com.topjohnwu.magisk", "com.termux", "org.frknkrc44.hma_oss", "com.dergoogler.mmrl", "com.dergoogler.mmrl.wx")

/**
 * Hides root from an app in two places: the Magisk DenyList (Magisk traces, `su`, Zygisk) and the
 * HMA-OSS app list (which packages the app can see). Writes go through the engine and [shell] with
 * validated names; HMA-OSS's settings are only touched when they are found, readable and in the format this
 * app knows.
 */
internal class HideRules(
	private val engine: RootEngine,
	private val shell: RootShell,
	private val installed: InstalledApps,
	private val audit: AuditLog,
	private val ownPackage: String,
	private val catalog: HideCatalog,
	dataRoot: String,
	private val clock: () -> Long
) {
	private val probe = ModuleProbe(shell, dataRoot)
	private val store = HmaStore(shell, dataRoot)
	private val hmaEntry = catalog.entry(HideCatalog.HMA)

	private suspend fun record(action: String, target: String, detail: String, ok: Boolean) =
		audit.append(AuditEntry(clock(), "hide", action, target, detail, ok))

	suspend fun grantHolders(): Set<String> {
		if (!engine.supports(Capability.GRANTS)) return emptySet()
		val grants = (engine.grants() as? Outcome.Ok)?.value ?: return emptySet()
		return grants.filter { it.isAllowed }.flatMap { it.packages }.toSet()
	}

	/** The packages the HMA-OSS template hides: known root tools, this app, and every app holding root. */
	suspend fun rootTools(): Set<String> =
		(KnownRootTools + ownPackage + listOfNotNull(hmaEntry?.managerPackage) + grantHolders())
			.filter { Quote.isValidPackageName(it) && it !in ProtectedPackages }.toSet()

	suspend fun hmaAccess(): HmaAccess {
		val entry = hmaEntry ?: return HmaAccess.Closed("HMA-OSS is not in the module list")
		val p = probe.probe(catalog)
		val state = p.modules.first { it.entry.key == entry.key }
		if (!state.installed) return HmaAccess.Closed("HMA-OSS is not installed")
		if (state.status != ModuleStatus.ACTIVE) return HmaAccess.Closed("HMA-OSS is not running yet")
		val hma = p.hma ?: return HmaAccess.Closed("HMA-OSS settings were not found")
		if (!hma.hasConfig) return HmaAccess.Closed("HMA-OSS has not saved any settings yet. Open it once and change one setting", needsSetup = true)
		val dir = hma.dir
		return when (val r = store.read(dir)) {
			is Outcome.Err -> HmaAccess.Closed(r.error.message)
			is Outcome.Ok -> {
				val v = HmaConfig.version(r.value.root)
				val tested = entry.testedConfigVersion
				if (tested != null && v != tested) {
					HmaAccess.Closed("HMA-OSS uses settings format ${v ?: "?"}; this app knows $tested. Change apps inside HMA-OSS")
				} else {
					HmaAccess.Open(r.value)
				}
			}
		}
	}

	private suspend fun denyEntries(): Set<DenyEntry>? =
		if (!engine.supports(Capability.DENYLIST)) null else (engine.denyList() as? Outcome.Ok)?.value?.toSet()

	suspend fun apps(): HideApps {
		val all = installed.load()
		val deny = denyEntries()
		val access = hmaAccess()
		val grants = grantHolders()
		val root = (access as? HmaAccess.Open)?.snapshot?.root
		val layers = Layers(denyList = deny != null, appList = root != null, appListNote = (access as? HmaAccess.Closed)?.reason, appListSetup = (access as? HmaAccess.Closed)?.needsSetup == true)
		val rows = all.asSequence()
			.filter { !it.isSystem && !it.isCore && it.packageName != ownPackage && it.packageName !in ProtectedPackages && Quote.isValidPackageName(it.packageName) }
			.map { app ->
				val procs = app.processes.ifEmpty { listOf(app.packageName) }
				HideRow(
					app,
					denyListed = deny != null && procs.all { DenyEntry(app.packageName, it) in deny },
					denyPartial = deny != null && procs.any { DenyEntry(app.packageName, it) in deny },
					hma = root?.let { HmaConfig.rule(it, app.packageName) } ?: HmaRule.NONE,
					holdsRoot = app.packageName in grants,
					layers = layers
				)
			}
			.sortedWith(compareByDescending<HideRow> { it.any }.thenBy { it.app.label.lowercase() })
			.toList()
		val enforced = (engine.status() as? Outcome.Ok)?.value?.denylistEnforced ?: false
		return HideApps(rows, layers, enforced)
	}

	/**
	 * Hides root from [app], or stops. Ok carries a short note when something was left alone (say, why
	 * HMA-OSS was not changed); Err when nothing could be done or a write failed.
	 */
	suspend fun setHidden(app: AppInfo, on: Boolean): Outcome<String?> {
		val pkg = app.packageName
		if (!Quote.isValidPackageName(pkg)) return Outcome.Err(OpError.InvalidInput("Not a package name"))
		if (pkg in ProtectedPackages || pkg == ownPackage) return Outcome.Err(OpError.InvalidInput("${app.label} has to stay visible"))
		if (on && pkg in grantHolders()) return Outcome.Err(OpError.InvalidInput("${app.label} has root access. Hiding root from it would take that away"))
		val notes = mutableListOf<String>()
		if (engine.supports(Capability.DENYLIST)) {
			val have = denyEntries().orEmpty()
			for (proc in app.processes.ifEmpty { listOf(pkg) }) {
				val e = DenyEntry(pkg, proc)
				if ((e in have) == on) continue
				val r = if (on) engine.addDeny(e) else engine.removeDeny(e)
				record(if (on) "hide" else "unhide", pkg, "denylist:$proc", r.isOk)
				if (r is Outcome.Err) return r
			}
		} else {
			notes += "The DenyList is not supported by this engine"
		}
		when (val access = hmaAccess()) {
			is HmaAccess.Closed -> notes += access.reason
			is HmaAccess.Open -> {
				val root = access.snapshot.root
				val next = if (on) HmaConfig.addApp(root, pkg, rootTools()) else HmaConfig.removeApp(root, pkg)
				val own = HmaConfig.rule(root, pkg).let { it == HmaRule.CUSTOM || it == HmaRule.SCOPED }
				when {
					next == null || (!on && next == root && own) -> notes += "${app.label} has its own rule in HMA-OSS. Change it there"
					next == root -> {}
					else -> {
						val r = store.write(access.snapshot, next)
						record(if (on) "hide" else "unhide", pkg, "hma", r.isOk)
						if (r is Outcome.Err) return r
					}
				}
			}
		}
		return Outcome.Ok(notes.joinToString(". ").ifEmpty { null })
	}

	/** See [HideEnvironment.syncGrants]. */
	suspend fun syncGrants(): Outcome<Boolean> {
		val access = hmaAccess() as? HmaAccess.Open ?: return Outcome.Ok(false)
		val root = access.snapshot.root
		if (!HmaConfig.hasTemplate(root)) return Outcome.Ok(false)
		val wanted = rootTools()
		if (HmaConfig.templateApps(root) == wanted) return Outcome.Ok(false)
		val r = store.write(access.snapshot, HmaConfig.withTemplate(root, wanted))
		record("sync", "hma", "root tools ${wanted.size}", r.isOk)
		return when (r) {
			is Outcome.Ok -> Outcome.Ok(true)
			is Outcome.Err -> r
		}
	}

	/** Everything the self-test reads, for one app. */
	suspend fun selfTestInput(app: AppInfo): SelfTestInput {
		val deny = denyEntries()
		val access = hmaAccess()
		val root = (access as? HmaAccess.Open)?.snapshot?.root
		val status = (engine.status() as? Outcome.Ok)?.value
		val probed = probe.probe(catalog).modules
		val installedPackages = installed.load().map { it.packageName }.toSet()
		val procs = app.processes.ifEmpty { listOf(app.packageName) }
		val props = readProps()
		return SelfTestInput(
			app = app,
			denyListSupported = deny != null,
			denyListed = deny != null && procs.all { DenyEntry(app.packageName, it) in deny },
			denyEnforced = status?.denylistEnforced ?: false,
			zygisk = status?.zygisk ?: false,
			hmaInstalled = probed.firstOrNull { it.entry.key == HideCatalog.HMA }?.installed ?: false,
			hmaRule = root?.let { HmaConfig.rule(it, app.packageName) },
			hiddenPackages = if (root != null && HmaConfig.rule(root, app.packageName) == HmaRule.HIDDEN) HmaConfig.templateApps(root) else emptySet(),
			rootPackages = rootTools().filter { it in installedPackages && it != app.packageName }.toSet(),
			pifActive = probed.firstOrNull { it.entry.key == HideCatalog.PIF }?.status == ModuleStatus.ACTIVE,
			props = props
		)
	}

	private suspend fun readProps(): Map<String, String> {
		val keys = SelfTest.PROPS
		val r = shell.run("for k in ${keys.joinToString(" ")}; do echo \"${'$'}k=${'$'}(getprop ${'$'}k)\"; done")
		return r.stdout.mapNotNull { l -> l.substringBefore('=', "").takeIf { it in keys }?.let { it to l.substringAfter('=').trim() } }.toMap()
	}
}
