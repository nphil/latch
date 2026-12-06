package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.ui.screens.AskChoice

enum class Stage {
	/** Nothing on screen. */
	IDLE,

	/** Waiting for a choice. */
	ASKING,

	/** A decision is being written; the window stays as it was. */
	SAVING,

	/** Allowed; offering Reopen. */
	ALLOWED,
}

/**
 * Everything the Ask window needs, as one immutable value. Times are milliseconds on a monotonic
 * clock (the app passes elapsed-realtime), so changing the wall clock cannot stretch or cut a countdown.
 * A new window starts with "remember" ticked (Always allow / Always deny); unticked, allow is a short grant and deny stores nothing.
 * [queue] holds uids waiting behind [uid]; [shownAt] remembers when each uid last got a window.
 */
data class AskState(
	val stage: Stage = Stage.IDLE,
	val uid: Int = -1,
	val remember: Boolean = false,
	val deadlineMillis: Long = 0,
	val secondsLeft: Int = 0,
	/** Decided but not yet saved (SAVING) or just saved (ALLOWED). */
	val decision: Decision? = null,
	val queue: List<Int> = emptyList(),
	val shownAt: Map<Int, Long> = emptyMap(),
	/** Names the request on screen. Every tap carries the token it was drawn for; a stale one is ignored. */
	val token: Long = 0,
	val nextToken: Long = 1,
)

sealed interface AskEvent {
	/** A refused attempt reached the activity. */
	data class Arrived(val uid: Int, val nowMillis: Long) : AskEvent
	data class RememberChanged(val token: Long, val remember: Boolean) : AskEvent
	data class Chose(val token: Long, val choice: AskChoice, val nowMillis: Long) : AskEvent

	/** The clock moved; sent about twice a second while a window is up. */
	data class Tick(val nowMillis: Long) : AskEvent

	/** Back pressed. */
	data class Dismissed(val nowMillis: Long) : AskEvent

	/** The decision was written ([ok]) or could not be. */
	data class Saved(val token: Long, val ok: Boolean, val nowMillis: Long) : AskEvent
	data class ReopenTapped(val token: Long, val nowMillis: Long) : AskEvent
	data class DoneTapped(val token: Long, val nowMillis: Long) : AskEvent
}

sealed interface AskEffect {
	/** Write [decision] for [uid] (policy row if it has one) and append the audit entry; then send Saved. */
	data class Persist(val token: Long, val uid: Int, val decision: Decision) : AskEffect

	/** Open the app's launcher screen. */
	data class Reopen(val uid: Int) : AskEffect

	/** Nothing left to show: close the activity. */
	data object Finish : AskEffect
}

data class AskStep(val state: AskState, val effects: List<AskEffect> = emptyList())

/**
 * The Ask flow as a pure state machine (PLAN D3). Requests are shown one at a time in arrival
 * order. Each window waits [AskRules.TIMEOUT_SECONDS]; no choice, or back, is a deny that stores
 * nothing. Allow offers Reopen because the first attempt was already refused.
 */
object AskMachine {
	private const val TIMEOUT_MILLIS = AskRules.TIMEOUT_SECONDS * 1000L
	private const val REPEAT_MILLIS = AskRules.REPEAT_WINDOW_SECONDS * 1000L

	fun reduce(s: AskState, e: AskEvent): AskStep = when (e) {
		is AskEvent.Arrived -> arrived(s, e)
		is AskEvent.RememberChanged ->
			if (s.stage == Stage.ASKING && e.token == s.token) AskStep(s.copy(remember = e.remember)) else AskStep(s)
		is AskEvent.Chose -> chose(s, e)
		is AskEvent.Tick -> tick(s, e.nowMillis)
		is AskEvent.Dismissed -> when (s.stage) {
			Stage.ASKING -> decide(s, Decision.DENIED_DISMISSED)
			Stage.ALLOWED -> advance(s, e.nowMillis)
			Stage.IDLE -> AskStep(s, listOf(AskEffect.Finish))
			Stage.SAVING -> AskStep(s)
		}
		is AskEvent.Saved ->
			if (s.stage != Stage.SAVING || e.token != s.token) {
				AskStep(s)
			} else if (e.ok && s.decision?.allows == true) {
				AskStep(s.copy(stage = Stage.ALLOWED, deadlineMillis = e.nowMillis + TIMEOUT_MILLIS, secondsLeft = AskRules.TIMEOUT_SECONDS))
			} else {
				advance(s, e.nowMillis)
			}
		is AskEvent.ReopenTapped ->
			if (s.stage == Stage.ALLOWED && e.token == s.token) advance(s, e.nowMillis, AskEffect.Reopen(s.uid)) else AskStep(s)
		is AskEvent.DoneTapped ->
			if (s.stage == Stage.ALLOWED && e.token == s.token) advance(s, e.nowMillis) else AskStep(s)
	}

