package net.nateshome.rootmanager.feature.hide

import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.ui.components.StatusKind

/** What the check of one app starts from, all read from this device. */
data class SelfTestInput(
	val app: AppInfo,
	val denyListSupported: Boolean,
	/** On the DenyList with every process. */
	val denyListed: Boolean,
	val denyEnforced: Boolean,
	val zygisk: Boolean,
	val hmaInstalled: Boolean,
	/** The app's rule in HMA-OSS, or null when its settings cannot be read. */
	val hmaRule: HmaRule?,
	/** The root tools HMA-OSS hides from this app (empty unless it has this app's rule). */
	val hiddenPackages: Set<String>,
	/** Installed packages that give root away. */
	val rootPackages: Set<String>,
	val pifActive: Boolean,
	val props: Map<String, String>
)

/** One line of the check: [kind] says whether the app could still see it. */
data class Finding(val kind: StatusKind, val title: String, val detail: String)

/**
 * "Check an app": what an app could still see, worked out from this device's settings. It is a
 * reading of the settings, not a detection run: the detector apps linked next to it do the real test.
 */
object SelfTest {
	val PROPS = listOf("ro.boot.verifiedbootstate", "ro.boot.flash.locked", "ro.boot.vbmeta.device_state")

	fun evaluate(i: SelfTestInput): List<Finding> = listOf(denyList(i), appList(i), rootApps(i), su(i), zygisk(i), bootloader(i))

	/** Findings the app could still act on: anything that is not Ok, Off or plain information. */
	fun problems(findings: List<Finding>): Int = findings.count { it.kind == StatusKind.Bad || it.kind == StatusKind.Warn }

	private fun hidden(i: SelfTestInput) = i.denyListed && i.denyEnforced

	private fun denyList(i: SelfTestInput) = when {
		!i.denyListSupported -> Finding(StatusKind.Off, "Magisk traces", "This engine has no DenyList")
		hidden(i) -> Finding(StatusKind.Ok, "Magisk traces", "On the DenyList with Enforce on: Magisk is kept out of this app")
		i.denyListed -> Finding(StatusKind.Warn, "Magisk traces", "On the DenyList, but Enforce is off, so nothing is hidden yet. Turn Enforce on")
		else -> Finding(StatusKind.Bad, "Magisk traces", "Not on the DenyList: it can see Magisk and su")
	}

	private fun appList(i: SelfTestInput) = when {
		!i.hmaInstalled -> Finding(StatusKind.Bad, "App list", "HMA-OSS is not installed: it can list every app on the device")
		i.hmaRule == null -> Finding(StatusKind.Warn, "App list", "HMA-OSS is not running or its settings cannot be read, so its rule for this app is unknown")
		i.hmaRule == HmaRule.HIDDEN -> Finding(StatusKind.Ok, "App list", "HMA-OSS hides the root apps from it")
		i.hmaRule == HmaRule.CUSTOM -> Finding(StatusKind.Info, "App list", "It has its own rule in HMA-OSS. Check what that rule hides")
		else -> Finding(StatusKind.Bad, "App list", "No HMA-OSS rule: it can see every installed app")
	}

	private fun rootApps(i: SelfTestInput): Finding {
		if (i.hmaRule == HmaRule.CUSTOM) return Finding(StatusKind.Info, "Root apps", "Depends on its own HMA-OSS rule")
		val visible = (i.rootPackages - i.hiddenPackages).sorted()
		if (visible.isEmpty()) return Finding(StatusKind.Ok, "Root apps", "None visible")
		val shown = visible.take(4).joinToString(", ")
		return Finding(StatusKind.Bad, "Root apps", "Visible: $shown" + if (visible.size > 4) " and ${visible.size - 4} more" else "")
	}

	private fun su(i: SelfTestInput) =
		if (hidden(i)) Finding(StatusKind.Ok, "su command", "Not reachable from this app")
		else Finding(StatusKind.Bad, "su command", "The su command can be found and run from this app")

	private fun zygisk(i: SelfTestInput) = when {
		!i.zygisk -> Finding(StatusKind.Ok, "Zygisk", "Off. Zygisk lets modules run inside apps")
		hidden(i) -> Finding(StatusKind.Ok, "Zygisk", "On, but unloaded from this app")
		else -> Finding(StatusKind.Warn, "Zygisk", "On, and running inside this app. Zygisk lets modules run inside apps")
	}

	private fun bootloader(i: SelfTestInput): Finding {
		val state = i.props["ro.boot.verifiedbootstate"].orEmpty()
		val locked = i.props["ro.boot.flash.locked"].orEmpty()
		val device = i.props["ro.boot.vbmeta.device_state"].orEmpty()
		val read = listOf("verifiedbootstate" to state, "flash.locked" to locked, "device_state" to device)
			.filter { it.second.isNotEmpty() }.joinToString(", ") { "${it.first} ${it.second}" }
		return when {
			read.isEmpty() -> Finding(StatusKind.Info, "Bootloader", "Could not be read")
			state == "orange" || locked == "0" || device == "unlocked" ->
				Finding(StatusKind.Warn, "Bootloader", "Looks unlocked ($read). Apps that check will see it. Play Integrity: basic verdict at best")
			i.pifActive -> Finding(StatusKind.Info, "Bootloader", "Reads locked ($read), but Play Integrity Fork sets these values, so it proves nothing")
			else -> Finding(StatusKind.Ok, "Bootloader", "Reads locked ($read)")
		}
	}
}

/** Places to run a real detector, linked out. Not bundled. */
data class Detector(val name: String, val about: String, val url: String)

val Detectors = listOf(
	Detector("Native Root Detector", "Looks for root the way apps do", "https://github.com/reveny/Android-Native-Root-Detector"),
	Detector("Duck Detector", "Many root and tamper checks in one app", "https://github.com/eltavine/Duck-Detector-Refactoring"),
	Detector("Play Integrity API Checker", "Shows the verdict Google gives", "https://play.google.com/store/apps/details?id=gr.nikolasspyr.integritycheck")
)
