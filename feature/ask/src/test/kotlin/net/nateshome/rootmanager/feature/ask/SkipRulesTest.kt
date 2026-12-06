package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.MultiuserMode
import net.nateshome.rootmanager.core.engine.Policy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipRulesTest {
	private val now = 1_000_000L

	@Test fun onlyAppUidsOfAnyUserGetAWindow() {
		assertTrue(SkipRules.isAppUid(10357))
		assertTrue(SkipRules.isAppUid(10000))
		assertTrue(SkipRules.isAppUid(19999))
		assertTrue(SkipRules.isAppUid(1010357)) // user 10
		assertFalse(SkipRules.isAppUid(0))
		assertFalse(SkipRules.isAppUid(1000)) // system
		assertFalse(SkipRules.isAppUid(2000)) // shell is not an app uid, but it may ask:
		assertFalse(SkipRules.isAppUid(9999))
		assertFalse(SkipRules.isAppUid(20000)) // sdk sandbox
		assertFalse(SkipRules.isAppUid(90001)) // isolated
		assertFalse(SkipRules.isAppUid(-10357))
	}

	@Test fun userComesFromTheUidRange() {
		assertEquals(0, SkipRules.userOf(10357))
		assertEquals(10, SkipRules.userOf(1010357))
		assertEquals(999, SkipRules.userOf(99_910_357))
	}

	@Test fun anUnknownAppWithNoHistoryOpensAWindow() {
		assertNull(SkipRules.check(10357, now, emptyList(), emptyMap()))
	}

	@Test fun aRememberedDenySkipsTheWindow() {
		val rows = listOf(Grant(10357, policy = Policy.DENY))
		assertEquals(SkipReason.REMEMBERED_DENY, SkipRules.check(10357, now, rows, emptyMap()))
		// Another uid, and the same app id in another user, are separate rows.
		assertNull(SkipRules.check(10358, now, rows, emptyMap()))
		assertNull(SkipRules.check(1010357, now, rows, emptyMap()))
	}

	@Test fun anExpiredDenyIsNotRemembered() {
		val rows = listOf(Grant(10357, policy = Policy.DENY, until = now - 1))
		assertNull(SkipRules.check(10357, now, rows, emptyMap()))
		val live = listOf(Grant(10357, policy = Policy.DENY, until = now + 1))
		assertEquals(SkipReason.REMEMBERED_DENY, SkipRules.check(10357, now, live, emptyMap()))
	}

	@Test fun askedWithinSixtySecondsIsSkippedAtSixtyItIsNot() {
		val asked = mapOf(10357 to now - 59)
		assertEquals(SkipReason.ASKED_RECENTLY, SkipRules.check(10357, now, emptyList(), asked))
		assertNull(SkipRules.check(10357, now, emptyList(), mapOf(10357 to now - 60)))
		assertNull(SkipRules.check(10358, now, emptyList(), asked))
	}

	@Test fun aClockThatWentBackwardsDoesNotSilenceTheUid() {
		assertNull(SkipRules.check(10357, now, emptyList(), mapOf(10357 to now + 500)))
	}

	@Test fun rulesApplyInTheHelpersOrder() {
		val deny = listOf(Grant(10357, policy = Policy.DENY))
		assertEquals(SkipReason.NOT_AN_APP, SkipRules.check(1000, now, deny, mapOf(1000 to now)))
		assertEquals(SkipReason.NOT_AN_APP, SkipRules.check(0, now, emptyList(), emptyMap()))
		assertEquals(SkipReason.REMEMBERED_DENY, SkipRules.check(10357, now, deny, mapOf(10357 to now)))
	}

	@Test fun anAllowRowMeansJustTryAgain() {
		val allow = listOf(Grant(10357, policy = Policy.ALLOW, until = now + 100))
		assertEquals(SkipReason.ALREADY_ALLOWED, SkipRules.check(10357, now, allow, emptyMap()))
		val expired = listOf(Grant(10357, policy = Policy.ALLOW, until = now - 100))
		assertNull(SkipRules.check(10357, now, expired, emptyMap()))
		val restricted = listOf(Grant(10357, policy = Policy.RESTRICT))
		assertEquals(SkipReason.ALREADY_ALLOWED, SkipRules.check(10357, now, restricted, emptyMap()))
	}

	@Test fun rememberedDeniesAreTheUnexpiredDenyRows() {
		val rows = listOf(
			Grant(10291, policy = Policy.DENY),
			Grant(10357, policy = Policy.DENY, until = now + 5),
			Grant(10400, policy = Policy.DENY, until = now - 5),
			Grant(10401, policy = Policy.ALLOW),
			Grant(1010402, policy = Policy.DENY),
		)
		assertEquals(mapOf(10291 to 0L, 10357 to now + 5, 1010402 to 0L), SkipRules.rememberedDenies(rows, now))
	}

	@Test fun decisionsStoreWhatThePlanSays() {
		assertEquals(Grant(10357, policy = Policy.ALLOW, until = now + 600), Decision.ALLOWED_10_MIN.grant(10357, now))
		assertEquals(Grant(10357, policy = Policy.ALLOW, until = 0), Decision.ALLOWED_ALWAYS.grant(10357, now))
		assertEquals(Grant(10357, policy = Policy.DENY, until = 0), Decision.DENIED_ALWAYS.grant(10357, now))
		assertNull(Decision.DENIED.grant(10357, now))
		assertNull(Decision.DENIED_DISMISSED.grant(10357, now))
		assertNull(Decision.DENIED_TIMEOUT.grant(10357, now))
	}

	@Test fun theAdbShellMayAskButRootAndOtherSystemUidsMayNot() {
		assertTrue(SkipRules.isAskable(2000))
		assertTrue(SkipRules.isAskable(1002000))
		for (uid in listOf(0, 1000, 1001, 9999, 20000, 90001, -2000)) assertFalse("$uid", SkipRules.isAskable(uid))
		assertNull(SkipRules.check(2000, 1_000, emptyList(), emptyMap()))
		assertEquals(SkipReason.REMEMBERED_DENY, SkipRules.check(2000, 1_000, listOf(Grant(2000, policy = Policy.DENY)), emptyMap()))
		assertEquals(SkipReason.ALREADY_ALLOWED, SkipRules.check(2000, 1_000, listOf(Grant(2000, policy = Policy.ALLOW)), emptyMap()))
	}

	@Test fun theShellOfAnotherUserIsKeyedByTheBareAppIdInEveryMode() {
		assertEquals(2000, PolicyKey.of(2000, MultiuserMode.USER))
		assertEquals(2000, PolicyKey.of(1002000, MultiuserMode.USER))
		assertEquals(2000, PolicyKey.of(1002000, MultiuserMode.OWNER_MANAGED))
		assertNull(PolicyKey.of(1002000, MultiuserMode.OWNER_ONLY))
		assertEquals(1010357, PolicyKey.of(1010357, MultiuserMode.USER))
	}
}
