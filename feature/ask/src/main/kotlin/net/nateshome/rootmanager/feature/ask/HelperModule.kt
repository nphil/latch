package net.nateshome.rootmanager.feature.ask

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.map
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.guarded
import net.nateshome.rootmanager.core.parse.ModuleProp
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.shell.ShellEvent
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

enum class HelperStatus {
	NOT_INSTALLED,

	/** An older version is installed. */
	OUTDATED,
	CURRENT,
}

/**
 * The bundled helper module (`rootmanager_helper.zip`, built from `src/helper`): its status, and
 * installing it through the active engine. The module starts at the next boot.
 * [zip] opens the bundled file (the app passes the asset); [workDir] is a folder the app owns,
 * where the zip is placed for the engine to read.
 */
class HelperModule(
	private val engine: RootEngine,
	private val shell: RootShell,
	private val zip: () -> InputStream,
	private val workDir: File,
) {
	/** Version code of the bundled module. */
	val bundledVersionCode: Int by lazy {
		val text = ZipInputStream(zip()).use { z ->
			generateSequence { z.nextEntry }.first { it.name == "module.prop" }
			z.readBytes().decodeToString()
		}
		ModuleProp.parse(text)["versionCode"]?.toIntOrNull() ?: -1
	}

	suspend fun status(): Outcome<HelperStatus> {
		val bundled = withContext(Dispatchers.IO) { bundledVersionCode }
		return engine.guarded(Capability.MODULES) {
			engine.modules().map { rows ->
				val mine = rows.firstOrNull { it.id == HelperState.MODULE_ID && !it.pendingRemove }
				when {
					mine == null -> HelperStatus.NOT_INSTALLED
					mine.versionCode < bundled -> HelperStatus.OUTDATED
					else -> HelperStatus.CURRENT
				}
			}
		}
	}

	/** Writes the helper's config for the active engine. */
	suspend fun writeConf(conf: AskConf): Boolean = shell.run(conf.writeCommand()).isSuccess

	/**
	 * Writes [conf], then installs the bundled module with the engine's installer. Console lines,
	 * then one [ShellEvent.Exit]; non-zero when the config could not be written.
	 */
	fun install(conf: AskConf): Flow<ShellEvent> = flow {
		if (!writeConf(conf)) {
			emit(ShellEvent.Line("Could not write the helper config", isError = true))
			emit(ShellEvent.Exit(1))
			return@flow
		}
		val file = File(workDir, HelperState.ASSET_NAME)
		workDir.mkdirs()
		zip().use { input -> file.outputStream().use { input.copyTo(it) } }
		try {
			emitAll(engine.installModule(file.path))
		} finally {
			file.delete()
		}
	}.flowOn(Dispatchers.IO)
}
