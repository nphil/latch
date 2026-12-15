package net.nateshome.rootmanager.feature.engines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.engine.BootImage
import net.nateshome.rootmanager.core.engine.BootTarget
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.InstallMethod
import net.nateshome.rootmanager.core.engine.InstallOptions
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.WriteKind
import net.nateshome.rootmanager.core.engine.WritePlan
import net.nateshome.rootmanager.core.engine.supports
import net.nateshome.rootmanager.core.registry.PluginEntry
import net.nateshome.rootmanager.core.registry.PluginKind
import net.nateshome.rootmanager.core.registry.VersionRange
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.xposed.XposedFramework
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.components.StatusKind
import java.io.File
import java.util.UUID

/** A short fact on a status card: a glyph-and-word pill. */
data class Fact(val kind: StatusKind, val text: String)

/** One engine or framework as the overview shows it. */
data class PluginCard(
	val id: String,
	val name: String,
	val kind: PluginKind,
	val installed: Boolean,
	val version: String,
	val facts: List<Fact>,
	val feed: Feed,
	val latest: Release?,
	val updateAvailable: Boolean,
	val tested: VersionRange,
	val installedTested: TestedState,
	val latestTested: TestedState,
	/** SELinux and dex wrapper state of a framework, when the app could read it. */
	val health: FrameworkHealth? = null,
	/** Why the installed version could not be read (no root, adapter error), or null. */
	val problem: String? = null,
	/** The Update button is offered (capability-guarded). */
	val canUpdate: Boolean = false,
	/** The install, restore, uninstall and fix entries are offered (capability-guarded). */
	val canManage: Boolean = false,
	/** This version is installed and applies after the next reboot, so no update is offered for it. */
	val pendingReboot: String? = null
) {
	/** The boot-image tools (install, restore, uninstall) apply: engines only. */
	val isBootManaged: Boolean get() = canManage && kind == PluginKind.ENGINE
}

/** The framework health rows of a card. */
internal fun FrameworkHealth.facts(): List<Fact> = buildList {
	when (selinux) {
		SelinuxMode.ENFORCING -> add(Fact(StatusKind.Ok, "SELinux enforcing"))
		SelinuxMode.PERMISSIVE -> add(Fact(StatusKind.Warn, "SELinux permissive"))
		SelinuxMode.DISABLED -> add(Fact(StatusKind.Bad, "SELinux disabled"))
		SelinuxMode.UNKNOWN -> Unit
	}
	add(
		when {
			wrapperMounted -> Fact(StatusKind.Ok, "Dex wrapper on")
			inliningDisabled -> Fact(StatusKind.Info, "Dex wrapper off")
			else -> Fact(StatusKind.Bad, "Dex wrapper off")
		}
	)
}

/** The card once its release list is known. */
fun PluginCard.withFeed(feed: Feed): PluginCard {
	val latest = feed.latest
	return copy(
		feed = feed,
		latest = latest,
		updateAvailable = installed && latest != null && TestedRange.isNewer(latest.version, version) &&
			(pendingReboot == null || TestedRange.isNewer(latest.version, pendingReboot)),
		latestTested = latest?.let { TestedRange.of(it.version, tested) } ?: TestedState.UNKNOWN
	)
}

/** What may reach a boot image through the confirm screen. */
enum class WriteOp(val capability: Capability, val kind: WriteKind) {
	DIRECT(Capability.INSTALL_DIRECT, WriteKind.DIRECT),
	INACTIVE_SLOT(Capability.INSTALL_INACTIVE_SLOT, WriteKind.INACTIVE_SLOT),
	RESTORE(Capability.RESTORE_STOCK, WriteKind.RESTORE),
	UNINSTALL(Capability.UNINSTALL, WriteKind.UNINSTALL)
}

sealed interface DownloadState {
	data object Idle : DownloadState
	data class Downloading(val done: Long, val total: Long) : DownloadState
	/**
	 * [unverifiedAccepted]: the user compared the SHA-256 shown and chose to install a file that no
	 * pinned signer or published digest vouches for.
	 */
	data class Ready(val file: String, val verification: Verification, val unverifiedAccepted: Boolean = false) : DownloadState {
		/** Whether anything may install this file. */
		val mayInstall: Boolean get() = verification.trusted || unverifiedAccepted
	}
	data class Failed(val reason: String) : DownloadState
}

