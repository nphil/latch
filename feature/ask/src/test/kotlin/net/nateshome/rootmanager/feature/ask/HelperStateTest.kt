package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.MultiuserMode
import net.nateshome.rootmanager.core.engine.Policy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HelperStateTest {
	@Test fun denyMarkersAreRebuiltFromTheRememberedDenies() {
		val rows = listOf(
			Grant(10357, policy = Policy.DENY),
			Grant(10291, policy = Policy.DENY),
			Grant(10350, policy = Policy.ALLOW),
			Grant(10400, policy = Policy.DENY, until = 500),
		)
		assertEquals(
			"mkdir -p /data/adb/rootmanager/deny && chmod 700 /data/adb/rootmanager && rm -f /data/adb/rootmanager/deny/* && printf '%s\\n' 0 > /data/adb/rootmanager/deny/10291 && printf '%s\\n' 0 > /data/adb/rootmanager/deny/10357",
			HelperState.syncDeny(rows, nowSeconds = 1000),
		)
	}

	@Test fun aMarkerHoldsTheSecondItsDenyEndsAndTheModeIsWrittenBesideIt() {
		val rows = listOf(Grant(10357, policy = Policy.DENY, until = 4000), Grant(10291, policy = Policy.DENY))
		assertEquals(
			"mkdir -p /data/adb/rootmanager/deny && chmod 700 /data/adb/rootmanager && rm -f /data/adb/rootmanager/deny/*" +
				" && printf '%s\\n' 0 > /data/adb/rootmanager/deny/10291 && printf '%s\\n' 4000 > /data/adb/rootmanager/deny/10357" +
				" && printf '%s\\n' 1 > /data/adb/rootmanager/multiuser",
			HelperState.syncDeny(rows, nowSeconds = 1000, mode = MultiuserMode.OWNER_MANAGED),
		)
	}

	@Test fun noDeniesStillClearsOldMarkers() {
		assertEquals(
			"mkdir -p /data/adb/rootmanager/deny && chmod 700 /data/adb/rootmanager && rm -f /data/adb/rootmanager/deny/*",
			HelperState.syncDeny(emptyList(), 0),
		)
	}

	@Test fun theConfigDefaultsToMagisksLogAndLine() {
		assertEquals("log=/cache/magisk.log\npattern=su: request rejected (<uid>)\napp=net.nateshome.rootmanager\nrootuse=1\n", AskConf().render())
	}

	@Test fun theConfigIsWrittenInOneStepAndQuoted() {
		val command = AskConf(pattern = "it's <uid>").writeCommand()
		assertEquals(true, command.endsWith("mv -f '/data/adb/rootmanager/ask.conf.tmp' '/data/adb/rootmanager/ask.conf'"))
		assertEquals(true, command.contains("'pattern=it'\\''s <uid>'"))
	}

	@Test fun aConfigTheScriptCouldNotReadIsRefused() {
		assertThrows(IllegalArgumentException::class.java) { AskConf(logPath = "magisk.log") }
		assertThrows(IllegalArgumentException::class.java) { AskConf(pattern = "no placeholder") }
		assertThrows(IllegalArgumentException::class.java) { AskConf(pattern = "a\nb <uid>") }
		assertThrows(IllegalArgumentException::class.java) { AskConf(appPackage = "bad name; rm") }
	}
}
