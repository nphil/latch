package net.nateshome.rootmanager.app.settings

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.app.AppGraph
import net.nateshome.rootmanager.app.BuildConfig
import net.nateshome.rootmanager.app.setup.AndroidDeviceFacts
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.RootUseNotice
import net.nateshome.rootmanager.core.data.ThemeMode
import net.nateshome.rootmanager.core.data.UpdateChannel

/** Turning "confirm grants with device lock" off weakens the gate, so it needs the credential first. */
object AuthSetting {
	/** True when going from [current] to [requested] may proceed; [authenticate] runs only to weaken. */
	suspend fun mayChange(current: Boolean, requested: Boolean, authenticate: suspend () -> Boolean): Boolean =
		requested || !current || authenticate()
}

/** The settings values, and the actions that write them. */
class SettingsViewModel(private val graph: AppGraph, private val facts: AndroidDeviceFacts) : ViewModel() {
	val settings: StateFlow<AppSettings> = graph.settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

	private val _message = MutableStateFlow<String?>(null)
	val message: StateFlow<String?> = _message.asStateFlow()

	private val _notificationsGranted = MutableStateFlow(notificationState())
	val notificationsGranted: StateFlow<Boolean?> = _notificationsGranted.asStateFlow()

	private fun notificationState(): Boolean? = if (Build.VERSION.SDK_INT >= 33) facts.notificationsAllowed() else null

	/** The permission can change in system settings while the app is away. */
	fun refreshNotifications() {
		_notificationsGranted.value = notificationState()
	}

	private fun change(transform: (AppSettings) -> AppSettings) {
		viewModelScope.launch { graph.settings.update(transform) }
	}

	fun setTheme(mode: ThemeMode) = change { it.copy(themeMode = mode) }
	fun setDynamicColor(on: Boolean) = change { it.copy(dynamicColor = on) }
	fun setShowLabels(on: Boolean) = change { it.copy(showLabels = on) }
	fun setUpdateChannel(channel: UpdateChannel) = change { it.copy(updateChannel = channel) }
	fun setRequireAuth(on: Boolean) {
		viewModelScope.launch {
			val current = graph.settings.flow.first().requireAuthForGrants
			if (!AuthSetting.mayChange(current, on) { graph.pickers?.authenticate("Turn off device lock confirmation") == true }) {
				_message.value = "Not changed: the device lock was not confirmed"
				return@launch
			}
			graph.settings.update { it.copy(requireAuthForGrants = on) }
			graph.audit.append(AuditEntry(System.currentTimeMillis(), "settings", if (on) "confirm grants: on" else "confirm grants: off"))
		}
	}
	fun setRootUseNotice(mode: RootUseNotice) = change { it.copy(rootUseNotice = mode) }
	fun setDnsOverHttps(on: Boolean) = change { it.copy(dnsOverHttps = on) }
	fun setRandomizeNames(on: Boolean) = change { it.copy(randomizeOutputNames = on) }
	fun pickDownloadFolder() {
		viewModelScope.launch {
			val uri = graph.pickers?.pickFolder() ?: return@launch
			change { it.copy(downloadDir = uri.toString()) }
		}
	}

	fun resetDownloadFolder() = change { it.copy(downloadDir = "") }

	fun requestNotifications() {
		viewModelScope.launch {
			graph.pickers?.requestNotifications()
			refreshNotifications()
		}
	}

	fun backup() {
		viewModelScope.launch {
			val saved = graph.pickers?.save(SettingsBackup.fileName(), SettingsBackup.encode(graph.settings.flow.first()), json = true) == true
			_message.value = if (saved) "Settings saved" else "Nothing was saved"
			if (saved) graph.audit.append(AuditEntry(System.currentTimeMillis(), "settings", "backup"))
		}
	}

	fun restore() {
		viewModelScope.launch {
			val text = graph.pickers?.readText()
			if (text == null) {
				_message.value = "No file chosen"
				return@launch
			}
			val result = SettingsBackup.decode(text, graph.settings.flow.first())
			result.onSuccess { restored ->
				graph.settings.update { restored }
				graph.audit.append(AuditEntry(System.currentTimeMillis(), "settings", "restore"))
				_message.value = "Settings restored"
			}.onFailure {
				graph.audit.append(AuditEntry(System.currentTimeMillis(), "settings", "restore", detail = it.message.orEmpty(), ok = false))
				_message.value = it.message ?: "That file could not be read"
			}
		}
	}

	fun info(notifications: Boolean?, message: String?) = SettingsInfo(
		appVersion = BuildConfig.VERSION_NAME,
		askTimeoutSeconds = AppSettings.ASK_TIMEOUT_SECONDS,
		notificationsGranted = notifications,
		dynamicColorSupported = Build.VERSION.SDK_INT >= 31,
		languageSettingsAvailable = Build.VERSION.SDK_INT >= 33,
		message = message
	)

	companion object {
		fun factory(graph: AppGraph, facts: AndroidDeviceFacts): ViewModelProvider.Factory =
			viewModelFactory { initializer { SettingsViewModel(graph, facts) } }
	}
}