/** Install flags the user can change; they start from what the device suggests. */
data class InstallChoices(
	val keepVerity: Boolean = false,
	val keepForceEncrypt: Boolean = false,
	val recoveryMode: Boolean = false
)

/**
 * Everything the confirm screen shows and the write will use, fixed when the screen opened. [plan] is
 * what the engine resolved for exactly this release file and these [choices]: every partition the
 * operation may write. The write is only ever started with this plan.
 */
data class BootWrite(
	val op: WriteOp,
	val release: Release,
	val file: String,
	val verification: Verification,
	val plan: WritePlan,
	val choices: InstallChoices
) {
	/** The boot image proper. */
	val image: BootImage get() = plan.boot

	/** Partitions written besides the boot image (the uninstaller restores dtb, dtbo and dtbs when it has them). */
	val alsoWritten: List<BootImage> get() = plan.others

	/** Every partition, as one line of words. */
	val partitions: String get() = plan.images.joinToString(", ") { it.partition }
}

sealed interface Page {
	data object Overview : Page

	/** Download, check and choose what to do with a release of [card]. */
	data class Package(
		val card: PluginCard,
		val release: Release?,
		val candidates: List<Release>,
		val download: DownloadState,
		val choices: InstallChoices,
		val target: Loadable<BootTarget>?,
		/** The engine is working out what a write would touch. */
		val planning: Boolean = false
	) : Page

	/** D4: one boot image write, nothing happens until it is confirmed. [busy] while the lock check and re-read run. */
	data class ConfirmWrite(val card: PluginCard, val write: BootWrite, val from: Package, val busy: Boolean = false) : Page

	data class Console(
		val title: String,
		val lines: List<String>,
		val running: Boolean,
		val exitCode: Int? = null,
		val canReboot: Boolean = false,
		val canSoftReboot: Boolean = false,
		/** What the run achieved in a few words, when that is more than the exit code says. */
		val result: String? = null,
		/** The run failed and can be run again from where it stopped (a boot image write returns to its confirm page). */
		val canRetry: Boolean = false
	) : Page
}

data class EnginesState(
	val cards: Loadable<List<PluginCard>> = Loadable.Loading,
	val page: Page = Page.Overview,
	val message: String? = null
)

/**
 * The Engines destination. Every boot image write goes through [confirmWrite], which only runs
 * from the confirm page ([requestWrite] opens it and calls no engine method). There is no
 * "update all": each plugin is updated on its own page.
 */
