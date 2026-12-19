package net.nateshome.rootmanager.app

import net.nateshome.rootmanager.app.home.AttentionAction
import net.nateshome.rootmanager.app.home.HomeAttention
import net.nateshome.rootmanager.app.setup.HyperOsOps
import net.nateshome.rootmanager.app.setup.OpMode
import net.nateshome.rootmanager.app.settings.ExportNames
import net.nateshome.rootmanager.app.settings.AuthSetting
import net.nateshome.rootmanager.app.settings.SettingsBackup
import net.nateshome.rootmanager.core.data.AppSettings
import net.nateshome.rootmanager.core.data.ThemeMode
import net.nateshome.rootmanager.core.engine.RefusedLogSpec
import net.nateshome.rootmanager.core.engine.RebootTarget
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.app.home.RebootOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import net.nateshome.rootmanager.core.data.RootUseNotice
import org.junit.Test

class LogicTest {
	@Test fun deepLinks_acceptTheDocumentedDestinations() {
		val ok = listOf(
			"home", "root", "root/10123", "denylist", "modules", "modules/encore", "xposed", "xposed-logs", "xposed-settings", "scope/com.example.app",
			"discover", "engines", "hide", "bridge", "settings", "setup", "audit", "ask-preview"
		)
		for (d in ok) assertTrue(d, DeepLink.parse("rootmanager://$d") != null)
		assertEquals(Route(Dest.ENGINES), DeepLink.parse("rootmanager://xposed"))
		assertEquals(Route(Dest.ROOT, "10123"), DeepLink.parse("rootmanager://root/10123"))
		assertEquals(Route(Dest.SCOPE, "com.example.app"), DeepLink.parse("rootmanager://scope/com.example.app/"))
	}

	@Test fun deepLinks_discoverLinksLandInModulesAndItsDrillDowns() {
		assertEquals(Route(Dest.DISCOVER, "browse"), DeepLink.parse("rootmanager://discover"))
		assertEquals(Route(Dest.DISCOVER, "updates"), DeepLink.parse("rootmanager://discover/updates"))
		assertEquals(Route(Dest.SOURCES), DeepLink.parse("rootmanager://discover/repos"))
		assertEquals(Route(Dest.XPOSED_STORE), DeepLink.parse("rootmanager://discover/xposed"))
		assertEquals(Route(Dest.DENYLIST), DeepLink.parse("rootmanager://denylist"))
		assertNull(DeepLink.parse("rootmanager://discover/nope"))
	}

	@Test fun navigator_denyListSitsUnderHideRootUnderRoot() {
		val nav = Navigator()
		nav.jump(Route(Dest.DENYLIST))
		assertEquals(Dest.ROOT, nav.tab)
		nav.back(); assertEquals(Dest.HIDE, nav.route.dest)
		nav.back(); assertEquals(Dest.ROOT, nav.route.dest)
	}

	@Test fun settingsBackup_keepsLabelsPaneWidthAndNotices() {
		val s = AppSettings(showLabels = false, listPaneFraction = 0.35f, rootUseNotice = RootUseNotice.NOTIFICATION)
		val back = SettingsBackup.decode(SettingsBackup.encode(s)).getOrThrow()
		assertEquals(false, back.showLabels)
		assertEquals(0.35f, back.listPaneFraction)
		assertEquals(RootUseNotice.NOTIFICATION, back.rootUseNotice)
		assertEquals(null, SettingsBackup.decode(SettingsBackup.encode(AppSettings())).getOrThrow().listPaneFraction)
	}

	@Test fun deepLinks_rejectBadArguments() {
		for (bad in listOf("rootmanager://root/abc", "rootmanager://root/-1", "rootmanager://scope", "rootmanager://scope/not a pkg", "rootmanager://modules/a;b", "rootmanager://nowhere", "https://home", "rootmanager://home/x", null)) {
			assertNull(bad, DeepLink.parse(bad))
		}
	}

	@Test fun settingsBackup_cannotSwitchTheDeviceLockOffOrOn() {
		val locked = AppSettings(requireAuthForGrants = true)
		val weak = SettingsBackup.encode(AppSettings(requireAuthForGrants = false)).replace("\"version\"", "\"requireAuthForGrants\": false,\n  \"version\"")
		assertTrue(SettingsBackup.decode(weak, locked).getOrThrow().requireAuthForGrants)
		assertFalse(SettingsBackup.encode(locked).contains("requireAuthForGrants"))
		assertFalse(SettingsBackup.decode(SettingsBackup.encode(locked), AppSettings()).getOrThrow().requireAuthForGrants)
	}

