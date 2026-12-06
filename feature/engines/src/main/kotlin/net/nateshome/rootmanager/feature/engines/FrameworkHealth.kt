package net.nateshome.rootmanager.feature.engines

import net.nateshome.rootmanager.core.shell.RootShell

enum class SelinuxMode { ENFORCING, PERMISSIVE, DISABLED, UNKNOWN }

/** One thing wrong with the framework, in words. [severe]: modules may stop working (otherwise a caution). */
data class HealthIssue(val severe: Boolean, val text: String)

/**
 * What the Vector manager's status page checks on the device: the SELinux mode, and whether the
 * dex optimizer wrapper is in place. The wrapper only matters when the system property that turns
 * inlining off is not carrying the same job, so [wrapperBroken] needs both (the manager's own rule).
 */
data class FrameworkHealth(val selinux: SelinuxMode, val wrapperMounted: Boolean, val inliningDisabled: Boolean) {
	val wrapperBroken: Boolean get() = !wrapperMounted && !inliningDisabled

	fun issues(): List<HealthIssue> = buildList {
		if (wrapperBroken) {
			add(HealthIssue(true, "Dex optimizer wrapper unavailable. Some system properties were removed or changed. Modules may stop applying after an app updates."))
		}
		if (selinux == SelinuxMode.PERMISSIVE) {
			add(HealthIssue(false, "SELinux is permissive, so the framework switches its dex optimizer wrapper off."))
		}
		if (selinux == SelinuxMode.DISABLED) {
			add(HealthIssue(true, "SELinux is disabled. The framework needs it enforcing."))
		}
	}
}

/**
 * Reads [FrameworkHealth] with one root command. The daemon keeps the wrapper's state in memory and
 * does not publish it, so this reads what the daemon itself compares: a bind mount of the wrapper
 * over the runtime's `dex2oat` in the init mount table, and the `dalvik.vm.dex2oat-flags` property.
 */
class ShellHealthProbe(private val shell: RootShell) {
	suspend fun read(): FrameworkHealth? {
		val r = shell.run(COMMAND)
		return if (r.isSuccess) parse(r.stdout) else null
	}

	companion object {
		internal const val COMMAND =
			"echo \"selinux=\$(getenforce 2>/dev/null)\"; " +
				"echo \"flags=\$(getprop dalvik.vm.dex2oat-flags 2>/dev/null)\"; " +
				"if grep -Eq ' /apex/com\\.android\\.(art|runtime)/bin/dex2oat[0-9a-z]* ' /proc/1/mountinfo 2>/dev/null; " +
				"then echo wrapper=mounted; else echo wrapper=none; fi"

		/** Null when the output lacks the wrapper line (the command did not really run). */
		fun parse(lines: List<String>): FrameworkHealth? {
			val values = lines.mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1).trim() } }.toMap()
			val wrapper = values["wrapper"] ?: return null
			val mode = when (values["selinux"]?.lowercase()) {
				"enforcing" -> SelinuxMode.ENFORCING
				"permissive" -> SelinuxMode.PERMISSIVE
				"disabled" -> SelinuxMode.DISABLED
				else -> SelinuxMode.UNKNOWN
			}
			return FrameworkHealth(mode, wrapper == "mounted", values["flags"].orEmpty().contains("--inline-max-code-units=0"))
		}
	}
}
