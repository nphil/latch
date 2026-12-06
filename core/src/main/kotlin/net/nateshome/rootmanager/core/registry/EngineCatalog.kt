package net.nateshome.rootmanager.core.registry

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

enum class PluginKind {
    @SerialName("engine") ENGINE,
    @SerialName("framework") FRAMEWORK,
}

/** Inclusive tested version range, dotted numbers (`31.1`, `2.2`). */
@Serializable
data class VersionRange(val min: String, val max: String) {
    operator fun contains(version: String): Boolean =
        Versions.compare(version, min) >= 0 && Versions.compare(version, max) <= 0
}

/**
 * One tool the app knows how to update: where its releases are and which file to take.
 * An entry here does not mean an adapter exists; see [PluginRegistry].
 */
@Serializable
data class PluginEntry(
    val id: String,
    val kind: PluginKind,
    val name: String,
    /** GitHub `owner/name`. */
    val repo: String,
    val releasesUrl: String,
    /** Glob (`*` and `?`) for the release asset to download, for example `Magisk-v*.apk`. */
    val assetPattern: String,
    val tested: VersionRange,
    /** SHA-256 of the signing certificate to pin, lowercase hex, when known. */
    val signerSha256: String? = null,
) {
    fun matchesAsset(fileName: String): Boolean = Versions.globMatches(assetPattern, fileName)
}

/** Parsed `engines.json`. */
@Serializable
data class EngineCatalog(val schema: Int, val plugins: List<PluginEntry>) {
    fun entry(id: String): PluginEntry? = plugins.firstOrNull { it.id == id }

    companion object {
        const val SCHEMA = 1
        private val json = Json { ignoreUnknownKeys = true }

        /** Throws [SerializationException] on bad JSON or an unsupported schema. */
        fun parse(text: String): EngineCatalog {
            val catalog = json.decodeFromString(serializer(), text)
            if (catalog.schema != SCHEMA) throw SerializationException("Unsupported engines.json schema ${catalog.schema}")
            val ids = catalog.plugins.map { it.id }
            if (ids.size != ids.toSet().size) throw SerializationException("Duplicate plugin id")
            return catalog
        }

        /** Loads the catalog bundled with core. */
        fun bundled(): EngineCatalog {
            val stream = EngineCatalog::class.java.classLoader?.getResourceAsStream("engines.json")
                ?: throw IllegalStateException("engines.json missing from core resources")
            return parse(stream.use { it.readBytes().decodeToString() })
        }
    }
}

object Versions {
    /** Compares dotted numeric versions; leading `v` and any `-suffix` are ignored; missing parts are 0. */
    fun compare(a: String, b: String): Int {
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val c = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    private fun parts(v: String): List<Int> =
        v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

    /** Whole-string glob match with `*` (any run) and `?` (one char); everything else is literal. */
    fun globMatches(pattern: String, text: String): Boolean {
        val re = buildString {
            for (c in pattern) when (c) {
                '*' -> append(".*")
                '?' -> append('.')
                else -> append(Regex.escape(c.toString()))
            }
        }
        return Regex(re).matches(text)
    }
}
