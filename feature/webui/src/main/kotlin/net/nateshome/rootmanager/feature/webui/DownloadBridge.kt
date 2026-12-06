/*
 * The `ksu_download` object that backs the page's download helper (assets/webview/download.js).
 *
 * Derived from the KernelSU manager's WebUIDownloadInterface (WebViewInterface.kt) and
 * BlobDownloadHandler.kt (https://github.com/tiann/KernelSU), Copyright (C) KernelSU
 * contributors, licensed GPL-3.0. Adapted for this app: files go to the Downloads folder through
 * MediaStore with a toast, without KernelSU's download manager and notifications.
 */
package net.nateshome.rootmanager.feature.webui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.webkit.JavascriptInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.InputStream
import java.util.Base64

class DownloadBridge(private val context: Context, private val session: WebUiSession) {
    private val spool = ChunkedDownloads(context.cacheDir)

    /** Opens a web link in the browser. Only http and https. */
    @JavascriptInterface
    fun openExternal(url: String) {
        if (!session.bridgeAllowed) return
        val uri = Uri.parse(url)
        if (uri.scheme != "http" && uri.scheme != "https") return
        ExternalLinks.open(context, uri)
    }

    /** [base64] is the whole file. */
    @JavascriptInterface
    fun save(base64: String, fileName: String?) {
        if (!session.bridgeAllowed) return
        val name = DownloadNames.sanitize(fileName)
        val mime = DownloadNames.mimeFor(name, null)
        session.scope.launch(Dispatchers.IO) {
            val bytes = try {
                Base64.getDecoder().decode(base64)
            } catch (_: IllegalArgumentException) {
                session.host.toast("Download failed: $name")
                return@launch
            }
            publish(name, mime) { bytes.inputStream() }
        }
    }

    /** Starts a download whose pieces follow; returns its internal URL, or an empty string. */
    @JavascriptInterface
    fun startChunkedDownload(fileName: String?, mimeType: String?): String {
        if (!session.bridgeAllowed) return ""
        val id = spool.start(fileName, mimeType) ?: return ""
        return "${WebUiOrigin.SCHEME}://${WebUiOrigin.BLOB_DOWNLOAD_HOST}/$id"
    }

    @JavascriptInterface
    fun writeDownloadChunk(downloadId: String, base64Chunk: String): Boolean =
        session.bridgeAllowed && spool.write(idOf(downloadId), base64Chunk)

    @JavascriptInterface
    fun completeChunkedDownload(downloadId: String): Boolean {
        if (!session.bridgeAllowed) return false
        val done = spool.finish(idOf(downloadId)) ?: return false
        session.scope.launch(Dispatchers.IO) {
            try {
                publish(done.fileName, done.mimeType) { done.file.inputStream() }
            } finally {
                done.file.delete()
            }
        }
        return true
    }

    @JavascriptInterface
    fun cancelChunkedDownload(downloadId: String) {
        spool.cancel(idOf(downloadId))
    }

    fun destroy() = spool.cancelAll()

    private fun idOf(urlOrId: String) = urlOrId.substringAfterLast('/')

    private fun publish(name: String, mime: String, source: () -> InputStream) {
        val resolver = context.contentResolver
        var pending: Uri? = null
        try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: error("Could not create the file")
            pending = uri
            source().use { input -> (resolver.openOutputStream(uri) ?: error("Could not open the file")).use { input.copyTo(it) } }
            val published = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            check(resolver.update(uri, published, null, null) == 1) { "Could not finish the file" }
            session.host.toast("Saved to Downloads: $name")
        } catch (t: Throwable) {
            Log.e(TAG, "Saving $name failed", t)
            pending?.let { runCatching { resolver.delete(it, null, null) } }
            session.host.toast("Download failed: $name")
        }
    }

    private companion object {
        const val TAG = "WebUiDownload"
    }
}

object ExternalLinks {
    fun open(context: Context, uri: Uri) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (t: Exception) {
            Log.w("WebUi", "No app to open the link", t)
        }
    }
}
