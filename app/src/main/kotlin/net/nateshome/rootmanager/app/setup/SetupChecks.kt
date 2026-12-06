package net.nateshome.rootmanager.app.setup

import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.feature.ask.HelperState
import net.nateshome.rootmanager.feature.ask.HelperStatus

enum class CheckId { ROOT, HELPER_INSTALLED, HELPER_RUNNING, NOTIFICATIONS, AUTOSTART, POPUP, OVERLAY, BATTERY }

enum class CheckState { OK, MISSING, UNKNOWN }

/** What the button on a check does. */
enum class Fix {
	/** Nothing the app can do alone. */
	NONE,

	/** Ask the root manager for root again. */
	ASK_ROOT,

	/** Install the helper module (needs root). */
	INSTALL_HELPER,

	/** One tap: the app writes the setting through root, then reads it back. */
	ROOT_COMMAND,

	/** The Android permission prompt. */
	REQUEST_NOTIFICATIONS
}

data class SetupCheck(
	val id: CheckId,
	val title: String,
	val state: CheckState,
	val detail: String = "",
	val fix: Fix = Fix.NONE,
	/** A system settings page exists for this check, for when the one-tap fix is not possible. */
	val canOpenSettings: Boolean = false
) {
	val needsAttention: Boolean get() = state == CheckState.MISSING
}

/** Answers the checks that need the Android framework; a fake stands in for it in tests. */
interface DeviceFacts {
	val packageName: String

	/** Xiaomi, Redmi, POCO: the MIUI/HyperOS permission rows apply. */
	val isHyperOs: Boolean
	fun notificationsAllowed(): Boolean
	fun canDrawOverlays(): Boolean
	fun ignoresBatteryOptimizations(): Boolean
}

data class FixResult(val ok: Boolean, val message: String)

/** What an app-op reads as. */
enum class OpMode { ALLOW, DENY, DEFAULT, UNKNOWN }

/** The commands and readings of the one-tap HyperOS fixes. Every argument is quoted. */
object HyperOsOps {
	const val AUTOSTART = "10008"
	const val BACKGROUND_POPUP = "10021"
	const val OVERLAY = "SYSTEM_ALERT_WINDOW"
	const val RUN_IN_BACKGROUND = "RUN_ANY_IN_BACKGROUND"

	fun read(pkg: String, op: String): String = Quote.command("cmd", "appops", "get", pkg, op)
	fun allow(pkg: String, op: String): String = Quote.command("cmd", "appops", "set", pkg, op, "allow")
	fun whitelist(pkg: String): String = Quote.command("cmd", "deviceidle", "whitelist", "+$pkg")

	private val MODE = Regex("(?:^|[:;\\s])(allow|ignore|deny|errored|foreground|default)\\b", RegexOption.IGNORE_CASE)

	/**
	 * `MIUIOP(10008): ignore; rejectTime=0` or `SYSTEM_ALERT_WINDOW: allow`; "No operations." means
	 * nothing was ever set, so the line `Default mode: x` (when printed) decides.
	 */
	fun parse(lines: List<String>): OpMode {
		val text = lines.map { it.trim() }.filter { it.isNotEmpty() }
		val explicit = text.firstOrNull { it.contains(':') && !it.startsWith("Default mode", ignoreCase = true) && MODE.containsMatchIn(it) }
		val word = explicit?.let { MODE.find(it)?.groupValues?.get(1)?.lowercase() }
			?: text.firstOrNull { it.startsWith("Default mode", ignoreCase = true) }?.let { MODE.findAll(it).lastOrNull()?.groupValues?.get(1)?.lowercase() }
		return when {
			word == "allow" || word == "foreground" -> OpMode.ALLOW
			word == "ignore" || word == "deny" || word == "errored" -> OpMode.DENY
			word == "default" -> OpMode.DEFAULT
			text.any { it.startsWith("No operations", ignoreCase = true) } -> OpMode.DEFAULT
			else -> OpMode.UNKNOWN
		}
	}
}

/**
 * Looks at what the app needs to work all the time: root, the helper module and, on HyperOS, the
 * permissions the system kills background apps without. The fixes write through [shell] and read
 * the setting back, so "Fixed" is only said when the system now reports it.
 */
