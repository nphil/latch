package net.nateshome.rootmanager.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.data.RootUseNotice
import net.nateshome.rootmanager.core.data.Settings
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.SuAction
import net.nateshome.rootmanager.core.engine.SuLogEntry
import net.nateshome.rootmanager.core.engine.supports

/** One line to show: [label] used root, or was denied it. */
data class RootUseLine(val uid: Int, val label: String, val denied: Boolean) {
	val text: String get() = if (denied) "$label was denied root" else "$label used root"
}

/** What [RootUseNotices.plan] decided: the newest row now handled, and the lines to show. */
data class RootUsePlan(val lastRowId: Long, val lines: List<RootUseLine>)

/**
 * Picks the recorded root uses worth a notice. Rows are handled once (by row id); this app and uid 0 are
 * never shown; an app whose switch is off is skipped; and one app gets at most one notice of each kind per
 * [BURST_MILLIS], so a script that calls `su` in a loop is one notice, not hundreds.
 * [ownAppId] is this app's uid inside its user; a row from any user's copy of it is skipped.
 */
class RootUseNotices(private val ownAppId: Int, private val clockMillis: () -> Long = System::currentTimeMillis) {
	private val shown = HashMap<Pair<Int, Boolean>, Long>()

	fun plan(entries: List<SuLogEntry>, lastRowId: Long, off: Set<Int>): RootUsePlan {
		val newest = entries.maxOfOrNull { it.id } ?: return RootUsePlan(if (lastRowId == AppSettings.NO_ROW) 0 else lastRowId, emptyList())
		// First look: remember where the history ends. A history that restarted (newest row older than the
		// remembered one) is a new recorder: start from its end too.
		if (lastRowId == AppSettings.NO_ROW || newest < lastRowId) return RootUsePlan(newest, emptyList())
		val now = clockMillis()
		val lines = ArrayList<RootUseLine>()
		for (e in entries.filter { it.id > lastRowId }.sortedBy { it.id }) {
			if (e.fromUid == 0 || e.fromUid % USER_RANGE == ownAppId || e.fromUid in off) continue
			if (now - e.timeMillis > STALE_MILLIS) continue
			val denied = when (e.action) {
				SuAction.ALLOW, SuAction.RESTRICT -> false
				SuAction.DENY -> true
				SuAction.ASK -> continue
			}
			val key = e.fromUid to denied
			if (shown[key]?.let { now - it < BURST_MILLIS } == true) continue
			shown[key] = now
			lines += RootUseLine(e.fromUid, e.appName.ifBlank { e.packageName }.ifBlank { "uid ${e.fromUid}" }, denied)
		}
		return RootUsePlan(newest, lines)
	}

	companion object {
		const val BURST_MILLIS = 10_000L
		/** A row older than this was not "just now" (the phone slept, the app was stopped). */
		const val STALE_MILLIS = 60_000L
		private const val USER_RANGE = 100_000
	}
}

/**
 * Shows the new rows of the helper's copy of the recorder's history as the setting says. No root: a root
 * request of our own would be recorded and wake the helper again. One run at a time; a broadcast that
 * arrives meanwhile is dropped (the running pass reads everything the helper copied). Nothing is read
 * while notices are off.
 */
class RootUseHandler(
	private val read: () -> List<SuLogEntry>?,
	private val settings: Settings,
	private val notices: RootUseNotices,
	private val show: (RootUseNotice, List<RootUseLine>) -> Unit
) {
	private val lock = Mutex()

	suspend fun handle() {
		if (!lock.tryLock()) return
		try {
			val s = settings.flow.first()
			if (s.rootUseNotice == RootUseNotice.OFF) return
			val log = withContext(Dispatchers.IO) { read() } ?: return
			val plan = notices.plan(log, s.rootUseLastRowId, s.rootUseNoticeOffUids)
			if (plan.lastRowId != s.rootUseLastRowId) settings.update { it.copy(rootUseLastRowId = plan.lastRowId) }
			if (plan.lines.isNotEmpty()) show(s.rootUseNotice, plan.lines)
		} finally {
			lock.unlock()
		}
	}
}

/**
 * Turns off the engine's own history and alert for this app's grant: every routine root shell of ours would
 * otherwise add a row to the recorder, and the helper would see a use that is only us. Compare-and-set, so a
 * row changed meanwhile is left alone. Does nothing when there is no such row or nothing to turn off.
 */
suspend fun quietOwnGrant(engine: RootEngine, ownUid: Int) {
	if (!engine.supports(Capability.GRANTS)) return
	val rows = engine.grants().getOrNull() ?: return
	val row = rows.firstOrNull { it.uid == ownUid } ?: rows.firstOrNull { it.uid == ownUid % 100_000 } ?: return
	if (!row.logging && !row.notify) return
	engine.updateGrant(row, row.copy(logging = false, notify = false))
}
