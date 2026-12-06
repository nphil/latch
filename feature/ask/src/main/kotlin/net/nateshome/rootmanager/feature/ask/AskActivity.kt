package net.nateshome.rootmanager.feature.ask

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode as UiThemeMode

/**
 * The root request window (PLAN D3). Not exported: the helper module starts it as root with
 * `am start --user <uid/100000> -n <app>/<this class> --ei uid <uid>` after an app was refused.
 * A second request while it is open arrives in [onNewIntent] and waits its turn.
 * The application must implement [AskHost]; without it the activity closes and stores nothing.
 */
class AskActivity : ComponentActivity() {
	private lateinit var model: AskViewModel

	// The device-lock screen the controller asks for before it stores an allow.
	private val deviceLock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
		if (::model.isInitialized) model.auth.onResult(it.resultCode == RESULT_OK)
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val host = application as? AskHost
		val engine = host?.askEngine
		if (host == null || engine == null) {
			finish()
			return
		}
		// Overlays: drop touches another window covered; on Android 12+ hide other apps' overlays too.
		window.decorView.filterTouchesWhenObscured = true
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setHideOverlayWindows(true)
		preferHighestRefreshRate()

		model = ViewModelProvider(this, viewModelFactory { initializer { AskViewModel(host, engine, applicationContext) } })[AskViewModel::class.java]
		model.auth.launch = { deviceLock.launch(it) }
		lifecycleScope.launch { model.controller.events.collect(::onEvent) }
		setContent {
			val settings by model.settings.collectAsState(AppSettings())
			AppTheme(UiThemeMode.valueOf(settings.themeMode.name), settings.dynamicColor) {
				val state by model.controller.state.collectAsState()
				val brand = model.brandIcon
				// Every tap belongs to the request drawn now; once the window moves on, its old taps are dropped.
				val token = state.token
				BackHandler { model.controller.dismiss() }
				AskScreen(
					ui = model.ui(state),
					onRememberChange = { model.controller.setRemember(token, it) },
					onChoice = { model.controller.choose(token, it) },
					onReopen = { model.controller.reopen(token) },
					onClose = { model.controller.done(token) },
					brandMark = if (brand != null) ({ Image(brand, contentDescription = null, Modifier.fillMaxSize()) }) else null,
				)
			}
		}
		// A recreated activity (not a new request) must not ask again.
		if (savedInstanceState == null) submit(intent)
	}

	override fun onDestroy() {
		if (::model.isInitialized) model.auth.launch = null
		super.onDestroy()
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
		setIntent(intent)
		if (::model.isInitialized) submit(intent)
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

	private fun submit(intent: Intent) {
		val uid = intent.getIntExtra(EXTRA_UID, -1)
		if (uid >= 0) {
			model.controller.submit(uid)
		} else if (model.controller.state.value.stage == Stage.IDLE) {
			finish()
		}
	}

	private fun onEvent(event: AskUiEvent) {
		when (event) {
			is AskUiEvent.Reopen -> reopen(event)
			AskUiEvent.Finish -> finish()
			is AskUiEvent.Failed -> Toast.makeText(this, event.message, Toast.LENGTH_LONG).show()
		}
	}

	private fun reopen(event: AskUiEvent.Reopen) {
		val launch = model.launchIntent(event.app) ?: return
		startActivity(Intent(launch).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
		// More requests are waiting: come back in front of the app that was just opened.
		if (event.more) {
			startActivity(Intent(this, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
		}
	}

	companion object {
		/** Int extra: the uid that was refused. */
		const val EXTRA_UID = "uid"
	}
}
