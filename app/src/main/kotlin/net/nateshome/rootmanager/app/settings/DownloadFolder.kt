package net.nateshome.rootmanager.app.settings

import android.net.Uri
import android.provider.DocumentsContract

/** The download-folder setting: empty means the Downloads folder, otherwise a folder the user picked (a `content://` tree). */
object DownloadFolder {
	const val DEFAULT_LABEL = "Downloads"

	fun isValid(value: String): Boolean = value.isEmpty() || (value.startsWith("content://") && '\n' !in value && '\r' !in value)

	/** Short words for the folder: `Documents/Patched` for `primary:Documents/Patched`. */
	fun label(value: String): String {
		if (value.isEmpty()) return DEFAULT_LABEL
		val id = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(value)) }.getOrNull() ?: return value
		val path = id.substringAfter(':', "")
		return path.ifEmpty { if (id.startsWith("primary")) "Internal storage" else id }
	}
}

/** Names for exported files. */
object ExportNames {
	/**
	 * With [randomize] the last `_<stamp>` part of [name] (before the extension) becomes [token], so
	 * `magisk_patched-31.1_20261206.img` turns into `magisk_patched-31.1_k3x9q2ab.img`.
	 */
	fun apply(name: String, randomize: Boolean, token: () -> String): String {
		if (!randomize) return name
		val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
		val stem = name.substring(0, dot)
		val cut = stem.lastIndexOf('_').takeIf { it > 0 } ?: stem.length
		return stem.substring(0, cut) + "_" + token() + name.substring(dot)
	}
}
