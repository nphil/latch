package net.nateshome.rootmanager.app

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Display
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
		enableEdgeToEdge()
		preferHighestRefreshRate()
		pickers = Pickers(this)
		graph.pickers = pickers
		if (savedInstanceState == null) follow(intent)
		// Every start, not just creation: root is often granted while the app is already open.
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.STARTED) {
				graph.syncHelper()
				graph.refreshUpdatesWhileOpen()
			}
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