class EnginesViewModel(
	private val env: EnginesEnvironment,
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {
	private val scope = CoroutineScope(SupervisorJob() + dispatcher)
	private val engine = env.engine
	private val framework: XposedFramework? = env.framework

	private val _state = MutableStateFlow(EnginesState())
	val state: StateFlow<EnginesState> = _state.asStateFlow()

	private var downloadJob: Job? = null

	/** The verified file of the open package page; kept until the page is left, then handed back to be deleted. */
	private var heldFile: String? = null
	private var runJob: Job? = null

	/** Starts the finished run again; set by the run that is on the console. */
	private var retryAction: (() -> Unit)? = null

	init { refresh() }

	fun consumeMessage() = _state.update { it.copy(message = null) }

	// ---- overview ----

	fun refresh() {
		scope.launch {
			val entries = env.catalog.plugins.filter { it.id == engine.id || it.id == framework?.id }
			val first = entries.map { card(it) }
			_state.update { it.copy(cards = Loadable.Ready(first)) }
			val feeds = coroutineScope { entries.map { async { env.updates.feed(it) } }.awaitAll() }
			_state.update { it.copy(cards = Loadable.Ready(first.mapIndexed { i, c -> c.withFeed(feeds[i]) })) }
		}
	}

	private suspend fun card(entry: PluginEntry): PluginCard {
		val installed: Boolean
		var version = ""
		var problem: String? = null
		var health: FrameworkHealth? = null
		val facts = mutableListOf<Fact>()
		if (entry.id == engine.id) {
			when (val s = engine.status()) {
				is Outcome.Ok -> {
					installed = s.value.installed
					version = s.value.version
					if (installed) {
						facts += if (s.value.zygisk) Fact(StatusKind.Ok, "Zygisk on") else Fact(StatusKind.Off, "Zygisk off")
						facts += if (s.value.ramdisk) Fact(StatusKind.Ok, "Ramdisk") else Fact(StatusKind.Warn, "No ramdisk")
					}
				}
				is Outcome.Err -> {
					installed = false
					problem = s.error.message
				}
			}
		} else {
			val fw = framework!!
			when (val s = fw.status()) {
				is Outcome.Ok -> {
					installed = true
					version = s.value.version
					facts += Fact(StatusKind.Info, "API ${s.value.apiVersion}")
					facts += Fact(StatusKind.Info, "${s.value.enabledModules} modules")
					health = env.health()
					health?.let { facts += it.facts() }
				}
				is Outcome.Err -> {
					installed = false
					if (s.error !is OpError.NotInstalled && s.error !is OpError.NotRunning) problem = s.error.message
				}
			}
		}
		val engineCaps = listOf(
			Capability.INSTALL_PATCH, Capability.INSTALL_DIRECT, Capability.INSTALL_INACTIVE_SLOT,
			Capability.RESTORE_STOCK, Capability.UNINSTALL, Capability.FIX_ENVIRONMENT
		)
		val isEngine = entry.kind == PluginKind.ENGINE
		return PluginCard(
			id = entry.id,
			name = entry.name,
			kind = entry.kind,
			installed = installed,
			version = version,
			facts = facts,
			feed = Feed.Checking,
			latest = null,
			updateAvailable = false,
			tested = entry.tested,
			installedTested = TestedRange.of(version, entry.tested),
			latestTested = TestedState.UNKNOWN,
			health = health,
			problem = problem,
			canUpdate = installed && if (isEngine) engineCaps.any { engine.supports(it) } else engine.supports(Capability.MODULE_INSTALL),
			// An engine is managed through its boot-image capabilities; a framework through the engine's module install.
			canManage = if (isEngine) engineCaps.any { engine.supports(it) } else engine.supports(Capability.MODULE_INSTALL),
			pendingReboot = env.pending.versionFor(entry.id)
		)
	}

	// ---- package page ----

	/**
	 * Opens the package page of [id]. [update] picks the newest release; otherwise the release that
	 * matches the installed version is preferred (the repair and removal scripts should match it).
	 */
	fun openPackage(id: String, update: Boolean) {
		val card = cards().firstOrNull { it.id == id } ?: return
		val candidates = candidates(card)
		val release = if (update) card.latest else candidates.firstOrNull { it.version == card.version } ?: card.latest
		_state.update {
			it.copy(page = Page.Package(card, release, candidates, DownloadState.Idle, InstallChoices(), if (card.isBootManaged) Loadable.Loading else null))
		}
		if (card.isBootManaged) scope.launch { loadTarget() }
		if (release != null) startDownload(release)
	}

	fun chooseRelease(release: Release) {
		val page = _state.value.page as? Page.Package ?: return
		if (page.download is DownloadState.Downloading) return
		_state.update { it.copy(page = page.copy(release = release, download = DownloadState.Idle)) }
		startDownload(release)
	}

	fun retryDownload() {
		val page = _state.value.page as? Page.Package ?: return
		page.release?.let { startDownload(it) }
	}

	fun setChoices(choices: InstallChoices) = updatePackage { it.copy(choices = choices) }

	private fun candidates(card: PluginCard): List<Release> {
		val all = card.feed.releases
		return listOfNotNull(
			all.firstOrNull(),
			all.firstOrNull { it.version == card.version },
			all.firstOrNull { TestedRange.of(it.version, card.tested) == TestedState.WITHIN }
		).distinctBy { it.version }
	}

	private fun cards(): List<PluginCard> = (_state.value.cards as? Loadable.Ready)?.value.orEmpty()

	private fun updatePackage(change: (Page.Package) -> Page.Package) {
		_state.update { s -> (s.page as? Page.Package)?.let { s.copy(page = change(it)) } ?: s }
	}

	private suspend fun loadTarget() {
		val target = when (val t = engine.bootTarget()) {
			is Outcome.Ok -> t.value
			is Outcome.Err -> {
				updatePackage { it.copy(target = Loadable.Error(t.error.message)) }
				return
			}
		}
		updatePackage {
			it.copy(
				target = Loadable.Ready(target),
				choices = InstallChoices(target.defaults.keepVerity, target.defaults.keepForceEncrypt, target.defaults.recoveryMode)
			)
		}
	}

	private fun startDownload(release: Release) {
		val card = (_state.value.page as? Page.Package)?.card ?: return
		val entry = env.catalog.entry(card.id) ?: return
		downloadJob?.cancel()
		updatePackage { it.copy(download = DownloadState.Downloading(0, release.asset.sizeBytes)) }
		downloadJob = scope.launch {
			val result = env.updates.download(entry, release) { done, total ->
				updatePackageFor(release) { it.copy(download = DownloadState.Downloading(done, total)) }
			}
			if (result is DownloadResult.Ok) {
				val older = heldFile
				heldFile = result.file.path
				if (older != null && older != result.file.path) env.updates.discard(older)
			}
			updatePackageFor(release) {
				it.copy(
					download = when (result) {
						is DownloadResult.Ok -> DownloadState.Ready(result.file.path, result.verification)
						is DownloadResult.Failed -> DownloadState.Failed(result.reason)
					}
				)
			}
		}
	}

	/** Applies [change] only while the page still shows [release] (the user may have chosen another). */
	private fun updatePackageFor(release: Release, change: (Page.Package) -> Page.Package) {
		_state.update { s ->
			val p = s.page as? Page.Package
			if (p != null && p.release == release) s.copy(page = change(p)) else s
		}
	}

	// ---- actions that never write a partition ----

	/**
	 * Patches a boot image file the user picks. Root writes the result to a new file in the app's own
	 * folder; the app then hands it to the user through [ImageExporter] and removes it. No partition is touched.
	 */
	fun patchImage() {
		val page = readyPackage(Capability.INSTALL_PATCH) ?: return
		val exporter = env.exporter
		if (exporter == null) {
			_state.update { it.copy(message = "Saving the patched image is not set up") }
			return
		}
		scope.launch {
			val image = env.pickImage() ?: return@launch
			val c = page.first.choices
			val stamp = java.lang.Long.toString(env.clockMillis(), 36)
			val name = "${page.first.card.id}_patched-${page.first.release?.version.orEmpty()}_$stamp.img"
			exporter.stagingDir.mkdirs()
			val staged = File(exporter.stagingDir, "patched-${UUID.randomUUID()}.img")
			try {
				runConsole(
					"Patch a boot image",
					engine.install(
						InstallOptions(InstallMethod.PATCH_FILE, page.second.file, image, c.keepVerity, c.keepForceEncrypt, c.recoveryMode, outputPath = staged.path)
					),
					"engines.patch", image, page.first.release?.version.orEmpty(), rebootAfter = false,
					retry = { _state.update { it.copy(page = page.first) }; patchImage() },
					onSuccess = {
						val place = if (staged.isFile) exporter.export(staged, name) else null
						if (place == null) {
							appendLine("! The patched image could not be saved")
							1
						} else {
							appendLine("- Saved as $name in $place")
							0
						}
					}
				)
			} finally {
				staged.delete()
			}
		}
	}

	fun fixEnvironment() {
		val page = readyPackage(Capability.FIX_ENVIRONMENT) ?: return
		runFixEnvironment(page.second.file, page.first.release?.version.orEmpty())
	}

	private fun runFixEnvironment(file: String, version: String): Unit = runConsoleLaunch(
		"Fix environment", engine.fixEnvironment(file), "engines.fixenv", "magisk", version, rebootAfter = true,
		retry = { runFixEnvironment(file, version) }
	)

	/** Installs the downloaded Vector release as a module through the engine. Not a boot image write. */
	fun installUpdate() {
		val page = readyPackage(Capability.MODULE_INSTALL) ?: return
		runModuleInstall(page.first.card, page.first.release?.version.orEmpty(), page.second.file)
	}

	private fun runModuleInstall(card: PluginCard, version: String, file: String): Unit = runConsoleLaunch(
		"Install ${card.name} $version", engine.installModule(file), "engines.module", card.id, version, rebootAfter = true,
		retry = { runModuleInstall(card, version, file) },
		// The running version stays the old one until the reboot; remember this one so it is not offered again.
		onSuccess = { env.pending.record(card.id, version); 0 }
	)

	private fun readyPackage(needs: Capability): Pair<Page.Package, DownloadState.Ready>? {
		if (!engine.supports(needs)) {
			_state.update { it.copy(message = "Not supported by this engine") }
			return null
		}
		val page = _state.value.page as? Page.Package ?: return null
		val ready = page.download as? DownloadState.Ready ?: return null
		if (!ready.mayInstall) {
			_state.update { it.copy(message = "This file has no verified signature or checksum. Compare its SHA-256, then accept it first.") }
			return null
		}
		return page to ready
	}

	/** The user compared the SHA-256 on screen with the release page and accepts this unverified file. Only valid for the file shown. */
	fun acceptUnverified() {
		updatePackage { p ->
			val ready = p.download as? DownloadState.Ready ?: return@updatePackage p
			p.copy(download = ready.copy(unverifiedAccepted = true))
		}
	}

	// ---- D4: boot image writes ----

	/**
	 * Works out what [op] would write with this release file and these install flags, then opens the
	 * confirm screen with exactly that. Reads only. When the set of partitions cannot be established
	 * there is no confirm screen, so nothing can be confirmed.
	 */
	fun requestWrite(op: WriteOp) {
		if (!engine.supports(op.capability)) {
			_state.update { it.copy(message = "Not supported by this engine") }
			return
		}
		val page = _state.value.page as? Page.Package ?: return
		val ready = page.download as? DownloadState.Ready ?: return
		if (!ready.mayInstall) {
			_state.update { it.copy(message = "This file has no verified signature or checksum. Compare its SHA-256, then accept it first.") }
			return
		}
		val release = page.release ?: return
		val target = (page.target as? Loadable.Ready)?.value ?: return
		if (op == WriteOp.INACTIVE_SLOT && target.inactive == null) {
			_state.update { it.copy(message = "This device has no second slot") }
			return
		}
		if (page.planning) return
		updatePackage { it.copy(planning = true) }
		scope.launch {
			val plan = engine.planWrite(op.kind, ready.file, page.choices.recoveryMode)
			updatePackage { it.copy(planning = false) }
			when (plan) {
				is Outcome.Err -> _state.update { it.copy(message = "Could not tell which partitions this would write: ${plan.error.message}") }
				is Outcome.Ok -> _state.update { s ->
					val current = s.page as? Page.Package ?: return@update s
					s.copy(page = Page.ConfirmWrite(current.card, BootWrite(op, release, ready.file, ready.verification, plan.value, page.choices), from = current))
				}
			}
		}
	}

	/** Leaves the confirm screen without writing. */
	fun cancelWrite() {
		val page = _state.value.page as? Page.ConfirmWrite ?: return
		if (page.busy) return
		_state.update { it.copy(page = page.from) }
	}

	/**
	 * The one place a boot image write starts. Only valid on the confirm page: asks for the device
	 * lock, plans the write again with the same file and flags and refuses if the partitions are no
	 * longer what was shown, writes an audit entry, then runs the engine's own flow into the console,
	 * handing it the confirmed plan (the engine plans a third time and writes nothing on a mismatch).
	 */
	fun confirmWrite() {
		val page = _state.value.page as? Page.ConfirmWrite ?: return
		if (page.busy || runJob?.isActive == true) return
		_state.update { it.copy(page = page.copy(busy = true)) }
		scope.launch {
			val w = page.write
			if (!env.authenticate()) {
				_state.update { it.copy(page = page.copy(busy = false), message = "Not confirmed") }
				return@launch
			}
			val fresh = when (val t = engine.planWrite(w.op.kind, w.file, w.choices.recoveryMode)) {
				is Outcome.Ok -> t.value
				is Outcome.Err -> {
					_state.update { it.copy(page = page.copy(busy = false), message = "Could not read the boot partition: ${t.error.message}") }
					return@launch
				}
			}
			if (!fresh.sameWrites(w.plan)) {
				_state.update {
					it.copy(
						page = page.copy(write = w.copy(plan = fresh), busy = false),
						message = "The partitions to write changed. Check them again, then confirm."
					)
				}
				return@launch
			}
			val c = w.choices
			val flow: Flow<ShellEvent> = when (w.op) {
				WriteOp.DIRECT -> engine.install(InstallOptions(InstallMethod.DIRECT, w.file, null, c.keepVerity, c.keepForceEncrypt, c.recoveryMode, expected = w.plan))
				WriteOp.INACTIVE_SLOT -> engine.install(InstallOptions(InstallMethod.INACTIVE_SLOT, w.file, null, c.keepVerity, c.keepForceEncrypt, c.recoveryMode, expected = w.plan))
				WriteOp.RESTORE -> engine.restoreStock(w.file, w.plan)
				WriteOp.UNINSTALL -> engine.uninstall(w.file, w.plan)
			}
			runConsole(
				title(w), flow, "engines.${w.op.name.lowercase()}",
				w.plan.images.joinToString(", ") { it.partition + it.slot.takeIf { s -> s.isNotEmpty() }?.let { s -> " ($s)" }.orEmpty() },
				"${w.release.version} sha256=${w.verification.sha256}", rebootAfter = w.op != WriteOp.UNINSTALL,
				result = { code -> resultOf(w.op, code) },
				retry = { _state.update { it.copy(page = page.copy(busy = false)) } },
				onSuccess = {
					if (w.op == WriteOp.DIRECT || w.op == WriteOp.INACTIVE_SLOT) env.pending.record(page.card.id, w.release.version)
					0
				}
			)
		}
	}

	/** What a finished write achieved, in words: an install to the other slot says whether the slot was switched. */
	private fun resultOf(op: WriteOp, code: Int): String? = when {
		op == WriteOp.INACTIVE_SLOT && code == 0 -> "Image written and slot activated"
		op == WriteOp.INACTIVE_SLOT && code == WritePlan.EXIT_SLOT_NOT_ACTIVATED -> "Image written, slot not activated"
		op == WriteOp.DIRECT && code == 0 -> "Image written"
		op == WriteOp.RESTORE && code == 0 -> "Stock image restored"
		else -> null
	}

	private fun title(w: BootWrite) = when (w.op) {
		WriteOp.DIRECT -> "Install ${w.release.version} to ${w.image.partition}"
		WriteOp.INACTIVE_SLOT -> "Install ${w.release.version} to ${w.image.partition}"
		WriteOp.RESTORE -> "Restore stock ${w.image.partition}"
		WriteOp.UNINSTALL -> "Uninstall"
	}

	// ---- console ----

	private fun runConsoleLaunch(
		title: String, flow: Flow<ShellEvent>, action: String, target: String, detail: String, rebootAfter: Boolean,
		retry: (() -> Unit)? = null, onSuccess: (suspend () -> Int)? = null
	) {
		scope.launch { runConsole(title, flow, action, target, detail, rebootAfter = rebootAfter, onSuccess = onSuccess, retry = retry) }
	}

	private suspend fun runConsole(
		title: String,
		flow: Flow<ShellEvent>,
		action: String,
		target: String,
		detail: String,
		rebootAfter: Boolean,
		/** Runs after a flow that ended with exit 0 and returns the final exit code. */
		onSuccess: (suspend () -> Int)? = null,
		/** Words for the finished run, from its exit code. */
		result: (Int) -> String? = { null },
		/** What "Try again" does after a failed run. */
		retry: (() -> Unit)? = null
	) {
		if (runJob?.isActive == true) return
		retryAction = retry
		env.audit.append(AuditEntry(env.clockMillis(), "engines", "$action started", target, detail, true))
		_state.update { it.copy(page = Page.Console(title, emptyList(), running = true)) }
		var exit = 1
		val job = scope.launch {
			try {
				flow.collect { ev ->
					when (ev) {
						is ShellEvent.Line -> appendLine(if (ev.isError && !ev.text.startsWith("! ")) "! ${ev.text}" else ev.text)
						is ShellEvent.Exit -> exit = ev.code
					}
				}
			} catch (e: kotlinx.coroutines.CancellationException) {
				throw e
			} catch (e: Exception) {
				appendLine("! ${e.message ?: "Failed"}")
				exit = 1
			}
		}
		runJob = job
		job.join()
		if (exit == 0 && onSuccess != null) exit = onSuccess()
		env.audit.append(AuditEntry(env.clockMillis(), "engines", "$action finished", target, "exit $exit", exit == 0))
		val ok = exit == 0
		_state.update {
			val console = it.page as? Page.Console ?: return@update it
			it.copy(
				page = console.copy(
					running = false,
					exitCode = exit,
					result = result(exit),
					canReboot = ok && rebootAfter,
					canSoftReboot = ok && rebootAfter && engine.supports(Capability.REBOOT_SOFT),
					canRetry = !ok && retry != null
				)
			)
		}
	}

	private fun appendLine(text: String) {
		_state.update { s ->
			val console = s.page as? Page.Console ?: return@update s
			val lines = if (console.lines.size >= MAX_LINES) console.lines.drop(console.lines.size - MAX_LINES + 1) else console.lines
			s.copy(page = console.copy(lines = lines + text))
		}
	}

	/** Reboots after a successful flow. [soft] restarts only the userspace (when the engine can). */
	fun reboot(soft: Boolean) {
		scope.launch {
			val target = if (soft && engine.supports(Capability.REBOOT_SOFT)) RebootTarget.SOFT else RebootTarget.SYSTEM
			env.audit.append(AuditEntry(env.clockMillis(), "engines", "reboot", target.name.lowercase(), "", true))
			val r = engine.reboot(target)
			if (r is Outcome.Err) _state.update { it.copy(message = r.error.message) }
		}
	}

	/**
	 * Runs the failed flow again from the step that failed. The release file is already downloaded and
	 * checked, so nothing is fetched again; a boot image write goes back to its confirm page instead of
	 * starting unasked.
	 */
	fun retry() {
		if (runJob?.isActive == true) return
		val page = _state.value.page as? Page.Console ?: return
		if (page.canRetry) retryAction?.invoke()
	}

	// ---- navigation ----

	/** Back. Does nothing while a flow runs. */
	fun back() {
		val s = _state.value
		when (val p = s.page) {
			Page.Overview -> Unit
			is Page.Package -> {
				downloadJob?.cancel()
				_state.update { it.copy(page = Page.Overview) }
				releaseHeldFile()
			}
			is Page.ConfirmWrite -> cancelWrite()
			is Page.Console -> if (!p.running) {
				_state.update { it.copy(page = Page.Overview) }
				// A failed run keeps its checked download in the cache, so the next try finds it there.
				if (p.exitCode == 0) releaseHeldFile() else heldFile = null
				refresh()
			}
		}
	}

	/** The downloaded file is no longer needed: nothing is running on it and no page shows it. */
	private fun releaseHeldFile() {
		val file = heldFile ?: return
		if (runJob?.isActive == true) return
		heldFile = null
		scope.launch { env.updates.discard(file) }
	}

	/** Waits until started work has finished. For tests. */
	internal suspend fun settle() {
		while (true) {
			val pending = scope.coroutineContext.job.children.toList()
			if (pending.isEmpty()) return
			pending.joinAll()
		}
	}

	override fun onCleared() { scope.cancel() }

	companion object {
		private const val MAX_LINES = 3000

		fun factory(env: EnginesEnvironment): ViewModelProvider.Factory = viewModelFactory {
			initializer { EnginesViewModel(env) }
		}
	}
}