class SetupChecker(
	private val shell: RootShell,
	private val facts: DeviceFacts,
	private val helperStatus: suspend () -> Outcome<HelperStatus>,
	private val askForRoot: suspend () -> Boolean = { shell.isRootAvailable() }
) {
	suspend fun run(): List<SetupCheck> {
		val root = shell.isRootAvailable()
		return buildList {
			add(rootCheck(root))
			addAll(helperChecks(root))
			add(notifications())
			if (facts.isHyperOs) {
				add(opCheck(CheckId.AUTOSTART, "Autostart", HyperOsOps.AUTOSTART, root))
				add(opCheck(CheckId.POPUP, "Pop-ups while in background", HyperOsOps.BACKGROUND_POPUP, root))
			}
			add(overlay(root))
			add(battery(root))
		}
	}

	private fun rootCheck(root: Boolean) = if (root) {
		SetupCheck(CheckId.ROOT, "Root access", CheckState.OK, "Granted")
	} else {
		SetupCheck(CheckId.ROOT, "Root access", CheckState.MISSING, "Not granted. Allow this app in your root manager.", Fix.ASK_ROOT)
	}

	private suspend fun helperChecks(root: Boolean): List<SetupCheck> {
		if (!root) {
			return listOf(
				SetupCheck(CheckId.HELPER_INSTALLED, "Helper module", CheckState.UNKNOWN, "Needs root"),
				SetupCheck(CheckId.HELPER_RUNNING, "Helper running", CheckState.UNKNOWN, "Needs root")
			)
		}
		val status = helperStatus()
		val installed = when (val s = status.getOrNull()) {
			HelperStatus.CURRENT -> SetupCheck(CheckId.HELPER_INSTALLED, "Helper module", CheckState.OK, "Installed")
			HelperStatus.OUTDATED -> SetupCheck(CheckId.HELPER_INSTALLED, "Helper module", CheckState.MISSING, "A newer helper is bundled", Fix.INSTALL_HELPER)
			HelperStatus.NOT_INSTALLED -> SetupCheck(CheckId.HELPER_INSTALLED, "Helper module", CheckState.MISSING, "Not installed", Fix.INSTALL_HELPER)
			null -> SetupCheck(CheckId.HELPER_INSTALLED, "Helper module", CheckState.UNKNOWN, "Could not be read")
		}
		val running = if (status.getOrNull() == HelperStatus.NOT_INSTALLED) {
			SetupCheck(CheckId.HELPER_RUNNING, "Helper running", CheckState.MISSING, "Install the helper first")
		} else {
			val up = shell.run(RUNNING_COMMAND).isSuccess
			if (up) SetupCheck(CheckId.HELPER_RUNNING, "Helper running", CheckState.OK, "Watching for root requests")
			else SetupCheck(CheckId.HELPER_RUNNING, "Helper running", CheckState.MISSING, "Starts at the next boot after installing or updating")
		}
		return listOf(installed, running)
	}

	private fun notifications() = if (facts.notificationsAllowed()) {
		SetupCheck(CheckId.NOTIFICATIONS, "Notifications", CheckState.OK, "Allowed")
	} else {
		SetupCheck(CheckId.NOTIFICATIONS, "Notifications", CheckState.MISSING, "Needed to show the Ask window while the screen is on another app", Fix.REQUEST_NOTIFICATIONS, canOpenSettings = true)
	}

	private suspend fun opCheck(id: CheckId, title: String, op: String, root: Boolean): SetupCheck {
		if (!root) return SetupCheck(id, title, CheckState.UNKNOWN, "Needs root", canOpenSettings = true)
		return when (HyperOsOps.parse(shell.run(HyperOsOps.read(facts.packageName, op)).stdout)) {
			OpMode.ALLOW -> SetupCheck(id, title, CheckState.OK, "Allowed", canOpenSettings = true)
			OpMode.UNKNOWN -> SetupCheck(id, title, CheckState.UNKNOWN, "The system did not say", Fix.ROOT_COMMAND, canOpenSettings = true)
			else -> SetupCheck(id, title, CheckState.MISSING, "Blocked: the Ask window may not appear", Fix.ROOT_COMMAND, canOpenSettings = true)
		}
	}

	private fun overlay(root: Boolean): SetupCheck = if (facts.canDrawOverlays()) {
		SetupCheck(CheckId.OVERLAY, "Display over other apps", CheckState.OK, "Allowed", canOpenSettings = true)
	} else {
		SetupCheck(CheckId.OVERLAY, "Display over other apps", CheckState.MISSING, "Needed for the Ask window", if (root) Fix.ROOT_COMMAND else Fix.NONE, canOpenSettings = true)
	}

	private fun battery(root: Boolean): SetupCheck = if (facts.ignoresBatteryOptimizations()) {
		SetupCheck(CheckId.BATTERY, "Battery: no restrictions", CheckState.OK, "Unrestricted", canOpenSettings = true)
	} else {
		SetupCheck(CheckId.BATTERY, "Battery: no restrictions", CheckState.MISSING, "The system may stop this app in the background", if (root) Fix.ROOT_COMMAND else Fix.NONE, canOpenSettings = true)
	}

	/** Applies the one-tap fix of [id] and says what the system reports afterwards. */
	suspend fun fix(id: CheckId): FixResult {
		val pkg = facts.packageName
		return when (id) {
			CheckId.AUTOSTART -> setOp(pkg, HyperOsOps.AUTOSTART) { HyperOsOps.parse(shell.run(HyperOsOps.read(pkg, HyperOsOps.AUTOSTART)).stdout) == OpMode.ALLOW }
			CheckId.POPUP -> setOp(pkg, HyperOsOps.BACKGROUND_POPUP) { HyperOsOps.parse(shell.run(HyperOsOps.read(pkg, HyperOsOps.BACKGROUND_POPUP)).stdout) == OpMode.ALLOW }
			CheckId.OVERLAY -> setOp(pkg, HyperOsOps.OVERLAY) { facts.canDrawOverlays() }
			CheckId.BATTERY -> {
				shell.run(HyperOsOps.allow(pkg, HyperOsOps.RUN_IN_BACKGROUND))
				val result = shell.run(HyperOsOps.whitelist(pkg))
				verdict(result.isSuccess && facts.ignoresBatteryOptimizations(), result.err)
			}
			CheckId.ROOT -> {
				val granted = askForRoot()
				FixResult(granted, if (granted) "Root access granted" else "Root access is still not granted")
			}
			else -> FixResult(false, "No one-tap fix for this check")
		}
	}

	private suspend fun setOp(pkg: String, op: String, stuck: suspend () -> Boolean): FixResult {
		val result = shell.run(HyperOsOps.allow(pkg, op))
		return verdict(result.isSuccess && stuck(), result.err)
	}

	private fun verdict(stuck: Boolean, error: String): FixResult =
		if (stuck) FixResult(true, "Fixed")
		else FixResult(false, "The system did not keep the change${if (error.isBlank()) "" else ": ${error.lineSequence().first()}"}. Open the settings page instead.")

	private companion object {
		/** The bracket keeps pgrep from matching its own command line. */
		val RUNNING_COMMAND = "pgrep -f '[${HelperState.MODULE_ID.first()}]${HelperState.MODULE_ID.drop(1)}/service.sh'"
	}
}
