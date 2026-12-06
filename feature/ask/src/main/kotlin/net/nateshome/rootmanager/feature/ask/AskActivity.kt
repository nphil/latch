package net.nateshome.rootmanager.feature.ask

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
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

		model = ViewModelProvider(this, viewModelFactory { initializer { AskViewModel(host, engine, applicationContext) } })[AskViewModel::class.java]
		lifecycleScope.launch { model.controller.events.collect(::onEvent) }
		setContent {
			val settings by model.settings.collectAsState(AppSettings())
			AppTheme(UiThemeMode.valueOf(settings.themeMode.name), settings.dynamicColor) {
				val state by model.controller.state.collectAsState()
				val brand = model.brandIcon
				BackHandler { model.controller.dismiss() }
				AskScreen(
					ui = model.ui(state),
					onRememberChange = model.controller::setRemember,
					onChoice = model.controller::choose,
					onReopen = model.controller::reopen,
					onClose = model.controller::done,
					brandMark = if (brand != null) ({ Image(brand, contentDescription = null, Modifier.fillMaxSize()) }) else null,
				)
			}
		}
		// A recreated activity (not a new request) must not ask again.
		if (savedInstanceState == null) submit(intent)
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
