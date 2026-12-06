package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.engine.SuNotification
import org.junit.Assert.assertEquals
import org.junit.Test

class AskNoticeTest {
	@Test fun noneStaysQuietWhateverThePermission() {
		assertEquals(NoticeDelivery.NONE, AskNotice.delivery(SuNotification.NONE.raw, canPostNotifications = true))
		assertEquals(NoticeDelivery.NONE, AskNotice.delivery(SuNotification.NONE.raw, canPostNotifications = false))
	}

	@Test fun toastIsAlwaysAToast() {
		assertEquals(NoticeDelivery.TOAST, AskNotice.delivery(SuNotification.TOAST.raw, true))
		assertEquals(NoticeDelivery.TOAST, AskNotice.delivery(SuNotification.TOAST.raw, false))
	}

	@Test fun statusBarNeedsThePermissionElseItIsAToast() {
		assertEquals(NoticeDelivery.STATUS_BAR, AskNotice.delivery(SuNotification.STATUS_BAR.raw, true))
		assertEquals(NoticeDelivery.TOAST, AskNotice.delivery(SuNotification.STATUS_BAR.raw, false))
	}

	@Test fun aSettingThatCouldNotBeReadOrIsUnknownBehavesLikeTheEngineDefault() {
		assertEquals(NoticeDelivery.TOAST, AskNotice.delivery(null, true))
		assertEquals(NoticeDelivery.TOAST, AskNotice.delivery(9, true))
	}

	@Test fun theLineNamesTheAppAndTheDecision() {
		val mail = AppIdentity(10403, listOf("com.example.mail"), listOf("Mail"))
		assertEquals("Root allowed for Mail this time", AskNotice.text(mail, 10403, Decision.ALLOWED_10_MIN))
		assertEquals("Root always allowed for Mail", AskNotice.text(mail, 10403, Decision.ALLOWED_ALWAYS))
		assertEquals("Root always denied for Mail", AskNotice.text(mail, 10403, Decision.DENIED_ALWAYS))
		for (d in listOf(Decision.DENIED, Decision.DENIED_DISMISSED, Decision.DENIED_TIMEOUT)) {
			assertEquals("Root denied for Mail", AskNotice.text(mail, 10403, d))
		}
		assertEquals("Root denied for uid 10403", AskNotice.text(null, 10403, Decision.DENIED))
		val shared = AppIdentity(10322, listOf("a", "b"), listOf("Files", "Files Pro"))
		assertEquals("Root denied for Files, Files Pro", AskNotice.text(shared, 10322, Decision.DENIED))
	}
}
