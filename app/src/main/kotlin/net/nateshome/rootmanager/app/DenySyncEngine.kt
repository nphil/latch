package net.nateshome.rootmanager.app

import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.MultiuserMode
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.feature.ask.HelperState

/**
 * The engine the whole app uses: every call goes to [inner], and after a grant changes the
 * helper module's remembered-deny markers are rewritten from the engine's own table, so the
 * helper never opens a window for an app that was denied.
 */
class DenySyncEngine(
	private val inner: RootEngine,
	private val shell: RootShell,
	private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
	/** Runs after any grant changed (Hide root keeps its list of root tools in step). Must not wait for long. */
	private val onGrantsChanged: () -> Unit = {}
) : RootEngine by inner {
	override suspend fun setGrant(grant: Grant): Outcome<Unit> = inner.setGrant(grant).also { if (it.isOk) changed() }

	override suspend fun updateGrant(expected: Grant, next: Grant): Outcome<Unit> =
		inner.updateGrant(expected, next).also { if (it.isOk) changed() }

	override suspend fun revokeGrant(uid: Int): Outcome<Unit> = inner.revokeGrant(uid).also { if (it.isOk) changed() }

	private suspend fun changed() {
		sync()
		onGrantsChanged()
	}

	override suspend fun setSetting(key: String, value: Int): Outcome<Unit> =
		inner.setSetting(key, value).also { if (it.isOk && key == SettingKey.MULTIUSER_MODE) sync() }

	/**
	 * Rewrites the markers from the current grants, and the helper's multiuser file from the engine's
	 * multiuser setting (when it has one). Quiet when the engine cannot list its grants.
	 */
	suspend fun sync() {
		val grants = inner.grants().getOrNull() ?: return
		val mode = inner.settings().getOrNull()?.get(SettingKey.MULTIUSER_MODE)?.let { raw -> MultiuserMode.entries.firstOrNull { it.raw == raw } }
		shell.run(HelperState.syncDeny(grants, nowSeconds(), mode))
	}
}
