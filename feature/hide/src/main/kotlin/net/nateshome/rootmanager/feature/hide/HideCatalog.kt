package net.nateshome.rootmanager.feature.hide

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.nateshome.rootmanager.core.registry.Versions
import net.nateshome.rootmanager.core.shell.Quote

/**
 * A module's own "make a new fingerprint" script. [skipArgsFlag] is a file in the module folder
 * that, when present, drops [args] (PlayIntegrityFork's `skipmatchdevice`); [after] runs last.
 */
@Serializable
data class HideUpdater(
	val script: String,
	val args: List<String> = emptyList(),
	val skipArgsFlag: String? = null,
	val after: String? = null
)

/** One hiding module this app knows. [moduleIds] are every id it has shipped under. */
@Serializable
data class HideModuleEntry(
	val key: String,
	val name: String,
	val moduleIds: List<String>,
	val repo: String,
	val releasesUrl: String,
	val assetPattern: String,
	/** The newest version this app was checked against. */
	val tested: String,
	val managerPackage: String? = null,
	val managerActivity: String? = null,
	/** HMA-OSS only: the config layout this app knows how to edit. */
	val testedConfigVersion: Int? = null,
	val updater: HideUpdater? = null
) {
	fun matchesAsset(fileName: String) = Versions.globMatches(assetPattern, fileName)
}

/** Parsed `hide.json`, the hiding modules. Kept apart from `engines.json` on purpose. */
@Serializable
data class HideCatalog(val schema: Int, val modules: List<HideModuleEntry>) {
	fun entry(key: String): HideModuleEntry? = modules.firstOrNull { it.key == key }

	companion object {
		const val SCHEMA = 1
		const val HMA = "hma"
		const val PIF = "pif"
		private val json = Json { ignoreUnknownKeys = true }

		fun parse(text: String): HideCatalog {
			val c = json.decodeFromString(serializer(), text)
			if (c.schema != SCHEMA) throw SerializationException("Unsupported hide.json schema ${c.schema}")
			if (c.modules.map { it.key }.toSet().size != c.modules.size) throw SerializationException("Duplicate module key")
			for (m in c.modules) {
				if (m.moduleIds.isEmpty() || !m.moduleIds.all(Quote::isValidModuleId)) throw SerializationException("Bad module id in ${m.key}")
				if (!m.releasesUrl.startsWith("https://api.github.com/repos/${m.repo}/")) throw SerializationException("Release address of ${m.key} is not its own repository")
			}
			return c
		}

		fun bundled(): HideCatalog {
			val stream = HideCatalog::class.java.classLoader?.getResourceAsStream("hide.json")
				?: throw IllegalStateException("hide.json missing from the hide resources")
			return parse(stream.use { it.readBytes().decodeToString() })
		}
	}
}

/** Version numbers as these projects write them: `oss-179`, `v19`, `2.2`. Digits from the first digit on. */
internal object HideVersions {
	private val number = Regex("""\d+(\.\d+)*""")

	fun parts(version: String): List<Int>? =
		number.find(version)?.value?.split('.')?.map { it.toIntOrNull() ?: return null }

	/** Positive when [a] is newer than [b]; null when either has no number. */
	fun compare(a: String, b: String): Int? {
		val pa = parts(a) ?: return null
		val pb = parts(b) ?: return null
		for (i in 0 until maxOf(pa.size, pb.size)) {
			val c = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
			if (c != 0) return c
		}
		return 0
	}

	fun isNewer(latest: String, installed: String): Boolean = (compare(latest, installed) ?: 0) > 0
}
