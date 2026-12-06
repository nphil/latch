package net.nateshome.rootmanager.feature.ask

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.nateshome.rootmanager.core.apps.AppSigners
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.MultiuserMode
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.ui.screens.AskChoice
import android.os.SystemClock
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** One-shot things the activity has to do. */
sealed interface AskUiEvent {
	/** Open the app's launcher screen; [more] is true when other requests are still waiting. */
	data class Reopen(val app: AppIdentity, val more: Boolean) : AskUiEvent
	data object Finish : AskUiEvent
	data class Failed(val message: String) : AskUiEvent
}

/**
 * Runs the [AskMachine] against the real world: the engine's grant calls, the audit log and the
 * helper's deny markers, and tells the person what was decided as the engine's notification setting
 * says (MG-28). Requests ([submit]) are handled in arrival order.
 * [apps] names the app behind a uid (not installed: nothing to ask about).
 *
 * An allow waits for the device lock when [auth] says the setting is on (cancelled or timed out
 * after [authTimeoutMillis]: nothing is stored). Before any row is written the uid's packages and
 * their [signers] are looked up again; a uid that now belongs to something else stores nothing.
 * Requests are keyed the way the engine's multiuser mode says ([PolicyKey]).
 * Countdowns and repeat suppression run on [elapsed] (monotonic); [clock] (epoch) is for stored expiry and the audit log only.
 */
