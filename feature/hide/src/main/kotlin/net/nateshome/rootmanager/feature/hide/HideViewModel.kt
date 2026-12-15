package net.nateshome.rootmanager.feature.hide

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.engine.supports
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.ui.components.Loadable

enum class HidePage { OVERVIEW, APPS, CHECK, CONSOLE }

/** A hiding module, how it stands, and what the release list says. [update] is set when a newer release exists. */
data class ModuleCard(val state: HideModuleState, val feed: HideFeed?, val update: Update?) {
	val latest: HideRelease? get() = feed?.latest
}

data class HideOverview(
	val hma: ModuleCard,
	val pif: ModuleCard,
	/** Apps on the DenyList; null when the engine has none. */
	val denyCount: Int?,
	val denyEnforced: Boolean,
	val zygisk: Boolean,
	val canInstall: Boolean,
	val canRefreshFingerprint: Boolean,
	val hmaEditable: Boolean,
	val hmaNote: String?,
	/** HMA-OSS runs but has not saved settings yet: the one next step is to open it. */
	val hmaSetup: Boolean = false,
	/** Apps hidden in at least one place, and those of them that are not hidden everywhere yet. */
	val hiddenCount: Int = 0,
	val unfinishedCount: Int = 0
)

/** An install waiting for the user's yes. */
data class PendingInstall(val key: String, val name: String, val release: HideRelease)

data class ConsoleState(val title: String, val lines: List<String>, val running: Boolean, val exitCode: Int?)

data class CheckState(
	val apps: List<AppInfo> = emptyList(),
	val selected: AppInfo? = null,
	val findings: List<Finding>? = null
)

data class HideState(
	val page: HidePage = HidePage.OVERVIEW,
	val overview: Loadable<HideOverview> = Loadable.Loading,
	val apps: Loadable<HideApps> = Loadable.Loading,
	val check: CheckState = CheckState(),
	val console: ConsoleState? = null,
	val pending: PendingInstall? = null,
	val message: String? = null,
	/** Apps whose switch was just flipped and whose write is queued or running: package -> the state it is going to. */
	val toggling: Map<String, Boolean> = emptyMap(),
	val appsMessage: AppsMessage? = null
)

/** What the Hidden apps list says after a switch: a note, or a failure with [retry] when trying again can help. */
data class AppsMessage(val text: String, val retry: Pair<AppInfo, Boolean>? = null)

