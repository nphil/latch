package net.nateshome.rootmanager.feature.xposed

import android.content.ContentResolver
import android.content.Context
import android.widget.Toast
import net.nateshome.rootmanager.core.io.PickLimits
import net.nateshome.rootmanager.core.io.readBytesLimited
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.icons.AppIcons

/** The Xposed screens this app opens from elsewhere: the scope picker, the logs and the settings. Each is a drill-down with Back. */
object XposedDestinations {
	/** The scope picker for [packageName] (Modules' `onOpenScope`); Back and System Back call [onBack]. */
	@Composable
	fun ScopePicker(env: XposedEnvironment, packageName: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
		val pending by env.rebootPending.collectAsState()
		XposedFrame(null, null, pending, env.callbacks.onSoftReboot?.let { { env.softReboot() } }, modifier) {
			ScopePage(env, packageName, onBack)
		}
	}

	/** The framework log, with the saved copy and rotate actions. */
	@Composable
	fun Logs(env: XposedEnvironment, onBack: () -> Unit, modifier: Modifier = Modifier) {
		val pending by env.rebootPending.collectAsState()
		XposedFrame("${env.framework.displayName} logs", onBack, pending, env.callbacks.onSoftReboot?.let { { env.softReboot() } }, modifier) { LogsPage(env) }
	}

	/** Framework settings, with backup and restore. */
	@Composable
	fun Settings(env: XposedEnvironment, onBack: () -> Unit, modifier: Modifier = Modifier) {
		val pending by env.rebootPending.collectAsState()
		XposedFrame("${env.framework.displayName} settings", onBack, pending, env.callbacks.onSoftReboot?.let { { env.softReboot() } }, modifier) { SettingsPage(env) }
	}
}

/** An optional header with Back, a reboot banner when a write is waiting, then the page. */
@Composable
internal fun XposedFrame(
	title: String?,
	onBack: (() -> Unit)?,
	rebootPending: Boolean,
	onReboot: (() -> Unit)?,
	modifier: Modifier = Modifier,
	content: @Composable () -> Unit,
) {
	Column(
		modifier.fillMaxSize().contentWidth().padding(horizontal = Space.S5, vertical = Space.S4),
		verticalArrangement = Arrangement.spacedBy(Space.S3),
	) {
		if (title != null) ScreenHeader(title, onBack = onBack)
		if (rebootPending) {
			Banner(
				"Reboot to apply", kind = BannerKind.Caution, glyph = AppIcons.Power,
				actionLabel = if (onReboot != null) "Reboot" else null, onAction = { onReboot?.invoke() },
			)
		}
		content()
	}
}

@Composable
private fun ScopePage(env: XposedEnvironment, pkg: String, onBack: () -> Unit) {
	val vm = viewModel<ScopeViewModel>(key = "rm-xposed-scope-$pkg", factory = factory { ScopeViewModel(env, pkg, it) })
	val state by vm.state.collectAsState()
	BackHandler(onBack = onBack)
	val files = rememberFileDialogs(
		fileName = vm::backupFileName,
		produce = vm::exportJson,
		onSaved = {},
		onOpened = vm::importJson,
	)
	val icons = remember(env) { IconLoader { env.hints.icon(it) } }
	ScopeContent(
		state,
		ScopeActions(
			onBack = onBack, onQuery = vm::setQuery, onToggle = vm::toggle, onHideSystem = vm::setHideSystem,
			onHideGames = vm::setHideGames, onHideModules = vm::setHideModules, onRecommendedOnly = vm::setRecommendedOnly,
			onSort = vm::setSort, onReverse = vm::toggleReverse, onSelectVisible = vm::selectVisible,
			onClearVisible = vm::clearVisible, onUseRecommended = vm::useRecommended, onApply = vm::apply,
			onDiscard = vm::discard, onAutoAdd = vm::setAutoAdd, onBackup = files.save, onRestore = files.open,
			onRefresh = vm::refresh, onDismissMessage = vm::dismissMessage, onRemoveManager = vm::removeManager,
		),
		icons = icons,
	)
}

@Composable
private fun LogsPage(env: XposedEnvironment) {
	val vm = viewModel<XposedLogsViewModel>(key = "rm-xposed-logs", factory = factory { XposedLogsViewModel(env, it) })
	val state by vm.state.collectAsState()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
		if (uri != null) {
			val text = vm.text()
			scope.launch { writeText(context.contentResolver, uri, text) }
		}
	}
	XposedLogsContent(
		state,
		XposedLogsActions(
			onKind = vm::select, onQuery = vm::setQuery, onWrap = vm::setWrap, onRefresh = vm::refresh,
			onSave = { saver.launch(vm.fileName()) }, onRotate = vm::rotate, onDismissMessage = vm::dismissMessage,
		),
	)
}

@Composable
private fun SettingsPage(env: XposedEnvironment) {
	val vm = viewModel<XposedSettingsViewModel>(key = "rm-xposed-settings", factory = factory { XposedSettingsViewModel(env, it) })
	val state by vm.state.collectAsState()
	val files = rememberFileDialogs(vm::backupFileName, vm::exportJson, vm::backedUp, vm::importJson)
	XposedSettingsContent(
		state,
		XposedSettingsActions(
			onVerboseLog = vm::setVerboseLog, onStatusNotification = vm::setStatusNotification,
			onBackup = files.save, onRestore = files.open, onRefresh = vm::refresh, onDismissMessage = vm::dismissMessage,
		),
	)
}

private inline fun <reified T : androidx.lifecycle.ViewModel> factory(crossinline make: (CoroutineScope) -> T) = viewModelFactory {
	initializer { make(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
}

private class FileDialogs(val save: () -> Unit, val open: () -> Unit)

/** The system "create document" and "open document" dialogs around a JSON backup. */
@Composable
private fun rememberFileDialogs(
	fileName: () -> String,
	produce: suspend () -> String?,
	onSaved: (Boolean) -> Unit,
	onOpened: (String) -> Unit,
): FileDialogs {
	val context = LocalContext.current
	val resolver = context.contentResolver
	val scope = rememberCoroutineScope()
	val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
		if (uri != null) scope.launch {
			val text = produce()
			if (text != null) onSaved(writeText(resolver, uri, text))
		}
	}
	val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
		if (uri != null) scope.launch { readText(context, resolver, uri)?.let(onOpened) }
	}
	return remember(saver, opener) { FileDialogs({ saver.launch(fileName()) }, { opener.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) }
}

private suspend fun writeText(resolver: ContentResolver, uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
	try {
		resolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } != null
	} catch (_: java.io.IOException) {
		false
	}
}

private suspend fun readText(context: Context, resolver: ContentResolver, uri: Uri): String? = withContext(Dispatchers.IO) {
	try {
		resolver.openInputStream(uri)?.use { it.readBytesLimited(PickLimits.BACKUP).decodeToString() }
	} catch (e: java.io.IOException) {
		withContext(Dispatchers.Main) { Toast.makeText(context, e.message ?: "The file could not be read", Toast.LENGTH_LONG).show() }
		null
	}
}
