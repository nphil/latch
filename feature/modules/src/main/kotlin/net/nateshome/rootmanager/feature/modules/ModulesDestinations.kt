package net.nateshome.rootmanager.feature.modules

import android.content.ContentResolver
import net.nateshome.rootmanager.core.io.PickLimits
import net.nateshome.rootmanager.core.io.copyToFileLimited
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.shell.Destinations

/** The Modules place of the app shell. Wire one of these per [ModulesViewModel]. */
object ModulesDestinations {
	/** The shell destination id this screen fills. */
	const val ID = Destinations.MODULES

	/**
	 * The file picker and its confirm dialog for installing modules from zip files. Returns the action for the app's
	 * header (the one place Install lives), or null while the engine cannot install. Call it where the Modules tab is composed.
	 */
	@Composable
	fun rememberInstallFromFile(viewModel: ModulesViewModel): (() -> Unit)? {
		val state by viewModel.state.collectAsState()
		val resolver = LocalContext.current.contentResolver
		var picked by remember { mutableStateOf<List<Uri>>(emptyList()) }
		val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked = it }
		if (picked.isNotEmpty()) {
			val sources = remember(picked) { picked.map { zipSource(resolver, it) } }
			AlertDialog(
				onDismissRequest = { picked = emptyList() },
				icon = { Icon(AppIcons.Download, null) },
				title = { Text(if (sources.size == 1) "Install module?" else "Install ${sources.size} modules?") },
				text = { Text(sources.joinToString("\n") { it.name }) },
				confirmButton = {
					TextButton(onClick = { viewModel.enqueueInstall(sources); picked = emptyList() }) { Text("Install") }
				},
				dismissButton = { TextButton(onClick = { picked = emptyList() }) { Text("Cancel") } },
			)
		}
		return if ((state as? Loadable.Ready)?.value?.canInstall == true) ({ picker.launch(ZIP_TYPES) }) else null
	}

	/** The installed modules: filters, sort, list and detail, and the install console on top. Header-less; the app supplies the header and tabs. */
	@Composable
	fun Installed(viewModel: ModulesViewModel, modifier: Modifier = Modifier, initialKey: String? = null) {
		val state by viewModel.state.collectAsState()
		val console by viewModel.console.collectAsState()
		val resolver = LocalContext.current.contentResolver
		val scope = rememberCoroutineScope()

		val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
			if (uri != null) {
				val text = viewModel.logText()
				scope.launch(Dispatchers.IO) {
					resolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
				}
			}
		}

		ModulesContent(
			state, console, modifier,
			initialSelectedKey = initialKey?.let { id ->
				(state as? Loadable.Ready)?.value?.items?.firstOrNull { it.id == id }?.key
			},
			actions = ModulesActions(
				onFilter = viewModel::setFilter,
				onToggle = viewModel::setEnabled,
				onRemove = viewModel::setRemoved,
				onRunAction = viewModel::runAction,
				onUpdate = viewModel::update,
				onOpenWebUi = viewModel::openWebUi,
				onOpenScope = viewModel::openScope,
				onChooseApps = viewModel::chooseApps,
				onRetry = viewModel::retryFailed,
				onRefresh = viewModel::refresh,
				onReboot = viewModel::reboot,
				onDismissMessage = viewModel::dismissMessage,
				onOpenConsole = viewModel::openConsole,
				onCloseConsole = viewModel::closeConsole,
				onSelectJob = viewModel::selectJob,
				onSort = viewModel::setSort,
				onReverse = viewModel::toggleReverse,
				onPinUpdates = viewModel::setPinUpdates,
				onPinEnabled = viewModel::setPinEnabled,
				onToggleSelect = viewModel::toggleSelect,
				onTapRow = viewModel::tapRow,
				onSelectAll = viewModel::selectAll,
				onClearSelection = viewModel::clearSelection,
				onBulkEnable = viewModel::setSelectedEnabled,
				onSaveLog = { saver.launch(viewModel.logFileName()) },
			),
		)
	}

	private val ZIP_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
}

/** A picked content URI as an install source: shows its file name, copies its bytes to the cache file. */
fun zipSource(resolver: ContentResolver, uri: Uri): ZipSource {
	val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
		if (it.moveToFirst()) it.getString(0) else null
	} ?: uri.lastPathSegment ?: "module.zip"
	return ZipSource(name) { dest ->
		withContext(Dispatchers.IO) {
			val input = resolver.openInputStream(uri) ?: return@withContext Outcome.err(OpError.Failed("Could not open $name"))
			try {
				input.use { it.copyToFileLimited(dest, PickLimits.ZIP) }
				Outcome.unit
			} catch (e: java.io.IOException) {
				Outcome.err(OpError.Failed(e.message ?: "Could not read $name"))
			}
		}
	}
}
