package net.nateshome.rootmanager.app.home

import kotlinx.serialization.Serializable
import net.nateshome.rootmanager.app.setup.CheckId
import net.nateshome.rootmanager.app.setup.CheckState
import net.nateshome.rootmanager.app.setup.SetupCheck
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.engine.GrantCounts
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.Update
import net.nateshome.rootmanager.core.xposed.FrameworkStatus
import androidx.compose.ui.graphics.vector.ImageVector
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.icons.AppIcons

/** Where a "needs attention" row leads. */
enum class AttentionAction { OPEN_ENGINES, OPEN_UPDATES, OPEN_SETUP, REBOOT }

@Serializable
data class Attention(val kind: StatusKind, val title: String, val action: AttentionAction)

/**
 * Everything Home shows, as core models. [framework] is null when no Xposed framework is running.
 * [rootGranted] is false when the root manager refused this app, so [engine] could not be read.
 */
data class HomeData(
	val engineName: String,
	val engine: EngineStatus,
	val engineUpdate: Update?,
	val capabilities: Set<Capability>,
	val frameworkName: String,
	val framework: FrameworkStatus?,
	val modules: List<Module>,
	val moduleUpdateCount: Int,
	/** Counts at read time; null when the policy table could not be read, which is not the same as "no app has asked". */
	val grantCounts: GrantCounts?,
	/** Modules whose Xposed scope hooks this app, which would let them use its root. Empty when none (or unreadable). */
	val managerHooks: List<String> = emptyList(),
	val appVersion: String,
	val attention: List<Attention> = emptyList(),
	val rootGranted: Boolean = true
)

/** The parts of Home that arrive on their own; each one may still be missing when the screen first draws (first run only). */
enum class HomeSection { ENGINE, FRAMEWORK, MODULES, GRANTS }

/**
 * What is going on behind the data Home shows. [refreshing] draws the thin progress line under the header.
 * [pending] are the parts with no value at all yet (nothing saved from an earlier run): those draw as placeholders.
 */
data class HomeProgress(val refreshing: Boolean = false, val pending: Set<HomeSection> = emptySet())

object HomeAttention {
	/** The rows of the needs-attention list, most urgent first. Empty when all is well. */
	fun build(
		engineName: String,
		rootGranted: Boolean,
		engineUpdate: Update?,
		moduleUpdateCount: Int,
		modules: List<Module>,
		checks: List<SetupCheck>,
		rebootPending: Boolean = false
	): List<Attention> = buildList {
		if (!rootGranted) add(Attention(StatusKind.Bad, "Root access not granted", AttentionAction.OPEN_SETUP))
		if (rootGranted && (rebootPending || modules.any { it.pendingRemove || it.pendingUpdate })) {
			add(Attention(StatusKind.Warn, "Reboot to apply", AttentionAction.REBOOT))
		}
		val helper = checks.filter { it.id == CheckId.HELPER_INSTALLED || it.id == CheckId.HELPER_RUNNING }
		helper.firstOrNull { it.state == CheckState.MISSING }?.let {
			val title = if (it.id == CheckId.HELPER_INSTALLED) "Helper module needs installing" else "Helper module is not running"
			add(Attention(StatusKind.Warn, title, AttentionAction.OPEN_SETUP))
		}
		val permissions = checks.count { it.needsAttention && it.id !in setOf(CheckId.ROOT, CheckId.HELPER_INSTALLED, CheckId.HELPER_RUNNING) }
		if (permissions > 0) {
			add(Attention(StatusKind.Warn, if (permissions == 1) "1 permission missing" else "$permissions permissions missing", AttentionAction.OPEN_SETUP))
		}
		if (engineUpdate != null) add(Attention(StatusKind.Info, "$engineName ${engineUpdate.latest} is available", AttentionAction.OPEN_ENGINES))
		if (moduleUpdateCount > 0) {
			add(Attention(StatusKind.Info, if (moduleUpdateCount == 1) "1 module update" else "$moduleUpdateCount module updates", AttentionAction.OPEN_UPDATES))
		}
	}
}

/** The reboot targets Home offers, in order, with the words for each. EDL and download mode are not offered (decision D12). */
data class RebootOption(val target: RebootTarget, val label: String, val effect: String, val glyph: ImageVector)

object RebootOptions {
	fun forEngine(capabilities: Set<Capability>): List<RebootOption> = buildList {
		add(RebootOption(RebootTarget.SYSTEM, "Reboot", "Restarts the device.", AppIcons.Power))
		if (Capability.REBOOT_SOFT in capabilities) add(RebootOption(RebootTarget.SOFT, "Soft reboot", "Restarts the system, not the whole device.", AppIcons.Refresh))
		add(RebootOption(RebootTarget.RECOVERY, "Recovery", "Restarts into recovery.", AppIcons.Settings))
		add(RebootOption(RebootTarget.BOOTLOADER, "Bootloader", "Restarts into the bootloader.", AppIcons.Download))
		if (Capability.REBOOT_SAFE_MODE in capabilities) add(RebootOption(RebootTarget.SAFE_MODE, "Safe mode", "Restarts with modules and hooks off.", AppIcons.Warning))
	}
}
