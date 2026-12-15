package net.nateshome.rootmanager.feature.discover

import net.nateshome.rootmanager.core.parse.ModuleProp
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/** What a module zip says about itself in its root `module.prop`. [versionCode] is null when it is missing or not a number. */
internal data class ZipIdentity(val id: String, val version: String, val versionCode: Long?)

/**
 * Reads a downloaded module zip's own `module.prop` before anything is installed. A catalogue entry is
 * only a claim about the zip; this is the zip's own word. Nothing is extracted.
 */
internal object ZipInspect {
	private const val MAX_PROP_BYTES = 64 * 1024

	/** The identity in [file], or null when there is no `module.prop` at the root or the zip cannot be read. */
	fun identity(file: File): ZipIdentity? {
		try {
			ZipFile(file).use { zip ->
				val entry = zip.getEntry("module.prop") ?: return null
				if (entry.isDirectory || entry.size > MAX_PROP_BYTES) return null
				// InputStream.readNBytes needs API 33; min is 29.
				val text = zip.getInputStream(entry).use { input ->
					val buf = ByteArray(MAX_PROP_BYTES + 1)
					var n = 0
					while (n < buf.size) {
						val r = input.read(buf, n, buf.size - n)
						if (r < 0) break
						n += r
					}
					buf.copyOf(n)
				}
				if (text.size > MAX_PROP_BYTES) return null
				val props = ModuleProp.parse(text.toString(Charsets.UTF_8))
				return ZipIdentity(props["id"].orEmpty(), props["version"].orEmpty(), props["versionCode"]?.toLongOrNull())
			}
		} catch (e: IOException) {
			return null
		} catch (e: IllegalArgumentException) {
			return null
		}
	}

	/**
	 * Why [zip] must not be installed as module [id], or null when it may. A zip that names another module
	 * would install that module instead. When [installedCode] is given (an update), a zip that holds nothing
	 * newer than the installed version would change nothing, or roll the module back.
	 */
	fun refusal(zip: ZipIdentity?, id: String, installedCode: Int? = null): String? {
		if (zip == null) return null
		if (zip.id.isNotBlank() && zip.id != id) return "This zip is for the module \"${zip.id}\", not \"$id\""
		val code = zip.versionCode
		if (installedCode != null && installedCode >= 0 && code != null && code <= installedCode) {
			return "The download says it is ${zip.version.ifBlank { code.toString() }}, which is not newer than what is installed"
		}
		return null
	}
}
