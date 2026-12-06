/*
 * The window that shows a module's WebUI.
 *
 * Derived from the KernelSU manager's WebUIActivity.kt, WebUIScreen.kt and WebViewHelper.kt
 * (https://github.com/tiann/KernelSU), Copyright (C) KernelSU contributors, licensed GPL-3.0.
 * Adapted for this app: plain views instead of Compose, and a WebView that only ever shows the
 * module's own pages (everything else opens in the system).
 */
package net.nateshome.rootmanager.feature.webui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.engine.Module
import java.io.ByteArrayInputStream

/** Not exported: only the app (and the shortcuts it pins) can open it, through [WebUi]. */
class WebUiActivity : ComponentActivity(), WebUiHost {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var moduleId: String
    private lateinit var root: FrameLayout
    private lateinit var progress: ProgressBar
    private var webView: WebView? = null
    private var session: WebUiSession? = null
    private var bridge: KsuBridge? = null
    private var downloads: DownloadBridge? = null
    private var moduleName: String = ""
    private var lastWindowInsets: WindowInsetsCompat? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        fileCallback = null
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getStringExtra(WebUi.EXTRA_MODULE_ID)
        if (id == null || !net.nateshome.rootmanager.core.shell.Quote.isValidModuleId(id)) {
            finish()
            return
        }
        moduleId = id
        WindowCompat.setDecorFitsSystemWindows(window, false)
        root = FrameLayout(this).apply { setBackgroundColor(themeBackground()) }
        progress = ProgressBar(this).apply { isIndeterminate = true }
        root.addView(progress, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            lastWindowInsets = insets
            applyInsets()
            WindowInsetsCompat.CONSUMED
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val view = webView
                if (view != null && view.canGoBack()) view.goBack() else finish()
            }
        })
        val shell = WebUi.shellProvider()
        scope.launch {
            val lookup = ModuleState.lookup(shell, moduleId)
            if (lookup !is ModuleLookup.Ready) {
                val text = when (lookup) {
                    is ModuleLookup.Unavailable -> lookup.reason
                    else -> "Module $moduleId is not installed"
                }
                runOnUiThread {
                    Toast.makeText(this@WebUiActivity, text, Toast.LENGTH_LONG).show()
                    finish()
                }
                return@launch
            }
            val config = ModuleState.readConfig(shell, moduleId)
            runOnUiThread { if (!isFinishing && !isDestroyed) startPage(lookup.module, config, shell) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun startPage(module: Module, config: WebrootConfig, shell: net.nateshome.rootmanager.core.shell.RootShell) {
        moduleName = module.name
        setTaskLabel(config.title ?: module.name)
        val session = WebUiSession(moduleId, shell, this, scope)
        this.session = session
        val bridge = KsuBridge(session).also { this.bridge = it }
        val download = DownloadBridge(this, session).also { this.downloads = it }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            // No fallback to addJavascriptInterface: that would hand the bridge to every frame.
            Toast.makeText(this, "This Android System WebView is too old to show module pages safely. Update it.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val rpc = BridgeRpc(bridge, download)
        val server = WebrootServer(
            shell = shell,
            moduleId = moduleId,
            config = config,
            insets = { session.insets },
            onInsetsRequested = {
                if (!session.insetsEnabled) {
                    session.insetsEnabled = true
                    runOnUiThread { applyInsets() }
                }
            },
            colorsCss = { MonetCss.forContext(this) },
        )
        if (config.autoAddInsets) session.insetsEnabled = true

        val view = WebView(this)
        view.setBackgroundColor(themeBackground())
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true)
        view.webViewClient = PageClient(session, server, RpcEndpoint(rpc, session))
        view.webChromeClient = PageChrome(session)
        view.setDownloadListener { url, _, _, _, _ ->
            val uri = Uri.parse(url)
            if (session.bridgeAllowed && uri.host != WebUiOrigin.BLOB_DOWNLOAD_HOST && (uri.scheme == "http" || uri.scheme == "https")) {
                ExternalLinks.open(this, uri)
            }
        }
        // The bridge reaches only the module's own origin: the script and the message channel are
        // added with that exact origin as the only allowed rule, so frames from elsewhere get neither.
        val allowed = setOf(session.origin.origin)
        WebViewCompat.addWebMessageListener(view, BridgeShim.CHANNEL, allowed) { _, message, sourceOrigin, isMainFrame, _ ->
            if (MessageGate.accept(session.origin, sourceOrigin.toString(), isMainFrame, session.bridgeAllowed)) {
                message.data?.let { data -> scope.launch { rpc.invokeMessage(data) } }
            }
        }
        val downloadJs = assets.open("webview/download.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        WebViewCompat.addDocumentStartJavaScript(view, BridgeShim.script(session.rpcToken) + "\n" + downloadJs, allowed)
        webView = view
        root.addView(view, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        applyInsets()
        view.loadUrl(session.origin.home)
    }

    private inner class PageClient(
        private val session: WebUiSession,
        private val server: WebrootServer,
        private val endpoint: RpcEndpoint,
    ) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            return when (session.origin.classify(url)) {
                UrlKind.MODULE -> false
                UrlKind.EXTERNAL -> {
                    if (request.isForMainFrame) ExternalLinks.open(this@WebUiActivity, request.url)
                    true
                }
                UrlKind.BLOCKED -> true
            }
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            session.onPageUrl(url)
            progress.visibility = View.VISIBLE
        }

        override fun onPageFinished(view: WebView, url: String?) {
            session.onPageUrl(url)
            progress.visibility = View.GONE
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            session.onPageUrl(url)
            if (session.bridgeAllowed) {
                if (session.insetsEnabled) view.evaluateJavascript(session.insets.js, null)
            }
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val uri = request.url
            if (WebUiOrigin.BLOB_DOWNLOAD_HOST.equals(uri.host, ignoreCase = true) && uri.scheme == WebUiOrigin.SCHEME) {
                // The file was saved when the page finished sending it; this only lets the page's click succeed.
                return WebResourceResponse("application/octet-stream", null, 200, "OK", mapOf("Content-Disposition" to "attachment"), ByteArrayInputStream(ByteArray(0)))
            }
            WebUiOrigin.iconPackage(uri.scheme, uri.host, uri.path)?.takeIf { session.bridgeAllowed }?.let { pkg ->
                val png = AppIcons.png(this@WebUiActivity, pkg)
                val cors = mapOf("Access-Control-Allow-Origin" to "*")
                return if (png != null) WebResourceResponse("image/png", null, 200, "OK", cors, ByteArrayInputStream(png))
                else WebResourceResponse("text/plain", "utf-8", 404, "Not Found", cors, ByteArrayInputStream("No such package".toByteArray()))
            }
            if (session.origin.isModuleUrl(uri.toString())) {
                if (uri.path == RpcEndpoint.PATH) {
                    val reply = endpoint.handle(
                        request.method,
                        request.isForMainFrame,
                        uri.getQueryParameter("t"),
                        uri.getQueryParameter("c"),
                        uri.getQueryParameter("a"),
                    )
                    return WebResourceResponse(reply.mimeType, reply.encoding, reply.status, reply.reason, reply.headers, ByteArrayInputStream(reply.body))
                }
                if (request.method != "GET" && request.method != "HEAD") return error(405, "Method Not Allowed")
                val data = runBlocking(Dispatchers.IO) { server.serve(uri.path.orEmpty()) }
                return WebResourceResponse(data.mimeType, data.encoding, data.status, data.reason, data.headers, ByteArrayInputStream(data.body))
            }
            // A page of any other origin never loads in this window; subresources (images, API calls) are left alone.
            if (request.isForMainFrame) return error(403, "Forbidden")
            return null
        }

        private fun error(status: Int, reason: String) =
            WebResourceResponse("text/plain", "utf-8", status, reason, emptyMap(), ByteArrayInputStream(reason.toByteArray()))

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            finish()
            return true
        }
    }

    private inner class PageChrome(private val session: WebUiSession) : WebChromeClient() {
        override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            if (!session.origin.isModuleUrl(url)) { result.cancel(); return true }
            AlertDialog.Builder(this@WebUiActivity).setMessage(message).setCancelable(true)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }

        override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            if (!session.origin.isModuleUrl(url)) { result.cancel(); return true }
            AlertDialog.Builder(this@WebUiActivity).setMessage(message).setCancelable(true)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }

        override fun onJsPrompt(view: WebView, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean {
            if (!session.origin.isModuleUrl(url)) { result.cancel(); return true }
            val input = EditText(this@WebUiActivity).apply { setText(defaultValue.orEmpty()) }
            AlertDialog.Builder(this@WebUiActivity).setMessage(message).setView(input).setCancelable(true)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm(input.text.toString()) }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }

        override fun onShowFileChooser(webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            if (!session.bridgeAllowed) { callback.onReceiveValue(null); return true }
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            val chooser = try {
                params.createIntent()
            } catch (_: Exception) {
                Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            }
            try {
                fileChooser.launch(chooser)
            } catch (_: Exception) {
                fileCallback = null
                callback.onReceiveValue(null)
            }
            return true
        }
    }

    // ---- WebUiHost ----

    override fun toast(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    override fun setFullScreen(enable: Boolean) {
        runOnUiThread {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            if (enable) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    override fun setEdgeToEdge(enable: Boolean) {
        runOnUiThread { applyInsets() }
    }

    override fun finishPage() {
        runOnUiThread { finish() }
    }

    override fun runJs(script: String) {
        val view = webView ?: return
        view.post { view.evaluateJavascript(script, null) }
    }

    override fun loadPackages(): List<PackageEntry> = PackageLoader.load(this)

    override fun createShortcut(): Boolean = WebUiShortcuts.create(this, moduleId, moduleName)

    override fun hasShortcut(): Boolean = WebUiShortcuts.hasShortcut(this, moduleId)

    // ---- Layout ----

    /**
     * Page asked for insets: the page gets them as CSS variables and the window only makes room for
     * the keyboard. Otherwise the window itself keeps clear of the bars and cutout.
     */
    private fun applyInsets() {
        val insets = lastWindowInsets ?: return
        val session = session
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        val density = resources.displayMetrics.density
        fun dp(px: Int) = Math.round(px / density)
        if (session != null && session.insetsEnabled) {
            val next = Insets(dp(bars.top), dp(bars.bottom), dp(bars.left), dp(bars.right))
            val changed = next != session.insets
            session.insets = next
            root.setPadding(0, 0, 0, ime.bottom)
            if (changed) webView?.evaluateJavascript(next.js, null)
        } else {
            root.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
        }
    }

    private fun themeBackground(): Int {
        val value = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.colorBackground, value, true)
        return value.data
    }

    @Suppress("DEPRECATION")
    private fun setTaskLabel(label: String) {
        val text = "${applicationInfo.loadLabel(packageManager)} - $label"
        if (Build.VERSION.SDK_INT >= 33) setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(text).build())
        else setTaskDescription(ActivityManager.TaskDescription(text))
    }

    override fun onDestroy() {
        scope.cancel()
        bridge?.destroy()
        downloads?.destroy()
        session?.bridgeAllowed = false
        webView?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        webView = null
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        super.onDestroy()
    }
}
