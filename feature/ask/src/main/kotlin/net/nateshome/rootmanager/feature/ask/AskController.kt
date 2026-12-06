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
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.SettingKey
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.ui.screens.AskChoice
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
 */
class AskController(
	private val engine: RootEngine,
	private val shell: RootShell,
	private val audit: AuditLog,
	private val scope: CoroutineScope,
	private val apps: InstalledApps,
	private val notifier: AskNotifier,
	private val clock: () -> Long = System::currentTimeMillis,
) {
	private val lock = Any()
	private val _state = MutableStateFlow(AskState())
	private val _events = Channel<AskUiEvent>(Channel.UNLIMITED)
	private val incoming = Channel<Int>(Channel.UNLIMITED)
	private val known = ConcurrentHashMap<Int, AppIdentity>()

	val state: StateFlow<AskState> = _state
	val events: Flow<AskUiEvent> = _events.receiveAsFlow()

	init {
		scope.launch { for (uid in incoming) admit(uid) }
	}

	/** The app behind the request on screen. */
	fun identity(uid: Int): AppIdentity? = known[uid]

	/** A refused attempt reached the activity. */
	fun submit(uid: Int) {
		incoming.trySend(uid)
	}

	fun setRemember(remember: Boolean) = dispatch(AskEvent.RememberChanged(remember))
	fun choose(choice: AskChoice) = dispatch(AskEvent.Chose(choice, clock()))
	fun dismiss() = dispatch(AskEvent.Dismissed(clock()))
	fun reopen() = dispatch(AskEvent.ReopenTapped(clock()))
	fun done() = dispatch(AskEvent.DoneTapped(clock()))

	/** Counts the window down while it is up; call once. */
	fun startTicker(periodMillis: Long = 500) {
		scope.launch {
			while (isActive) {
				delay(periodMillis)
				dispatch(AskEvent.Tick(clock()))
			}
		}
	}

	private suspend fun admit(uid: Int) {
		val now = clock()
		val rows = engine.grants().getOrNull()
		if (rows != null) syncMarkers(rows, now)
		val app = AppIdentity.of(uid, apps.load())
		val skip = SkipRules.check(uid, now / 1000, rows.orEmpty(), emptyMap())
		if (skip != null || app == null) {
			closeIfIdle()
			return
		}
		known[uid] = app
		dispatch(AskEvent.Arrived(uid, now))
		// The machine drops a repeat of a uid it asked less than 60 s ago.
		closeIfIdle()
	}

	/** An activity opened for a request that does not get a window has nothing to show. */
	private fun closeIfIdle() {
		if (_state.value.stage == Stage.IDLE) _events.trySend(AskUiEvent.Finish)
	}

	/** Brings the helper's `deny/` folder in line with the engine's rows. */
	private suspend fun syncMarkers(rows: List<Grant>, now: Long): Boolean =
		shell.run(HelperState.syncDeny(rows, now / 1000)).isSuccess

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
				dispatch(AskEvent.Saved(ok, clock()))
			}
			is AskEffect.Reopen -> known[effect.uid]?.let { _events.trySend(AskUiEvent.Reopen(it, after.stage != Stage.IDLE)) }
			AskEffect.Finish -> _events.trySend(AskUiEvent.Finish)
		}
	}

	/** Writes the decision's policy row (if it has one) and the audit entry. False when the row could not be written. */
	private suspend fun persist(uid: Int, decision: Decision): Boolean {
		val now = clock()
		val app = known[uid]
		val grant = decision.grant(uid, now / 1000)?.copy(packages = app?.packages.orEmpty())
		var error: String? = null
		var detail = "uid $uid"
		if (grant != null) {
			error = engine.setGrant(grant).errorOrNull()?.message
			if (error == null) {
				val rows = engine.grants().getOrNull()
				if (rows != null && !syncMarkers(rows, now)) detail += "; deny marker not written"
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
				target = app?.packageText ?: "uid $uid",
				detail = detail,
				ok = error == null,
			)
		)
		if (error == null) announce(uid, decision, app)
		return error == null
	}

	/** An allowed/denied notice, in the way the engine's `su_notification` setting asks for. */
	private suspend fun announce(uid: Int, decision: Decision, app: AppIdentity?) {
		val raw = engine.settings().getOrNull()?.get(SettingKey.SU_NOTIFICATION)
		val delivery = AskNotice.delivery(raw, notifier.canPostNotifications())
		if (delivery != NoticeDelivery.NONE) notifier.show(delivery, uid, AskNotice.text(app, uid, decision))
	}
}
