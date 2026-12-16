package net.nateshome.rootmanager.app

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.feature.ask.TouchGuard
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode

/**
 * The one activity. It owns the file, permission and credential pickers, follows `rootmanager://`
 * links (see [DeepLink]) and keeps update checks running while it is on screen.
 */
class MainActivity : FragmentActivity() {
	private val graph: AppGraph get() = (application as RootManagerApp).graph
	private lateinit var pickers: Pickers

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		// First, before any window work: the root shell and Home's reads start now and run while the first frame is built.
		graph.warmUp()
		enableEdgeToEdge()
		preferHighestRefreshRate()
		// Privileged controls (grant, revoke, install, delete): drop touches another window covered, and
		// on Android 12+ hide other apps' overlays, the same protection as the Ask window.
		window.decorView.filterTouchesWhenObscured = true
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setHideOverlayWindows(true)
		pickers = Pickers(this)
		graph.pickers = pickers
		if (savedInstanceState == null) follow(intent)
		// Every start, not just creation: root is often granted while the app is already open. Waits for Home's reads first.
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.STARTED) { graph.runDeferredStartup() }
		}
		setContent {
			val settings by graph.settings.flow.collectAsState(AppSettings())
			AppTheme(ThemeMode.valueOf(settings.themeMode.name), settings.dynamicColor) { AppRoot(graph) }
		}
	}

	/**
	 * Ask for the panel's fastest mode. Many devices hold a window at 60 Hz unless it asks; the
	 * highest-refresh mode at the current resolution is picked, so no resolution switch happens.
	 */
	private fun preferHighestRefreshRate() {
		@Suppress("DEPRECATION")
		val display = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay) ?: return
		val current: Display.Mode = display.mode
		val best = display.supportedModes
			.filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
			.maxByOrNull { it.refreshRate } ?: return
		if (best.modeId == current.modeId) return
		val params = window.attributes
		params.preferredDisplayModeId = best.modeId
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.preferredRefreshRate = best.refreshRate
		window.attributes = params
	}

	override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
		if (TouchGuard.isObscured(ev.flags)) {
			if (ev.actionMasked == MotionEvent.ACTION_UP) {
				Toast.makeText(this, "Touch blocked: another window is covering this one", Toast.LENGTH_SHORT).show()
			}
			return true
		}
		return super.dispatchTouchEvent(ev)
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		follow(intent)
	}

	override fun onDestroy() {
		if (graph.pickers === pickers) graph.pickers = null
		super.onDestroy()
	}

	private fun follow(intent: Intent) {
		val route = DeepLink.parse(intent.dataString) ?: return
		if (route.dest == Dest.DEMO) {
			if (BuildConfig.DEBUG) switchDemo(route.arg == "on")
			return
		}
		graph.navigator.jump(route)
	}

	/** Debug only: the graph is built once per process, so a mode change restarts the app. */
	private fun switchDemo(on: Boolean) {
		val app = application as RootManagerApp
		if (app.isDemo() == on) return
		app.setDemo(on)
		startActivity(Intent.makeRestartActivityTask(ComponentName(this, MainActivity::class.java)))
		Runtime.getRuntime().exit(0)
	}
}
