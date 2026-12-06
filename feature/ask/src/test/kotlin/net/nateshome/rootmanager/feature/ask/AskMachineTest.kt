package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.ui.screens.AskChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AskMachineTest {
	private val t0 = 1_000_000_000L
	private val sec = 1000L

	/** Applies events in order; returns the final state and every effect that came out. */
	private class Run(var state: AskState = AskState()) {
		val effects = ArrayList<AskEffect>()
		fun send(e: AskEvent): Run {
			val step = AskMachine.reduce(state, e)
			state = step.state
			effects += step.effects
			return this
		}
	}

	private fun asking(uid: Int = 10357, at: Long = t0) = Run().send(AskEvent.Arrived(uid, at))

	@Test fun anArrivalOpensAWindowWithAThirtySecondCountdown() {
		val r = asking()
		assertEquals(Stage.ASKING, r.state.stage)
		assertEquals(10357, r.state.uid)
		assertEquals(30, r.state.secondsLeft)
		assertEquals(t0 + 30 * sec, r.state.deadlineMillis)
		assertTrue("a new window starts with Remember ticked", r.state.remember)
		assertTrue(r.effects.isEmpty())
	}

	@Test fun allowForTenMinutesSavesThenOffersReopen() {
		val r = asking().send(AskEvent.Chose(1, AskChoice.ALLOW_10_MIN, t0 + 3 * sec))
		assertEquals(listOf<AskEffect>(AskEffect.Persist(1, 10357, Decision.ALLOWED_10_MIN)), r.effects)
		assertEquals(Stage.SAVING, r.state.stage)
		r.send(AskEvent.Saved(1, ok = true, nowMillis = t0 + 4 * sec))
		assertEquals(Stage.ALLOWED, r.state.stage)
		assertEquals(Decision.ALLOWED_10_MIN, r.state.decision)
		assertEquals(1, r.effects.size)
	}

	@Test fun alwaysAllowAlwaysDenyAndPlainDenyMapOneToOne() {
		fun decisionFor(choice: AskChoice) =
			(asking().send(AskEvent.Chose(1, choice, t0 + sec)).effects.single() as AskEffect.Persist).decision
		assertEquals(Decision.ALLOWED_10_MIN, decisionFor(AskChoice.ALLOW_10_MIN))
		assertEquals(Decision.ALLOWED_ALWAYS, decisionFor(AskChoice.ALWAYS_ALLOW))
		assertEquals(Decision.DENIED, decisionFor(AskChoice.DENY))
		assertEquals(Decision.DENIED_ALWAYS, decisionFor(AskChoice.ALWAYS_DENY))
	}

	@Test fun rememberOnlyChangesWhileAsking() {
		val r = asking().send(AskEvent.RememberChanged(1, false))
		assertEquals(false, r.state.remember)
		r.send(AskEvent.RememberChanged(1, true)).send(AskEvent.Chose(1, AskChoice.ALWAYS_ALLOW, t0 + sec)).send(AskEvent.RememberChanged(1, false))
		assertTrue(r.state.remember)
		assertEquals(false, Run().send(AskEvent.RememberChanged(1, true)).state.remember)
	}

	@Test fun aDeniedRequestAdvancesToIdleAndFinishes() {
		val r = asking().send(AskEvent.Chose(1, AskChoice.DENY, t0 + sec)).send(AskEvent.Saved(1, true, t0 + 2 * sec))
		assertEquals(Stage.IDLE, r.state.stage)
		assertEquals(listOf(AskEffect.Persist(1, 10357, Decision.DENIED), AskEffect.Finish), r.effects)
	}

	@Test fun noChoiceInThirtySecondsIsADenyThatStoresNothing() {
		val r = asking().send(AskEvent.Tick(t0 + 29_999))
		assertEquals(Stage.ASKING, r.state.stage)
		assertEquals(1, r.state.secondsLeft)
		r.send(AskEvent.Tick(t0 + 30 * sec))
		assertEquals(listOf<AskEffect>(AskEffect.Persist(1, 10357, Decision.DENIED_TIMEOUT)), r.effects)
		assertNull(Decision.DENIED_TIMEOUT.grant(10357, t0 / 1000))
	}

	@Test fun theCountdownRoundsUpSoItNeverShowsZeroWhileOpen() {
		val r = asking().send(AskEvent.Tick(t0 + 500))
		assertEquals(30, r.state.secondsLeft)
		r.send(AskEvent.Tick(t0 + 1001))
		assertEquals(29, r.state.secondsLeft)
	}

	@Test fun aTapAfterTheCountdownEndedCountsAsTimeout() {
		val r = asking().send(AskEvent.Chose(1, AskChoice.ALWAYS_ALLOW, t0 + 31 * sec))
		assertEquals(listOf<AskEffect>(AskEffect.Persist(1, 10357, Decision.DENIED_TIMEOUT)), r.effects)
	}

	@Test fun backIsADismissThatStoresNothing() {
		val r = asking().send(AskEvent.Dismissed(t0 + sec))
		assertEquals(listOf<AskEffect>(AskEffect.Persist(1, 10357, Decision.DENIED_DISMISSED)), r.effects)
		assertNull(Decision.DENIED_DISMISSED.grant(10357, t0 / 1000))
	}

	@Test fun aSecondTapWhileSavingIsIgnored() {
		val r = asking().send(AskEvent.Chose(1, AskChoice.ALLOW_10_MIN, t0 + sec))
		val before = r.state
		r.send(AskEvent.Chose(1, AskChoice.DENY, t0 + 2 * sec)).send(AskEvent.Dismissed(t0 + 2 * sec)).send(AskEvent.Tick(t0 + 40 * sec))
		assertEquals(before, r.state)
		assertEquals(1, r.effects.size)
	}

	@Test fun aFailedSaveOfAnAllowNeverShowsAllowed() {
		val r = asking().send(AskEvent.Chose(1, AskChoice.ALWAYS_ALLOW, t0 + sec)).send(AskEvent.Saved(1, false, t0 + 2 * sec))
		assertEquals(Stage.IDLE, r.state.stage)
	}

	@Test fun requestsAreShownOneAtATimeInArrivalOrder() {
		val r = Run()
			.send(AskEvent.Arrived(10401, t0))
			.send(AskEvent.Arrived(10402, t0 + sec))
			.send(AskEvent.Arrived(10403, t0 + 2 * sec))
		assertEquals(10401, r.state.uid)
		assertEquals(listOf(10402, 10403), r.state.queue)

		r.send(AskEvent.Chose(1, AskChoice.DENY, t0 + 3 * sec)).send(AskEvent.Saved(1, true, t0 + 3 * sec))
		assertEquals(10402, r.state.uid)
		assertEquals(Stage.ASKING, r.state.stage)
		assertEquals(listOf(10403), r.state.queue)
		// The next window gets its own full countdown.
		assertEquals(t0 + 33 * sec, r.state.deadlineMillis)
		assertEquals(30, r.state.secondsLeft)
		assertTrue(r.state.remember)

		r.send(AskEvent.Tick(t0 + 33 * sec)).send(AskEvent.Saved(2, true, t0 + 33 * sec))
		assertEquals(10403, r.state.uid)
		r.send(AskEvent.Chose(3, AskChoice.DENY, t0 + 34 * sec)).send(AskEvent.Saved(3, true, t0 + 34 * sec))
		assertEquals(Stage.IDLE, r.state.stage)
		assertEquals(listOf(10401, 10402, 10403), r.effects.filterIsInstance<AskEffect.Persist>().map { it.uid })
		assertEquals(1, r.effects.count { it == AskEffect.Finish })
	}

	@Test fun theSameUidIsNotShownOrQueuedTwice() {
		val r = Run()
			.send(AskEvent.Arrived(10401, t0))
			.send(AskEvent.Arrived(10401, t0 + sec))
			.send(AskEvent.Arrived(10402, t0 + sec))
			.send(AskEvent.Arrived(10402, t0 + 2 * sec))
		assertEquals(10401, r.state.uid)
		assertEquals(listOf(10402), r.state.queue)
	}

	@Test fun aUidThatHadAWindowIsNotAskedAgainForSixtySeconds() {
		val r = asking().send(AskEvent.Chose(1, AskChoice.DENY, t0 + 5 * sec)).send(AskEvent.Saved(1, true, t0 + 5 * sec))
		assertEquals(Stage.IDLE, r.state.stage)
		r.send(AskEvent.Arrived(10357, t0 + 59 * sec))
		assertEquals(Stage.IDLE, r.state.stage)
		r.send(AskEvent.Arrived(10357, t0 + 60 * sec))
		assertEquals(Stage.ASKING, r.state.stage)
		assertEquals(10357, r.state.uid)
	}

	@Test fun appsInDifferentUsersAreDifferentRequests() {
		val r = Run()
			.send(AskEvent.Arrived(10402, t0))
			.send(AskEvent.Arrived(1010402, t0))
			.send(AskEvent.Arrived(1110402, t0))
		assertEquals(10402, r.state.uid)
		assertEquals(listOf(1010402, 1110402), r.state.queue)
		assertEquals(0, SkipRules.userOf(r.state.uid))
		assertEquals(10, SkipRules.userOf(r.state.queue[0]))
	}

	@Test fun uidsThatCannotAskNeverOpenAWindow() {
		val r = Run().send(AskEvent.Arrived(0, t0)).send(AskEvent.Arrived(1000, t0)).send(AskEvent.Arrived(90001, t0))
		assertEquals(AskState(), r.state)
	}

	@Test fun theAdbShellOpensAWindowLikeAnApp() {
		val r = Run().send(AskEvent.Arrived(2000, t0))
		assertEquals(Stage.ASKING, r.state.stage)
		assertEquals(2000, r.state.uid)
	}

	@Test fun reopenAfterAllowOpensTheAppAndFinishes() {
		val r = asking().send(AskEvent.Chose(1, AskChoice.ALLOW_10_MIN, t0 + sec)).send(AskEvent.Saved(1, true, t0 + sec))
		r.effects.clear()
		r.send(AskEvent.ReopenTapped(1, t0 + 2 * sec))
		assertEquals(listOf(AskEffect.Reopen(10357), AskEffect.Finish), r.effects)
		assertEquals(Stage.IDLE, r.state.stage)
	}

	@Test fun reopenWithOthersWaitingShowsTheNextOne() {
		val r = asking().send(AskEvent.Arrived(10402, t0 + sec))
			.send(AskEvent.Chose(1, AskChoice.ALWAYS_ALLOW, t0 + 2 * sec)).send(AskEvent.Saved(1, true, t0 + 2 * sec))
		r.effects.clear()
		r.send(AskEvent.ReopenTapped(1, t0 + 3 * sec))
		assertEquals(listOf<AskEffect>(AskEffect.Reopen(10357)), r.effects)
		assertEquals(10402, r.state.uid)
		assertEquals(Stage.ASKING, r.state.stage)
	}

	@Test fun doneBackAndTheClockAllCloseTheAllowedPanel() {
		fun allowed() = asking().send(AskEvent.Chose(1, AskChoice.ALWAYS_ALLOW, t0 + sec)).send(AskEvent.Saved(1, true, t0 + sec))
		assertEquals(Stage.IDLE, allowed().send(AskEvent.DoneTapped(1, t0 + 2 * sec)).state.stage)
		assertEquals(Stage.IDLE, allowed().send(AskEvent.Dismissed(t0 + 2 * sec)).state.stage)
		val timed = allowed()
		timed.send(AskEvent.Tick(t0 + 30 * sec))
		assertEquals(Stage.ALLOWED, timed.state.stage)
		timed.send(AskEvent.Tick(t0 + 31 * sec))
		assertEquals(Stage.IDLE, timed.state.stage)
	}

	@Test fun aTapDrawnForAnEarlierRequestCannotDecideTheNextOne() {
		val r = Run()
			.send(AskEvent.Arrived(10401, t0))
			.send(AskEvent.Arrived(10402, t0))
			.send(AskEvent.Chose(1, AskChoice.DENY, t0 + sec)).send(AskEvent.Saved(1, true, t0 + sec))
		assertEquals(10402, r.state.uid)
		assertEquals(2, r.state.token)
		r.effects.clear()
		val before = r.state
		// The buttons of the first window are tapped late, on the second request.
		r.send(AskEvent.Chose(1, AskChoice.ALWAYS_ALLOW, t0 + 2 * sec)).send(AskEvent.RememberChanged(1, true))
		assertEquals(before, r.state)
		assertTrue(r.effects.isEmpty())
		r.send(AskEvent.Chose(2, AskChoice.DENY, t0 + 2 * sec))
		assertEquals(listOf<AskEffect>(AskEffect.Persist(2, 10402, Decision.DENIED)), r.effects)
	}

	@Test fun aSaveAnswersOnlyTheRequestItWasWrittenFor() {
		val r = asking().send(AskEvent.Chose(1, AskChoice.ALWAYS_ALLOW, t0 + sec))
		val before = r.state
		r.send(AskEvent.Saved(7, true, t0 + 2 * sec))
		assertEquals(before, r.state)
	}

	@Test fun reopenAndDoneTapsMeantForAnotherWindowAreIgnored() {
		val r = asking().send(AskEvent.Arrived(10402, t0))
			.send(AskEvent.Chose(1, AskChoice.ALWAYS_ALLOW, t0 + sec)).send(AskEvent.Saved(1, true, t0 + sec))
		assertEquals(Stage.ALLOWED, r.state.stage)
		r.effects.clear()
		val before = r.state
		r.send(AskEvent.ReopenTapped(2, t0 + 2 * sec)).send(AskEvent.DoneTapped(2, t0 + 2 * sec))
		assertEquals(before, r.state)
		assertTrue(r.effects.isEmpty())
		r.send(AskEvent.DoneTapped(1, t0 + 3 * sec))
		assertEquals(10402, r.state.uid)
	}

	@Test fun backWithNothingOnScreenJustFinishes() {
		assertEquals(listOf<AskEffect>(AskEffect.Finish), Run().send(AskEvent.Dismissed(t0)).effects)
	}
}
