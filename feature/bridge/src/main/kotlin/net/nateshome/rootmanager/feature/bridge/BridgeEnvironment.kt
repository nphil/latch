package net.nateshome.rootmanager.feature.bridge

import kotlinx.serialization.Serializable
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.core.xposed.XposedFramework

/**
 * What the Hardware bridge screen needs from the app. [settings] is what the user chose last (the app keeps it in
 * a small file; [saveSettings] replaces it). [initial] and [onSnapshot] carry the last read, so the screen opens on
 * it and refreshes in place. [installedPackages] says which browsers are on the device.
 */
class BridgeEnvironment(
	val shell: RootShell,
	val framework: XposedFramework,
	/** This app's package: it is the Xposed module that carries the hooks. */
	val ownPackage: String,
	val settings: BridgeSettings,
	val saveSettings: (BridgeSettings) -> Unit,
	val installedPackages: () -> Set<String>,
	/** Opens Setup, where the helper module is installed or updated. */
	val onOpenSetup: () -> Unit,
	val initial: BridgeSnapshot? = null,
	val onSnapshot: (BridgeSnapshot) -> Unit = {},
	val clockMillis: () -> Long = System::currentTimeMillis
) {
	/** Writes the config the helper and the hooks read, from [settings]. Quiet and safe to repeat. */
	suspend fun writeConfig(settings: BridgeSettings): Boolean =
		shell.run(BridgeCommands.write(BridgeFiles.CONFIG, BridgeConfig.of(settings).render())).isSuccess
}

/** Whether the helper module carries the bridge worker. */
enum class HelperCheck { MISSING, OUTDATED, READY }

/** Whether the system hooks are on and loaded: [OFF] the module or its system scope is not on, [RESTART] on but not yet started. */
enum class HookCheck { OFF, RESTART, ACTIVE }

/** The last read, kept in the app's files folder so the screen opens on it. */
@Serializable
data class BridgeSnapshot(
	val events: List<BridgeEvent>,
	val helper: HelperCheck,
	val hook: HookCheck,
	val attached: Int,
	val at: Long,
	val hooks: List<HookStatus> = emptyList()
)
