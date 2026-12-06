package net.nateshome.rootmanager.feature.discover

import android.os.Build

/** This device, for the "will it work here" checks. */
data class DeviceInfo(val model: String, val abis: List<String>, val sdk: Int) {
	companion object {
		fun current() = DeviceInfo(Build.MODEL.orEmpty(), Build.SUPPORTED_ABIS.toList(), Build.VERSION.SDK_INT)
	}
}

/** The root tool the module would install into. [platform] is the key MMRL uses (`magisk`, `kernelsu`...). */
data class RootInfo(
	val platform: String = "magisk",
	val version: String = "",
	val versionCode: Int = -1,
	val installed: Boolean = true
)

/** Something that makes a module a poor fit here. The user is warned and may go on (MM-18). */
sealed interface CompatIssue {
	val text: String

	data object NoRoot : CompatIssue {
		override val text = "Root is not installed"
	}

	data class RootTooOld(val min: Long, val have: Int) : CompatIssue {
		override val text = if (min < 0) "Not supported by this root tool" else "Needs root version $min or newer (this is $have)"
	}

	data class RootConstraint(val constraint: String, val have: String) : CompatIssue {
		override val text = "Needs root $constraint (this is $have)"
	}

	data class DeviceNotListed(val model: String, val supported: List<String>) : CompatIssue {
		override val text = "Made for ${supported.joinToString(", ")}, not $model"
	}

	data class ArchNotListed(val supported: List<String>, val have: String) : CompatIssue {
		override val text = "Made for ${supported.joinToString(", ")}, not $have"
	}

	data class AndroidTooOld(val minApi: Int, val have: Int) : CompatIssue {
		override val text = "Needs Android ${androidName(minApi)} or newer"
	}

	data class AndroidTooNew(val maxApi: Int, val have: Int) : CompatIssue {
		override val text = "Made for Android ${androidName(maxApi)} and older"
	}

	data class Deprecated(val message: String) : CompatIssue {
		override val text = message.ifBlank { "Deprecated" }
	}
}

/** A module this one needs, and whether it is installed (MM-19). */
data class Requirement(val id: String, val installed: Boolean)

data class CompatReport(val issues: List<CompatIssue>, val requirements: List<Requirement>) {
	val hasIssues: Boolean get() = issues.isNotEmpty()
	val missing: List<Requirement> get() = requirements.filter { !it.installed }
}

object Compat {
	/** Checks [module] against this device and root tool; [installedIds] are the installed module ids. */
	fun check(module: OnlineModule, device: DeviceInfo, root: RootInfo, installedIds: Set<String>): CompatReport {
		val req = module.requirements(root.platform)
		val issues = buildList {
			if (!root.installed) add(CompatIssue.NoRoot)
			val min = req.min
			if (root.installed && min != null && (min < 0 || root.versionCode < min)) add(CompatIssue.RootTooOld(min, root.versionCode))
			val constraint = module.root?.get(root.platform)
			if (root.installed && min == null && !constraint.isNullOrBlank() && VersionConstraint.satisfies(root.version, constraint) == false) {
				add(CompatIssue.RootConstraint(constraint.trim(), root.version))
			}
			val devices = req.devices.orEmpty()
			if (devices.isNotEmpty() && devices.none { it.equals(device.model, ignoreCase = true) }) {
				add(CompatIssue.DeviceNotListed(device.model, devices))
			}
			val arch = req.arch.orEmpty()
			val primary = device.abis.firstOrNull().orEmpty()
			if (arch.isNotEmpty() && arch.none { it.equals(primary, ignoreCase = true) }) add(CompatIssue.ArchNotListed(arch, primary))
			module.minApi?.let { if (device.sdk < it) add(CompatIssue.AndroidTooOld(it, device.sdk)) }
			module.maxApi?.let { if (device.sdk > it) add(CompatIssue.AndroidTooNew(it, device.sdk)) }
			module.note?.takeIf { it.isDeprecated }?.let { add(CompatIssue.Deprecated(it.message.orEmpty())) }
		}
		val requirements = req.require.orEmpty().filter { it.isNotBlank() }.distinct().map { Requirement(it, it in installedIds) }
		return CompatReport(issues, requirements)
	}
}

/** Android API level to the release number people know ("34" is "14"). */
fun androidName(api: Int): String = when (api) {
	29 -> "10"
	30 -> "11"
	31 -> "12"
	32 -> "12L"
	33 -> "13"
	34 -> "14"
	35 -> "15"
	36 -> "16"
	37 -> "17"
	else -> "API $api"
}

object VersionConstraint {
	private val term = Regex("(>=|<=|==|!=|>|<|=)\\s*v?([0-9][0-9.]*)")

	/** `v31.1-beta` to [31, 1]; null when there is no number. */
	fun parseVersion(text: String): List<Int>? {
		val head = text.trim().removePrefix("v").takeWhile { it.isDigit() || it == '.' }.trim('.')
		if (head.isEmpty()) return null
		val parts = head.split('.').map { it.toIntOrNull() ?: return null }
		return parts
	}

	fun compare(a: List<Int>, b: List<Int>): Int {
		for (i in 0 until maxOf(a.size, b.size)) {
			val c = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
			if (c != 0) return c
		}
		return 0
	}

	/** True or false when [constraint] (`>= 24.0`, `>= 24 < 30`) can be judged against [version]; null when it cannot. */
	fun satisfies(version: String, constraint: String): Boolean? {
		val have = parseVersion(version) ?: return null
		val terms = term.findAll(constraint).toList()
		if (terms.isEmpty()) return null
		return terms.all { m ->
			val want = parseVersion(m.groupValues[2]) ?: return null
			val c = compare(have, want)
			when (m.groupValues[1]) {
				">=" -> c >= 0
				">" -> c > 0
				"<=" -> c <= 0
				"<" -> c < 0
				"==", "=" -> c == 0
				else -> c != 0
			}
		}
	}
}
