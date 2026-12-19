package net.nateshome.rootmanager.feature.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeEventsTest {
	private val config = BridgeConfig.of(BridgeSettings())

	@Test fun driverTagsSayWhatHappened() {
		assertEquals("Freed from cdc_acm", actionLabel("unbind:cdc_acm@0"))
		assertEquals("Freed from cdc_acm", actionLabel("unbind:cdc_acm"))
		assertEquals("Not freed from cdc_acm: Device or resource busy", actionLabel("unbind-failed:cdc_acm@0:Device or resource busy"))
		assertEquals("Held by usbhid", actionLabel("driver:usbhid@1"))
		assertEquals("Held back 12 ms until freed", actionLabel("gate:12"))
		assertEquals("Shown before it was freed", actionLabel("gate-timeout"))
	}

	@Test fun parsesTheLineFormatAndSkipsGarbage() {
		val e = BridgeEvent.parse("1700000000|attach|0e8d:2000|02/02/00,0a/00/00|MT65xx Preloader|mediatek|")!!
		assertEquals(UsbId(0x0e8d, 0x2000), e.id)
		assertEquals(listOf(IfaceClass(2, 2, 0), IfaceClass(10, 0, 0)), e.ifaces)
		assertEquals("MT65xx Preloader", e.product)
		assertEquals("mediatek", e.kind)
		assertEquals(emptyList<String>(), e.actions)
		assertNull(BridgeEvent.parse("garbage"))
		assertNull(BridgeEvent.parse("1|boot|0e8d:2000"))
		assertNull(BridgeEvent.parse("x|attach|0e8d:2000"))
		assertEquals(1, BridgeEvent.parseAll("junk\n1700000000|detach|0e8d:2000||||\n").size)
	}

	@Test fun oneRowPerDeviceWithWhatTheBridgeDid() {
		val log = """
			1700000000|attach|0e8d:2000|02/02/00,0a/00/00|MT65xx Preloader|mediatek|
			1700000000|hook|0e8d:2000|||mediatek|unbind:cdc_acm
			1700000001|hook|0e8d:2000|||mediatek|power
			1700000002|hook|0e8d:2000|||mediatek|serial
			1700000002|hook|0e8d:2000|||mediatek|grant:com.android.chrome
			1700000003|hook|0e8d:2000|||mediatek|keepalive
			1700000100|attach|1234:abcd|02/02/00|Gadget||
			1700000200|attach|046d:c31c|03/01/01|Keyboard||
		""".trimIndent()
		val rows = recentDevices(BridgeEvent.parseAll(log), config)
		assertEquals(listOf("046d:c31c", "1234:abcd", "0e8d:2000"), rows.map { it.id.text })
		val mtk = rows.last()
		assertEquals("MediaTek", mtk.kindLabel)
		assertTrue(mtk.listed && mtk.attached)
		assertEquals(
			listOf("Freed from cdc_acm", "Autosuspend off", "Serial number added", "Chrome allowed", "Chrome and screen kept awake"), mtk.did
		)
		assertFalse("a listed device has no Add", mtk.leftAlone)
		val gadget = rows[1]
		assertFalse(gadget.listed)
		assertFalse(gadget.leftAlone)
		assertTrue("a keyboard is left alone", rows[0].leftAlone)
	}

	@Test fun aDetachedDeviceIsNotAttachedAndAnAddedOneIsListed() {
		val log = "1700000000|attach|1234:abcd|02/02/00|Gadget||\n1700000050|detach|1234:abcd||||\n"
		val added = BridgeConfig.of(BridgeSettings(custom = listOf(CustomDevice(UsbId(0x1234, 0xabcd), "Gadget"))))
		val row = recentDevices(BridgeEvent.parseAll(log), added).single()
		assertFalse(row.attached)
		assertEquals("Added by you", row.kindLabel)
		assertTrue(row.custom)
	}

	@Test fun anOlderPlugInDoesNotBorrowActionsFromTheNewer() {
		val log = """
			1700000000|attach|0e8d:2000|02/02/00|MT65xx Preloader|mediatek|
			1700000001|hook|0e8d:2000|||mediatek|unbind:cdc_acm
			1700000500|attach|0e8d:2000|02/02/00|MT65xx Preloader|mediatek|
		""".trimIndent()
		// Same device again later: the row is the latest plug-in, with only what the hooks did since (nothing yet).
		val row = recentDevices(BridgeEvent.parseAll(log), config).single()
		assertEquals(1700000500L, row.time)
		assertEquals(emptyList<String>(), row.did)
	}

	@Test fun unknownActionTagsAreHidden() {
		assertNull(actionLabel("whatever"))
		assertEquals("Open-with skipped", actionLabel("picker"))
	}
}
