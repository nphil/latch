package net.nateshome.rootmanager.feature.xposed

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.shell.Destinations

/** The three pages next to the module list. */
enum class XposedTab { MODULES, LOGS, SETTINGS }

/** The Xposed place of the app shell. */
object XposedDestinations {
	/** The shell destination id this screen fills. */
	const val ID: String = Destinations.XPOSED

	/**
	 * Modules, logs and settings, with the scope picker one step in. [openScope] opens the picker
	 * for that package straight away (Modules' `onOpenScope`); System Back closes it.
	 */
	@Composable
	fun Content(env: XposedEnvironment, modifier: Modifier = Modifier, openScope: String? = null) {
		var tab by rememberSaveable { mutableStateOf(XposedTab.MODULES) }
		var scopeFor by rememberSaveable { mutableStateOf(openScope) }
		LaunchedEffect(openScope) { if (openScope != null) { tab = XposedTab.MODULES; scopeFor = openScope } }
		val pending by env.rebootPending.collectAsState()
		val modules = viewModel<XposedModulesViewModel>(key = "rm-xposed-modules", factory = factory { XposedModulesViewModel(env, it) })

		XposedFrame(tab, { scopeFor = null; tab = it }, pending, env.callbacks.onSoftReboot?.let { { env.softReboot() } }, modifier, hideTabs = scopeFor != null) {
			val pkg = scopeFor
			when {
				pkg != null -> ScopePage(env, pkg, onBack = { scopeFor = null; modules.refresh() })
				tab == XposedTab.MODULES -> {
					val state by modules.state.collectAsState()
					XposedModulesContent(
						state,
						XposedModulesActions(modules::setEnabled, { scopeFor = it }, modules::setQuery, modules::refresh, modules::dismissMessage),
					)
				}
				tab == XposedTab.LOGS -> LogsPage(env)
				else -> SettingsPage(env)
			}
		}
	}

	/** The scope picker for [packageName] on its own, for a host that wants no tabs. */
	@Composable
	fun ScopePicker(env: XposedEnvironment, packageName: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
		val pending by env.rebootPending.collectAsState()
		XposedFrame(XposedTab.MODULES, {}, pending, env.callbacks.onSoftReboot?.let { { env.softReboot() } }, modifier, hideTabs = true) {
			ScopePage(env, packageName, onBack)
		}
	}
}

/** Tabs above, a reboot banner when a write is waiting, then the page. */
@Composable
internal fun XposedFrame(
	tab: XposedTab,
	onTab: (XposedTab) -> Unit,
	rebootPending: Boolean,
	onReboot: (() -> Unit)?,
	modifier: Modifier = Modifier,
	hideTabs: Boolean = false,
	content: @Composable () -> Unit,
) {
	Column(modifier.fillMaxSize().padding(horizontal = Space.S5, vertical = Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
		if (!hideTabs) {
			Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
				TabChip(tab == XposedTab.MODULES, { onTab(XposedTab.MODULES) }, "Modules", AppIcons.Modules)
				TabChip(tab == XposedTab.LOGS, { onTab(XposedTab.LOGS) }, "Logs", AppIcons.Root)
				TabChip(tab == XposedTab.SETTINGS, { onTab(XposedTab.SETTINGS) }, "Settings", AppIcons.Settings)
			}
		}
		if (rebootPending) RebootBanner(onReboot)
		content()
	}
}

@Composable
private fun TabChip(selected: Boolean, onClick: () -> Unit, label: String, glyph: androidx.compose.ui.graphics.vector.ImageVector) {
	FilterChip(selected, onClick, { Text(label) }, leadingIcon = { Icon(glyph, null, Modifier.size(18.dp)) })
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
			onRefresh = vm::refresh, onDismissMessage = vm::dismissMessage,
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
	val resolver = LocalContext.current.contentResolver
	val scope = rememberCoroutineScope()
	val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
		if (uri != null) scope.launch {
			val text = produce()
			if (text != null) onSaved(writeText(resolver, uri, text))
		}
	}
	val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
		if (uri != null) scope.launch { readText(resolver, uri)?.let(onOpened) }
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

private suspend fun readText(resolver: ContentResolver, uri: Uri): String? = withContext(Dispatchers.IO) {
	try {
		resolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
	} catch (_: java.io.IOException) {
		null
	}
}