	@Test fun deviceLockSwitch_needsTheCredentialOnlyToTurnOff() = kotlinx.coroutines.runBlocking {
		var asked = 0
		val deny: suspend () -> Boolean = { asked++; false }
		assertFalse(AuthSetting.mayChange(current = true, requested = false, authenticate = deny))
		assertEquals(1, asked)
		assertTrue(AuthSetting.mayChange(current = true, requested = false) { true })
		assertTrue(AuthSetting.mayChange(current = false, requested = true, authenticate = deny))
		assertTrue(AuthSetting.mayChange(current = true, requested = true, authenticate = deny))
		assertEquals(1, asked)
	}

	@Test fun hyperOsOps_readsAppopsOutput() {
		assertEquals(OpMode.DENY, HyperOsOps.parse(listOf("MIUIOP(10008): ignore; rejectTime=0")))
		assertEquals(OpMode.ALLOW, HyperOsOps.parse(listOf("MIUIOP(10008): allow; time=+3d")))
		assertEquals(OpMode.DEFAULT, HyperOsOps.parse(listOf("No operations.")))
		assertEquals(OpMode.DEFAULT, HyperOsOps.parse(listOf("SYSTEM_ALERT_WINDOW: default")))
		assertEquals(OpMode.UNKNOWN, HyperOsOps.parse(listOf("Error: unknown")))
	}

	@Test fun hyperOsOps_quotesPackageNames() {
		assertTrue(HyperOsOps.read("a b", HyperOsOps.AUTOSTART).contains("'a b'"))
	}

	@Test fun askConf_fromMagiskLogLine() {
		val conf = RefusedLogSpec("/cache/magisk.log", """su: request rejected \((\d+)\)""").toAskConf("net.example.app")
		assertEquals("su: request rejected (<uid>)", conf?.pattern)
		assertEquals("/cache/magisk.log", conf?.logPath)
		assertNull(RefusedLogSpec("/cache/x.log", """rejected (\d+) .*""").toAskConf("net.example.app"))
	}

	@Test fun settingsBackup_roundTripsAndRefusesStrangers() {
		val s = AppSettings(themeMode = ThemeMode.DARK, dynamicColor = false, dnsOverHttps = true, downloadDir = "content://com.android.externalstorage.documents/tree/primary%3ASaved", randomizeOutputNames = true, ignoredModuleUpdates = setOf("a", "b"))
		assertEquals(s, SettingsBackup.decode(SettingsBackup.encode(s)).getOrThrow())
		assertTrue(SettingsBackup.decode("{}").isFailure)
		assertTrue(SettingsBackup.decode("not json").isFailure)
		assertTrue(SettingsBackup.decode(SettingsBackup.encode(s).replace("content://com.android.externalstorage.documents/tree/primary%3ASaved", "/a/../b")).isFailure)
	}

	@Test fun exportNames_randomizeReplacesTheStamp() {
		assertEquals("magisk_patched-31.1_20261206.img", ExportNames.apply("magisk_patched-31.1_20261206.img", false) { "x" })
		assertEquals("magisk_patched-31.1_zz9.img", ExportNames.apply("magisk_patched-31.1_20261206.img", true) { "zz9" })
		assertEquals("image_zz9", ExportNames.apply("image", true) { "zz9" })
	}

	@Test fun dohAnswer_keepsOnlyAddressRecords() {
		val body = """{"Status":0,"Answer":[{"type":5,"data":"alias.example."},{"type":1,"data":"93.184.216.34"},{"type":28,"data":"2606:2800:220:1::1"}]}"""
		assertEquals(listOf("93.184.216.34", "2606:2800:220:1:0:0:0:1"), DohDns.parse(body).map { it.hostAddress })
		assertTrue(DohDns.parse("nonsense").isEmpty())
	}

	@Test fun otherUsers_areParsedFromPm() {
		assertEquals(listOf(0, 10), PackageInstalledApps.parseUsers(listOf("Users:", "\tUserInfo{0:Owner:c13} running", "\tUserInfo{10:Work:1030} running")))
		assertEquals(listOf("com.a" to 1010123), PackageInstalledApps.parseUserPackages(listOf("package:com.a uid:1010123", "junk")))
	}

	@Test fun home_attentionOrderAndRebootOptions() {
		val rows = HomeAttention.build("Magisk", rootGranted = false, engineUpdate = null, moduleUpdateCount = 2, modules = emptyList(), checks = Fixtures.checks)
		assertEquals(AttentionAction.OPEN_SETUP, rows.first().action)
		assertTrue(rows.last().title.contains("2 module updates"))
		val targets = RebootOptions.forEngine(Capability.entries.toSet()).map { it.target }
		assertEquals(listOf(RebootTarget.SYSTEM, RebootTarget.SOFT, RebootTarget.RECOVERY, RebootTarget.BOOTLOADER, RebootTarget.SAFE_MODE), targets)
		assertFalse(RebootOptions.forEngine(emptySet()).any { it.target == RebootTarget.SAFE_MODE })
	}
}