class AskController(
	private val engine: RootEngine,
	private val shell: RootShell,
	private val audit: AuditLog,
	private val scope: CoroutineScope,
	private val apps: InstalledApps,
	private val notifier: AskNotifier,
	private val auth: AskAuth,
	private val signers: AppSigners,
	private val clock: () -> Long = System::currentTimeMillis,
	private val elapsed: () -> Long = SystemClock::elapsedRealtime,
	private val authTimeoutMillis: Long = AskRules.TIMEOUT_SECONDS * 1000L,
) {
	private val lock = Any()
	private val _state = MutableStateFlow(AskState())
	private val _events = Channel<AskUiEvent>(Channel.UNLIMITED)
	private class Request(val uid: Int, val via: String?)

	private val incoming = Channel<Request>(Channel.UNLIMITED)
	private val known = ConcurrentHashMap<Int, AppIdentity>()
	private val vias = ConcurrentHashMap<Int, String>()

	val state: StateFlow<AskState> = _state
	val events: Flow<AskUiEvent> = _events.receiveAsFlow()

	init {
		scope.launch { for (request in incoming) admit(request.uid, request.via) }
	}

	/** The app behind the request on screen. */
	fun identity(uid: Int): AppIdentity? = known[uid]

	/** What started the request on screen (already cleaned), or null when that was not known. */
	fun via(uid: Int): String? = vias[uid]

	/** A refused attempt reached the activity. [via] is [RequesterPreview.clean] of what the helper found, if anything. */
	fun submit(uid: Int, via: String? = null) {
		incoming.trySend(Request(uid, via))
	}

	/** Taps carry the [AskState.token] of the request they were drawn for; any other request ignores them. */
	fun setRemember(token: Long, remember: Boolean) = dispatch(AskEvent.RememberChanged(token, remember))
	fun choose(token: Long, choice: AskChoice) = dispatch(AskEvent.Chose(token, choice, elapsed()))
	fun dismiss() = dispatch(AskEvent.Dismissed(elapsed()))
	fun reopen(token: Long) = dispatch(AskEvent.ReopenTapped(token, elapsed()))
	fun done(token: Long) = dispatch(AskEvent.DoneTapped(token, elapsed()))

	/** Counts the window down while it is up; call once. */
	fun startTicker(periodMillis: Long = 500) {
		scope.launch {
			while (isActive) {
				delay(periodMillis)
				dispatch(AskEvent.Tick(elapsed()))
			}
		}
	}

	private suspend fun admit(uid: Int, via: String?) {
		val now = clock()
		val rows = engine.grants().getOrNull()
		val mode = mode()
		val key = PolicyKey.of(uid, mode)
		if (rows != null) syncMarkers(rows, now, mode)
		val app = if (key == null) null else resolve(uid, key)
		val skip = key?.let { SkipRules.check(it, now / 1000, rows.orEmpty(), emptyMap()) }
		if (key == null || skip != null || app == null) {
			closeIfIdle()
			return
		}
		known[uid] = app
		// A request that shows up again keeps what it had; one that opens a fresh window never shows an older request's line.
		if (via != null) vias[uid] = via else if (_state.value.stage == Stage.IDLE) vias.remove(uid)
		dispatch(AskEvent.Arrived(uid, elapsed()))
		// The machine drops a repeat of a uid it asked less than 60 s ago.
		closeIfIdle()
	}

	/** The engine's multiuser mode now (it can change while the window is up). */
	private suspend fun mode(): MultiuserMode =
		PolicyKey.modeOf(engine.settings().getOrNull()?.get(SettingKey.MULTIUSER_MODE))

	/**
	 * Who owns [uid] right now. Owner-managed requests from another user are named by the owner's copy
	 * of the app (same app id, same package) when that user's own copy is not in the list.
	 */
	private suspend fun resolve(uid: Int, key: Int): AppIdentity? {
		val all = apps.load()
		val app = AppIdentity.of(uid, all) ?: if (key != uid) AppIdentity.of(key, all)?.copy(uid = uid) else null
		return app?.copy(signers = signers.digests(app.packages))
	}

	/** An activity opened for a request that does not get a window has nothing to show. */
	private fun closeIfIdle() {
		if (_state.value.stage == Stage.IDLE) _events.trySend(AskUiEvent.Finish)
	}

	/** Brings the helper's `deny/` folder in line with the engine's rows. */
	private suspend fun syncMarkers(rows: List<Grant>, now: Long, mode: MultiuserMode): Boolean =
		shell.run(HelperState.syncDeny(rows, now / 1000, mode)).isSuccess

	internal fun dispatch(event: AskEvent) {
		val step = synchronized(lock) {
			AskMachine.reduce(_state.value, event).also { _state.value = it.state }
		}
		for (effect in step.effects) run(effect, step.state)
	}

	private fun run(effect: AskEffect, after: AskState) {
		when (effect) {
			is AskEffect.Persist -> scope.launch {
				val ok = try {
					persist(effect.uid, effect.decision)
				} catch (e: CancellationException) {
					throw e
				} catch (e: IOException) {
					_events.trySend(AskUiEvent.Failed(e.message ?: "Could not save"))
					false
				}
				dispatch(AskEvent.Saved(effect.token, ok, elapsed()))
			}
			is AskEffect.Reopen -> known[effect.uid]?.let { _events.trySend(AskUiEvent.Reopen(it, after.stage != Stage.IDLE)) }
			AskEffect.Finish -> _events.trySend(AskUiEvent.Finish)
		}
	}

	/**
	 * Writes the decision's policy row (if it has one) and the audit entry. False when the row could not
	 * be written: not confirmed, the app behind the uid changed, or the engine refused.
	 */
	private suspend fun persist(uid: Int, decision: Decision): Boolean {
		var error: String? = null
		if (decision.allows && auth.required() && withTimeoutOrNull(authTimeoutMillis) { auth.confirm(AUTH_TITLE) } != true) {
			error = "Not confirmed with the device lock"
		}
		// After the lock screen: the 10 minutes start now, and the engine's mode may have changed meanwhile.
		val now = clock()
		val app = known[uid]
		val mode = mode()
		val key = PolicyKey.of(uid, mode)
		var detail = "uid $uid"
		vias[uid]?.let { detail += "; started by $it" }
		if (decision.storesRow) {
			if (error == null && key == null) error = "No policy for this app in the engine's multiuser mode"
			if (error == null && key != null && !sameApp(app, resolve(uid, key))) error = "The app behind this request changed"
			if (error == null && key != null) {
				val grant = decision.grant(key, now / 1000)?.copy(packages = app?.packages.orEmpty())
				if (grant != null) error = engine.setGrant(grant).errorOrNull()?.message
				if (error == null) {
					val rows = engine.grants().getOrNull()
					if (rows != null && !syncMarkers(rows, now, mode)) detail += "; deny marker not written"
				}
			}
		}
		if (error != null) {
			detail += "; $error"
			_events.trySend(AskUiEvent.Failed(error))
		}
		audit.append(
			AuditEntry(
				timeMillis = now,
				source = "ask",
				action = decision.audit,
				target = app?.auditTarget ?: "uid $uid",
				detail = detail,
				ok = error == null,
			)
		)
		if (error == null) announce(uid, decision, app)
		return error == null
	}

	private fun sameApp(before: AppIdentity?, after: AppIdentity?): Boolean =
		before != null && after != null && before.packages == after.packages && before.signers == after.signers

	/** An allowed/denied notice, in the way the engine's `su_notification` setting asks for. */
	private suspend fun announce(uid: Int, decision: Decision, app: AppIdentity?) {
		val raw = engine.settings().getOrNull()?.get(SettingKey.SU_NOTIFICATION)
		val delivery = AskNotice.delivery(raw, notifier.canPostNotifications())
		if (delivery != NoticeDelivery.NONE) notifier.show(delivery, uid, AskNotice.text(app, uid, decision))
	}

	private companion object {
		const val AUTH_TITLE = "Confirm root access change"
	}
}