	private fun arrived(s: AskState, e: AskEvent.Arrived): AskStep {
		val uid = e.uid
		if (!SkipRules.isAskable(uid)) return AskStep(s)
		if ((s.stage != Stage.IDLE && s.uid == uid) || uid in s.queue) return AskStep(s)
		val last = s.shownAt[uid]
		if (last != null && e.nowMillis - last in 0 until REPEAT_MILLIS) return AskStep(s)
		return if (s.stage == Stage.IDLE) AskStep(open(s, uid, e.nowMillis)) else AskStep(s.copy(queue = s.queue + uid))
	}

	private fun chose(s: AskState, e: AskEvent.Chose): AskStep {
		// Only the request the tap was drawn for can take it; a tap on a window that already moved on is dropped.
		if (s.stage != Stage.ASKING || e.token != s.token) return AskStep(s)
		// A tap after the countdown ran out is a late tap on a window the person saw expire.
		if (e.nowMillis >= s.deadlineMillis) return tick(s, e.nowMillis)
		return decide(
			s,
			when (e.choice) {
				AskChoice.ALLOW_10_MIN -> Decision.ALLOWED_10_MIN
				AskChoice.ALWAYS_ALLOW -> Decision.ALLOWED_ALWAYS
				AskChoice.DENY -> Decision.DENIED
				AskChoice.ALWAYS_DENY -> Decision.DENIED_ALWAYS
			}
		)
	}

	private fun tick(s: AskState, now: Long): AskStep = when (s.stage) {
		Stage.ASKING ->
			if (now >= s.deadlineMillis) decide(s, Decision.DENIED_TIMEOUT)
			else AskStep(s.copy(secondsLeft = secondsLeft(s.deadlineMillis, now)))
		Stage.ALLOWED ->
			if (now >= s.deadlineMillis) advance(s, now) else AskStep(s.copy(secondsLeft = secondsLeft(s.deadlineMillis, now)))
		Stage.IDLE, Stage.SAVING -> AskStep(s)
	}

	private fun secondsLeft(deadline: Long, now: Long): Int =
		(((deadline - now) + 999) / 1000).toInt().coerceIn(0, AskRules.TIMEOUT_SECONDS)

	private fun decide(s: AskState, decision: Decision) =
		AskStep(s.copy(stage = Stage.SAVING, decision = decision), listOf(AskEffect.Persist(s.token, s.uid, decision)))

	/** Next queued uid, or Idle and Finish. */
	private fun advance(s: AskState, now: Long, vararg before: AskEffect): AskStep {
		val next = s.queue.firstOrNull()
		return if (next == null) {
			AskStep(s.copy(stage = Stage.IDLE, uid = -1, token = 0, remember = false, decision = null, deadlineMillis = 0, secondsLeft = 0), before.toList() + AskEffect.Finish)
		} else {
			AskStep(open(s.copy(queue = s.queue.drop(1)), next, now), before.toList())
		}
	}

	private fun open(s: AskState, uid: Int, now: Long): AskState = s.copy(
		stage = Stage.ASKING,
		uid = uid,
		token = s.nextToken,
		nextToken = s.nextToken + 1,
		remember = true,
		decision = null,
		deadlineMillis = now + TIMEOUT_MILLIS,
		secondsLeft = AskRules.TIMEOUT_SECONDS,
		shownAt = s.shownAt.filterValues { now - it in 0 until REPEAT_MILLIS } + (uid to now),
	)
}
