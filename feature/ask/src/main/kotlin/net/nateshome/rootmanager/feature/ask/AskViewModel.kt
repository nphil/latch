package net.nateshome.rootmanager.feature.ask

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.painter.Painter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.engine.RootEngine

/** Holds the Ask flow across rotation and turns machine state into what the window shows. */
internal class AskViewModel(host: AskHost, engine: RootEngine, context: Context) : ViewModel() {
	private val launcher = AppLauncher(context.packageManager)
	private val icons = HashMap<Int, Painter?>()
	private val launchers = HashMap<Int, Intent?>()

	val auth = DeviceLockAuth(context, host.askSettings.flow)
	val controller = AskController(
		engine, host.askShell, host.askAuditLog, viewModelScope, host.askApps,
		AndroidAskNotifier(context), auth, PackageSigners(context.packageManager),
	)
	val settings: Flow<AppSettings> = host.askSettings.flow

	init {
		controller.startTicker()
	}

	fun launchIntent(app: AppIdentity): Intent? = launchers.getOrPut(app.uid) { launcher.launchIntent(app) }

	fun ui(state: AskState): AskUi? {
		val app = controller.identity(state.uid) ?: return null
		val phase = state.phase(canReopen = launchIntent(app) != null) ?: return null
		val icon = if (app.isAdbShell) null else icons.getOrPut(app.uid) { launcher.icon(app) }
		return AskUi(app.toRequest(icon, controller.via(app.uid)), phase, state.remember)
	}
}
