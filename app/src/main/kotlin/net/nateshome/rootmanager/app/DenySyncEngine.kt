package net.nateshome.rootmanager.app

import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.RootEngine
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
	private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 }
) : RootEngine by inner {
	override suspend fun setGrant(grant: Grant): Outcome<Unit> = inner.setGrant(grant).also { if (it.isOk) sync() }

	override suspend fun revokeGrant(uid: Int): Outcome<Unit> = inner.revokeGrant(uid).also { if (it.isOk) sync() }

	/** Rewrites the markers from the current grants. Quiet when the engine cannot list them. */
	suspend fun sync() {
		val grants = inner.grants().getOrNull() ?: return
		shell.run(HelperState.syncDeny(grants, nowSeconds()))
	}
}
