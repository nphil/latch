package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.apps.CommandPreview

/**
 * The line "Started by: ..." in the Ask window. The text comes from a root shell script through an
 * intent extra, so it is treated as untrusted: control and invisible formatting characters are
 * replaced, secrets are hidden again, and the length is cut.
 */
object RequesterPreview {
	const val MAX_CHARS = 60

	/** A displayable preview of [raw], or null when there is nothing to show. */
	fun clean(raw: String?): String? {
		if (raw == null) return null
		val text = CommandPreview.redact(raw.take(RAW_LIMIT)).trimEnd('\uFFFD', ' ')
		if (text.isEmpty()) return null
		return if (text.length > MAX_CHARS) text.take(MAX_CHARS - 1) + "\u2026" else text
	}

	private const val RAW_LIMIT = 400
}
