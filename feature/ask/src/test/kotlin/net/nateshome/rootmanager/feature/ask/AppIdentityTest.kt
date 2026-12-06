package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.apps.AppInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppIdentityTest {
	private val apps = listOf(
		AppInfo("com.android.shell", "Shell", 2000, isSystem = true, isCore = true),
		AppInfo("android", "Android System", 1000, isCore = true),
		AppInfo("com.example.mail", "Mail", 10403),
	)

	@Test fun uid2000IsTheAdbShellOfAUsbComputer() {
		val shell = AppIdentity.of(2000, apps)!!
		assertEquals("ADB shell (USB computer)", shell.label)
		assertEquals(listOf("com.android.shell"), shell.packages)
		assertTrue(shell.isAdbShell)
		assertFalse(shell.isShared)
		assertEquals("ADB shell (USB computer)", shell.auditTarget)
		assertEquals("ADB shell (USB computer)", AppIdentity.of(1002000, emptyList())!!.label)
	}

	@Test fun theShellIsNamedEvenWhenThePackageListLacksIt() {
		assertEquals(listOf("com.android.shell"), AppIdentity.of(2000, emptyList())!!.packages)
	}

	@Test fun appsKeepTheirOwnNameAndOtherSystemUidsStillHaveNoIdentity() {
		val mail = AppIdentity.of(10403, apps)!!
		assertEquals("Mail", mail.label)
		assertEquals("com.example.mail", mail.auditTarget)
		assertFalse(mail.isAdbShell)
		assertNull(AppIdentity.of(1000, apps))
		assertNull(AppIdentity.of(0, apps))
	}

	@Test fun theShellShowsAComputerGlyphAndTheRequesterLine() {
		val request = AppIdentity.of(2000, apps)!!.toRequest(icon = null, via = "sh -c su")
		assertEquals("ADB shell (USB computer)", request.appLabel)
		assertEquals(net.nateshome.rootmanager.ui.icons.AppIcons.Computer, request.glyph)
		assertEquals("sh -c su", request.via)
		val app = AppIdentity.of(10403, apps)!!.toRequest(icon = null)
		assertNull(app.glyph)
		assertNull(app.via)
	}
}
