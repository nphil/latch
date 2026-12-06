package net.nateshome.rootmanager.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.app.settings.DownloadFolder
import net.nateshome.rootmanager.app.settings.ExportNames
import net.nateshome.rootmanager.feature.engines.ImageExporter
import java.io.File

/**
 * Hands patched images to the user: into the folder picked in Settings, else the Downloads
 * folder (MediaStore). Never replaces a file: the system picks a free name when it is taken.
 * Root writes only to [stagingDir], which is private to this app.
 */
class AndroidImageExporter(
	private val context: Context,
	private val folder: () -> String,
	private val randomize: () -> Boolean,
	private val token: () -> String
) : ImageExporter {
	override val stagingDir: File = File(context.filesDir, "exports").apply { mkdirs() }

	override suspend fun export(file: File, displayName: String): String? = withContext(Dispatchers.IO) {
		val name = ExportNames.apply(displayName, randomize(), token)
		val chosen = folder()
		val tree = chosen.takeIf { it.isNotEmpty() }?.let { runCatching { toTree(Uri.parse(it), file, name) }.getOrDefault(false) } == true
		when {
			tree -> DownloadFolder.label(chosen)
			toDownloads(file, name) -> DownloadFolder.DEFAULT_LABEL
			else -> null
		}
	}

	private fun toTree(tree: Uri, file: File, name: String): Boolean {
		val resolver = context.contentResolver
		val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
		val target = DocumentsContract.createDocument(resolver, parent, MIME, name) ?: return false
		return copy(file, target) || run { runCatching { DocumentsContract.deleteDocument(resolver, target) }; false }
	}

	private fun toDownloads(file: File, name: String): Boolean {
		val resolver = context.contentResolver
		val values = ContentValues().apply {
			put(MediaStore.Downloads.DISPLAY_NAME, name)
			put(MediaStore.Downloads.MIME_TYPE, MIME)
			put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
			put(MediaStore.Downloads.IS_PENDING, 1)
		}
		val target = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
		if (!copy(file, target)) {
			resolver.delete(target, null, null)
			return false
		}
		resolver.update(target, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
		return true
	}

	private fun copy(file: File, target: Uri): Boolean = runCatching {
		val out = context.contentResolver.openOutputStream(target) ?: return false
		out.use { sink -> file.inputStream().use { it.copyTo(sink) } }
		true
	}.getOrDefault(false)

	private companion object {
		const val MIME = "application/octet-stream"
	}
}
