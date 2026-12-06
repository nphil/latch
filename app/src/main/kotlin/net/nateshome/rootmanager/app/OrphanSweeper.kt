package net.nateshome.rootmanager.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.feature.ask.OrphanGrants

/** Deletes root grants whose app is gone from every Android user, so a reused uid starts with none. */
class OrphanSweeper(private val engine: RootEngine, private val shell: RootShell, private val audit: AuditLog) {
	/** Returns the uids removed. A failed or empty package list removes nothing. */
	suspend fun sweep(source: String = "sweep"): List<Int> {
		val listing = shell.run("pm list packages -U --user all")
		if (!listing.isSuccess) return emptyList()
		val installed = OrphanGrants.installedUids(listing.out)
		val rows = (engine.grants() as? Outcome.Ok)?.value ?: return emptyList()
		val names = OrphanGrants.packagesByUid(listing.out)
		val removed = ArrayList<Int>()
		for (uid in OrphanGrants.orphans(rows, installed)) {
			val ok = engine.revokeGrant(uid).isOk
			val pkg = rows.firstOrNull { it.uid == uid }?.packages?.firstOrNull() ?: names[uid] ?: "uid $uid"
			audit.append(AuditEntry(System.currentTimeMillis(), source, "revoke", pkg, "Removed root for uninstalled $pkg", ok))
			if (ok) removed += uid
		}
		return removed
	}
}

/** PACKAGE_FULLY_REMOVED: sweeps at once, so the uid's grant is gone before Android can reuse the uid. */
class PackageRemovedReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		if (intent.action != Intent.ACTION_PACKAGE_FULLY_REMOVED) return
		val pending = goAsync()
		val graph = (context.applicationContext as RootManagerApp).graph
		CoroutineScope(Dispatchers.IO).launch {
			try {
				graph.orphanSweeper.sweep("package removed")
			} finally {
				pending.finish()
			}
		}
	}
}
