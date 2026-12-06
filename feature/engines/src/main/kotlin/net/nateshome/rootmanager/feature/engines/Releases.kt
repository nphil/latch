package net.nateshome.rootmanager.feature.engines

import net.nateshome.rootmanager.core.registry.VersionRange
import net.nateshome.rootmanager.core.registry.Versions

/** One downloadable file of a release. [digest] is GitHub's `sha256:<hex>` when it publishes one. */
data class ReleaseAsset(
	val name: String,
	val url: String,
	val sizeBytes: Long,
	val digest: String? = null
)

/**
 * Which releases the app offers. [STABLE] is the newest non-prerelease; [BETA] is the newest of all,
 * pre-releases included. There is no custom address: only the official repository's files are offered.
 */
enum class UpdateChannel { STABLE, BETA }

/** A published release with the one asset the app would download. Drafts never get here; pre-releases only on [UpdateChannel.BETA]. */
data class Release(
	val tag: String,
	val version: String,
	val title: String,
	val publishedAt: String,
	val notes: String,
	val asset: ReleaseAsset,
	val prerelease: Boolean = false
)

/** What the release list says, and how fresh that is. */
sealed interface Feed {
	/** Still being asked. */
	data object Checking : Feed

	/** Just fetched (or confirmed unchanged by the server). */
	data class Fresh(val releases: List<Release>, val fetchedAtMillis: Long) : Feed

	/** The server could not be reached; [releases] come from the last good answer. */
	data class Stale(val releases: List<Release>, val fetchedAtMillis: Long, val reason: String) : Feed

	/** Nothing to show: no network and nothing saved. */
	data class Offline(val reason: String) : Feed
}

val Feed.releases: List<Release>
	get() = when (this) {
		is Feed.Fresh -> releases
		is Feed.Stale -> releases
		else -> emptyList()
	}

/** The newest release (the list is sorted newest first), or null. */
val Feed.latest: Release? get() = releases.firstOrNull()

/** Where a version sits against the range this app was tested with. */
enum class TestedState { WITHIN, NEWER, OLDER, UNKNOWN }

object TestedRange {
	fun of(version: String, range: VersionRange): TestedState = when {
		version.isBlank() -> TestedState.UNKNOWN
		Versions.compare(version, range.min) < 0 -> TestedState.OLDER
		Versions.compare(version, range.max) > 0 -> TestedState.NEWER
		else -> TestedState.WITHIN
	}

	/** True when [latest] is strictly newer than [installed]. A missing installed version counts as nothing to compare. */
	fun isNewer(latest: String, installed: String): Boolean =
		installed.isNotBlank() && Versions.compare(latest, installed) > 0

	/** Words for the warning under a version that is out of range; null when in range or unknown. */
	fun warning(subject: String, version: String, range: VersionRange): String? = when (of(version, range)) {
		TestedState.NEWER -> "$subject $version is newer than the tested ${rangeText(range)}. It may not work as expected."
		TestedState.OLDER -> "$subject $version is older than the tested ${rangeText(range)}."
		else -> null
	}

	fun rangeText(range: VersionRange): String =
		if (range.min == range.max) range.min else "${range.min} to ${range.max}"
}
