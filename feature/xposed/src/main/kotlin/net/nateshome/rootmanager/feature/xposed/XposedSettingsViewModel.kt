package net.nateshome.rootmanager.feature.xposed

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.xposed.ConfigKey
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.FrameworkStatus
import net.nateshome.rootmanager.core.xposed.supports
import net.nateshome.rootmanager.ui.components.Loadable

data class XposedSettingsState(
	val frameworkName: String,
	val status: FrameworkStatus?,
	/** Null when the framework has no such switch. */
	val verboseLog: Boolean?,
	val statusNotification: Boolean?,
	val canBackup: Boolean,
	val message: String? = null,
)

/** Verbose log and status notification switches, and backup and restore of every module's scope. */
class XposedSettingsViewModel(
	private val env: XposedEnvironment,
	private val scope: CoroutineScope,
) : ViewModel(scope) {
	private val _state = MutableStateFlow<Loadable<XposedSettingsState>>(Loadable.Loading)
	val state: StateFlow<Loadable<XposedSettingsState>> = _state.asStateFlow()

	private val backup = XposedBackup(env.framework)
	private var verbose: Boolean? = null
	private var notification: Boolean? = null
	private var status: FrameworkStatus? = null
	private var message: String? = null

	init { refresh() }

	fun refresh() {
		scope.launch {
			val fw = env.framework
			status = fw.status().getOrNull()
			verbose = if (fw.supports(FrameworkCapability.VERBOSE_LOG)) fw.config(ConfigKey.VERBOSE_LOG).getOrNull() else null
			notification = if (fw.supports(FrameworkCapability.STATUS_NOTIFICATION)) fw.config(ConfigKey.STATUS_NOTIFICATION).getOrNull() else null
			publish()
		}
	}

	private fun publish() {
		_state.value = Loadable.Ready(
			XposedSettingsState(
				env.framework.displayName, status, verbose, notification,
				canBackup = env.framework.supports(FrameworkCapability.MODULES) && env.framework.supports(FrameworkCapability.SCOPE),
				message = message,
			),
		)
	}

	fun dismissMessage() { message = null; publish() }

	fun setVerboseLog(on: Boolean) = setConfig(ConfigKey.VERBOSE_LOG, on) { verbose = on }
	fun setStatusNotification(on: Boolean) = setConfig(ConfigKey.STATUS_NOTIFICATION, on) { notification = on }

	private fun setConfig(key: ConfigKey, on: Boolean, ok: () -> Unit) {
		scope.launch {
			val r = env.framework.setConfig(key, on)
			env.record("set ${key.key}", key.key, r, if (on) "on" else "off")
			if (r is Outcome.Ok) ok() else message = r.errorOrNull()?.message
			publish()
		}
	}

	fun backupFileName(): String = "xposed-backup.json"

	/** Every module's enabled state and scope as JSON text, for the "create document" dialog. */
	suspend fun exportJson(): String? = when (val r = backup.exportAll()) {
		is Outcome.Ok -> r.value
		is Outcome.Err -> { message = r.error.message; publish(); null }
	}

	/** Restores a backup file; modules that are no longer installed are skipped. */
	fun importJson(text: String) {
		scope.launch {
			val r = backup.importAll(text)
			env.record("restore all", "xposed", r, (r as? Outcome.Ok)?.value?.let { "${it.restored} restored, ${it.skipped} skipped" + if (it.blocked > 0) ", ${it.blocked} manager targets blocked" else "" }.orEmpty())
			when (r) {
				is Outcome.Ok -> {
					if (r.value.restored > 0) env.markChanged()
					message = "Restored ${r.value.restored} modules" + (if (r.value.skipped > 0) ", skipped ${r.value.skipped}" else "") +
						if (r.value.blocked > 0) "; ${r.value.blocked} hooks into this app were left out" else ""
				}
				is Outcome.Err -> message = r.error.message
			}
			publish()
		}
	}

	/** Records that a backup file was written (the write itself is the app's file dialog). */
	fun backedUp(ok: Boolean) {
		scope.launch {
			env.record("backup all", "xposed", if (ok) Outcome.unit else Outcome.err(net.nateshome.rootmanager.core.OpError.Failed("Could not write the file")))
			if (!ok) { message = "Could not write the file"; publish() }
		}
	}
}
