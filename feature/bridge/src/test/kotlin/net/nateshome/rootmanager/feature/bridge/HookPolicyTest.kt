package net.nateshome.rootmanager.feature.bridge

import net.nateshome.rootmanager.feature.bridge.hook.HookPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HookPolicyTest {
	@get:Rule val tmp = TemporaryFolder()
	private var now = 1_000_000L
	private val dir by lazy { tmp.newFolder("hwbridge") }
	private val policy by lazy { HookPolicy(dir) { now } }

	private fun dev(id: String, vararg ifaces: String) = DeviceSignature(UsbId.parse(id)!!, ifaces.map { IfaceClass.parse(it)!! })
	private fun writeConfig(s: BridgeSettings = BridgeSettings()) = File(dir, "config").writeText(BridgeConfig.of(s).render())

	@Test fun noConfigMeansNothingHappens() {
		assertFalse(policy.serves(dev("0e8d:0003"), "com.android.chrome"))
		assertNull(policy.serialFor(dev("0e8d:0003"), "com.android.chrome", null))
		assertFalse(policy.keepAlive("com.android.chrome"))
	}

	@Test fun onlyAChosenBrowserAndAListedDeviceAreServed() {
		writeConfig()
		assertTrue(policy.serves(dev("0e8d:0003"), "com.android.chrome"))
		assertFalse("another app", policy.serves(dev("0e8d:0003"), "com.example.other"))
		assertFalse("another device", policy.serves(dev("046d:c31c", "03/01/01"), "com.android.chrome"))
		assertFalse(policy.serves(dev("0e8d:0003"), null))
	}

	@Test fun aMissingSerialIsFilledAndARealOneIsKept() {
		writeConfig()
		assertEquals("BRIDGE-0E8D-0003", policy.serialFor(dev("0e8d:0003"), "com.android.chrome", null))
		assertEquals("BRIDGE-0E8D-0003", policy.serialFor(dev("0e8d:0003"), "com.android.chrome", ""))
		assertNull(policy.serialFor(dev("0e8d:0003"), "com.android.chrome", "ABC123"))
		assertNull("not for other apps", policy.serialFor(dev("0e8d:0003"), "com.example.other", null))
	}

	@Test fun configChangesAreSeenAfterTheCacheExpires() {
		writeConfig(BridgeSettings(types = setOf(DeviceKind.EDL)))
		assertFalse(policy.serves(dev("0e8d:0003"), "com.android.chrome"))
		writeConfig(BridgeSettings(types = setOf(DeviceKind.MEDIATEK)))
		File(dir, "config").setLastModified(now + 5_000)
		now += 3_000
		assertTrue(policy.serves(dev("0e8d:0003"), "com.android.chrome"))
	}

	@Test fun keepAliveNeedsADevicePluggedInAndAChosenBrowser() {
		writeConfig()
		assertFalse(policy.keepAlive("com.android.chrome"))
		File(dir, "active").writeText("0e8d:2000\n")
		now += 2_000
		assertTrue(policy.keepAlive("com.android.chrome"))
		assertFalse(policy.keepAlive("com.example.other"))
		File(dir, "active").writeText("")
		now += 2_000
		assertFalse(policy.keepAlive("com.android.chrome"))
	}

	@Test fun hookActionsAreLoggedOncePerHalfMinute() {
		writeConfig()
		policy.record(dev("0e8d:0003"), "serial")
		policy.record(dev("0e8d:0003"), "serial")
		now += 31_000
		policy.record(dev("0e8d:0003"), "serial")
		policy.record(dev("0e8d:0003"), "picker")
		val lines = File(dir, "events").readLines()
		assertEquals(3, lines.size)
		assertEquals(listOf("serial", "serial", "picker"), BridgeEvent.parseAll(lines.joinToString("\n")).map { it.actions.single() })
		assertEquals("mediatek", BridgeEvent.parse(lines[0])!!.kind)
	}

	@Test fun aListedDeviceWaitsForTheHelpersReadyFileAndNoLonger() {
		val address = "/dev/bus/usb/001/005"
		assertNull("no helper listening: nothing to wait for", policy.awaitReady(address) { now += it })
		File(dir, "listening").writeText("123\n")
		assertEquals("gives up after the limit", -1L, policy.awaitReady(address, limitMs = 50) { now += it })
		var polls = 0
		val waited = policy.awaitReady(address) {
			now += it
			if (++polls == 3) File(dir, "ready-001-005").writeText("")
		}
		assertEquals(15L, waited)
		assertNull("an address of another form", policy.awaitReady("weird") { now += it })
	}

	@Test fun markAliveWritesTheRevision() {
		policy.markAlive()
		assertEquals(BridgeFiles.HOOK_REVISION.toString(), File(dir, "alive").readText())
	}
}