/** State and actions of the Hide root screens. Every write goes through [HideRules] or the engine, and is audited. */
class HideViewModel(
	private val env: HideEnvironment,
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {
	private val scope = CoroutineScope(SupervisorJob() + dispatcher)
	private val rules get() = env.rules
	private val _state = MutableStateFlow(HideState())
	val state: StateFlow<HideState> = _state.asStateFlow()
	private var consoleJob: Job? = null

	init { refresh() }

	/** Waits for every started action. For tests. */
	internal suspend fun settle() {
		while (true) {
			val pending = scope.coroutineContext[Job]!!.children.toList()
			if (pending.isEmpty()) return
			pending.joinAll()
		}
	}

	private fun say(text: String) = _state.update { it.copy(message = text) }
	fun consumeMessage() = _state.update { it.copy(message = null) }

	/** Reads the device again without asking for new releases: on coming back to the screen or from another app. */
	fun reload() {
		scope.launch { loadOverview() }
	}

	fun refresh() {
		scope.launch {
			try {
				env.updates.refresh()
				// Keeps HMA-OSS's list of root tools right when apps got or lost root since last time.
				rules.syncGrants()
			} catch (e: Exception) {
				// A failed check must not blank the screen; the cards still show the device.
			}
			loadOverview()
		}
	}

	private suspend fun loadOverview() {
		val probe = ModuleProbe(env.shell, env.dataRoot).probe(env.catalog)
		val feeds = env.updates.feeds.value
		val updates = env.updates.current
		fun card(key: String): ModuleCard {
			val s = probe.modules.first { it.entry.key == key }
			return ModuleCard(s, feeds[key], s.moduleId?.let { updates[it] })
		}
		val engine = env.engine
		val deny = if (engine.supports(Capability.DENYLIST)) (engine.denyList() as? Outcome.Ok)?.value?.map { it.packageName }?.toSet()?.size else null
		val status = (engine.status() as? Outcome.Ok)?.value
		val access = rules.hmaAccess()
		// Read live every time: HMA-OSS and the DenyList can both be changed outside this app.
		val apps = rules.apps()
		_state.update {
			it.copy(
				apps = Loadable.Ready(apps),
				overview = Loadable.Ready(
					HideOverview(
						hma = card(HideCatalog.HMA), pif = card(HideCatalog.PIF),
						denyCount = deny, denyEnforced = status?.denylistEnforced ?: false, zygisk = status?.zygisk ?: false,
						canInstall = engine.supports(Capability.MODULE_INSTALL),
						canRefreshFingerprint = engine.supports(Capability.MODULE_ACTION),
						hmaEditable = access is HmaAccess.Open,
						hmaNote = (access as? HmaAccess.Closed)?.reason,
						hmaSetup = (access as? HmaAccess.Closed)?.needsSetup == true,
						hiddenCount = apps.rows.count { r -> r.any },
						unfinishedCount = apps.rows.count { r -> r.partial }
					)
				)
			)
		}
	}

	fun open(page: HidePage) {
		_state.update { it.copy(page = page) }
		when (page) {
			HidePage.APPS -> loadApps()
			HidePage.CHECK -> loadCheckApps()
			else -> {}
		}
	}

	fun back() {
		val page = _state.value.page
		when (page) {
			HidePage.CONSOLE -> if (_state.value.console?.running == true) return else _state.update { it.copy(page = HidePage.OVERVIEW, console = null) }
			HidePage.CHECK -> if (_state.value.check.selected != null) _state.update { it.copy(check = it.check.copy(selected = null, findings = null)) } else _state.update { it.copy(page = HidePage.OVERVIEW) }
			else -> _state.update { it.copy(page = HidePage.OVERVIEW) }
		}
	}

	// --- Install: the user taps, sees the checksum, confirms; the app's verified download does the rest.

	fun requestInstall(key: String) {
		val ov = (_state.value.overview as? Loadable.Ready)?.value ?: return
		if (!ov.canInstall) { say("This engine cannot install modules"); return }
		val card = if (key == HideCatalog.HMA) ov.hma else ov.pif
		val release = card.latest ?: run { say("No release found. Check the connection"); return }
		_state.update { it.copy(pending = PendingInstall(key, card.state.entry.name, release)) }
	}

	fun cancelInstall() = _state.update { it.copy(pending = null) }

	/** [withoutChecksum] must be true to go on with a release that publishes no checksum. */
	fun confirmInstall(withoutChecksum: Boolean = false) {
		val p = _state.value.pending ?: return
		if (p.release.sha256 == null && !withoutChecksum) { say("This release has no checksum. Confirm to install it anyway"); return }
		if (!env.engine.supports(Capability.MODULE_INSTALL)) { say("This engine cannot install modules"); return }
		_state.update { it.copy(pending = null) }
		scope.launch {
			env.audit.append(AuditEntry(env.clockMillis(), "hide", "install", p.name, "${p.release.version} sha256:${p.release.sha256 ?: "none"}", true))
		}
		env.onInstallModule(p.release.url, "${p.name} ${p.release.version}")
	}

	// --- DenyList and Zygisk switches.

	fun setEnforce(on: Boolean) = write(Capability.DENYLIST, "enforce", if (on) "on" else "off") { env.engine.setDenylistEnforced(on) }

	private fun write(needs: Capability, action: String, target: String, call: suspend () -> Outcome<*>) {
		scope.launch {
			if (!env.engine.supports(needs)) { say("Not supported by this engine"); return@launch }
			val r = call()
			env.audit.append(AuditEntry(env.clockMillis(), "hide", action, target, "", r.isOk))
			(r as? Outcome.Err)?.let { say(it.error.message) }
			loadOverview()
		}
	}

	// --- Hidden apps.

	private fun loadApps() {
		scope.launch { _state.update { it.copy(apps = Loadable.Ready(rules.apps())) } }
	}

	/**
	 * The switch shows the new state at once; the write waits its turn behind earlier switches
	 * (see [HideRules.setHidden]) and the list is read again from the device when it ends.
	 */
	fun setHidden(app: AppInfo, on: Boolean) {
		val pkg = app.packageName
		_state.update { it.copy(toggling = it.toggling + (pkg to on), appsMessage = null) }
		scope.launch {
			val said = when (val r = rules.setHidden(app, on)) {
				is Outcome.Ok -> r.value?.let { AppsMessage(it) }
				// A refusal (root access, protected app) cannot be fixed by trying again; a failed write can.
				is Outcome.Err -> AppsMessage(r.error.message, if (r.error is OpError.InvalidInput) null else app to on)
			}
			loadOverview()
			// Nothing a newer tap queued is lost: this clears only this app's own mark and message.
			_state.update { it.copy(toggling = it.toggling - pkg, appsMessage = said ?: it.appsMessage) }
		}
	}

	fun retryHidden() {
		val retry = _state.value.appsMessage?.retry ?: return
		setHidden(retry.first, retry.second)
	}

	fun dismissAppsMessage() = _state.update { it.copy(appsMessage = null) }

	// --- Check an app.

	private fun loadCheckApps() {
		scope.launch {
			val apps = env.installedApps.load().filter { !it.isSystem && !it.isCore }.sortedBy { it.label.lowercase() }
			_state.update { it.copy(check = it.check.copy(apps = apps)) }
		}
	}

	fun check(app: AppInfo) {
		_state.update { it.copy(check = it.check.copy(selected = app, findings = null)) }
		scope.launch {
			val findings = SelfTest.evaluate(rules.selfTestInput(app))
			_state.update { s -> if (s.check.selected == app) s.copy(check = s.check.copy(findings = findings)) else s }
		}
	}

	fun openUrl(url: String) = env.openUrl(url)

	fun openHmaApp() {
		val e = env.catalog.entry(HideCatalog.HMA) ?: return
		val pkg = e.managerPackage ?: return
		val activity = e.managerActivity ?: return
		scope.launch {
			val r = env.shell.run("am start -n ${Quote.arg("$pkg/$activity")}")
			if (!r.isSuccess) say("Could not open HMA-OSS")
		}
	}

	// --- Refresh fingerprint: the module's own updater, streamed.

	fun refreshFingerprint() {
		val ov = (_state.value.overview as? Loadable.Ready)?.value ?: return
		val s = ov.pif.state
		val id = s.moduleId
		val updater = s.entry.updater
		if (id == null || updater == null || s.status != ModuleStatus.ACTIVE) { say("Install Play Integrity Fork and reboot first"); return }
		if (!env.engine.supports(Capability.MODULE_ACTION)) { say("Not supported by this engine"); return }
		val command = try { fingerprintCommand(env.dataRoot, id, updater) } catch (e: IllegalArgumentException) { say("Unsafe updater settings"); return }
		val title = "Refresh fingerprint"
		_state.update { it.copy(page = HidePage.CONSOLE, console = ConsoleState(title, emptyList(), running = true, exitCode = null)) }
		consoleJob?.cancel()
		consoleJob = scope.launch {
			var code = -1
			try {
				env.shell.stream(command).collect { e ->
					when (e) {
						is ShellEvent.Line -> _state.update { it.copy(console = it.console?.copy(lines = it.console.lines + e.text)) }
						is ShellEvent.Exit -> code = e.code
					}
				}
			} catch (e: Exception) {
				_state.update { it.copy(console = it.console?.copy(lines = it.console.lines + "Stopped: ${e.message}")) }
			}
			_state.update { it.copy(console = it.console?.copy(running = false, exitCode = code)) }
			env.audit.append(AuditEntry(env.clockMillis(), "hide", "refresh-fingerprint", id, "", code == 0))
		}
	}

	override fun onCleared() { scope.cancel() }

	companion object {
		fun factory(env: HideEnvironment): ViewModelProvider.Factory = viewModelFactory { initializer { HideViewModel(env) } }

		private val simple = Regex("[A-Za-z0-9._-]+")

		/**
		 * The updater as one command: the module's script with its options (dropped when the module's
		 * skip flag file exists), then its `after` script so the change applies without a reboot.
		 */
		internal fun fingerprintCommand(dataRoot: String, moduleId: String, u: HideUpdater): String {
			Quote.moduleId(moduleId)
			require(simple.matches(u.script) && (u.after == null || simple.matches(u.after)) && (u.skipArgsFlag == null || simple.matches(u.skipArgsFlag)))
			require(u.args.all { Regex("-{1,2}[A-Za-z]+").matches(it) })
			val dir = Quote.path("$dataRoot/adb/modules/$moduleId")
			return buildString {
				appendLine("d=$dir")
				appendLine("args=${Quote.arg(u.args.joinToString(" "))}")
				u.skipArgsFlag?.let { appendLine("[ -e \"\$d/$it\" ] && args=''") }
				append("sh \"\$d/${u.script}\" \$args")
				u.after?.let { append(" && sh \"\$d/$it\"") }
				appendLine()
			}
		}
	}
}
