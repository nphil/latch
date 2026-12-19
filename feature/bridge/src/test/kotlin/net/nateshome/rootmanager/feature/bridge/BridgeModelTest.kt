package net.nateshome.rootmanager.feature.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeModelTest {
	private fun dev(id: String, vararg ifaces: String) = DeviceSignature(UsbId.parse(id)!!, ifaces.map { IfaceClass.parse(it)!! })

	@Test fun rockchipListsOnlyItsRockusbInterface() {
		val c = BridgeConfig.of(BridgeSettings())
		assertEquals("rockchip", c.kindOf(dev("2207:350e", "ff/06/05")))
		assertEquals("another chip in MaskROM", "rockchip", c.kindOf(dev("2207:350b", "ff/06/05")))
		assertNull("Rockchip ADB stays untouched", c.kindOf(dev("2207:0006", "ff/42/01")))
		assertNull("Rockchip fastboot stays untouched", c.kindOf(dev("2207:0006", "ff/42/03")))
		assertNull("Rockchip MTP plus ADB stays untouched", c.kindOf(dev("2207:0011", "06/01/01", "ff/42/01")))
		assertNull("the same interface class from another vendor", c.kindOf(dev("1234:350e", "ff/06/05")))
	}

	@Test fun productPatternWithInterfaceNeedsBoth() {
		assertTrue(matchesPattern("2207:350e:ff/06/05", dev("2207:350e", "ff/06/05")))
		assertFalse(matchesPattern("2207:350e:ff/06/05", dev("2207:350b", "ff/06/05")))
		assertFalse(matchesPattern("2207:350e:ff/06/05", dev("2207:350e", "ff/42/01")))
		assertFalse("a malformed class never matches", matchesPattern("2207:*:ff/06", dev("2207:350e", "ff/06/05")))
	}

	@Test fun settingsSavedBeforeRockchipTurnItOnButKeepUserChoices() {
		// A file from before Rockchip existed: no "offered", the user had turned ESP off.
		val old = BridgeSettings(types = setOf(DeviceKind.MEDIATEK, DeviceKind.EDL, DeviceKind.SERIAL))
		val now = old.withNewKinds()
		assertTrue(DeviceKind.ROCKCHIP in now.types)
		assertFalse("a type the user turned off stays off", DeviceKind.ESP in now.types)
		// Once offered, turning Rockchip off sticks.
		val off = now.copy(types = now.types - DeviceKind.ROCKCHIP)
		assertEquals(off, off.withNewKinds())
	}

	@Test fun defaultsListTheFourKinds() {
		val c = BridgeConfig.of(BridgeSettings())
		assertEquals("mediatek", c.kindOf(dev("0e8d:0003")))
		assertEquals("mediatek", c.kindOf(dev("0e8d:201c")))
		assertEquals("edl", c.kindOf(dev("05c6:9008")))
		assertEquals("esp", c.kindOf(dev("303a:1001")))
		assertEquals("serial", c.kindOf(dev("0403:6001")))
		assertEquals("serial", c.kindOf(dev("1a86:7523")))
		assertEquals("serial", c.kindOf(dev("10c4:ea60")))
		assertNull("fastboot is not listed", c.kindOf(dev("18d1:4ee0", "ff/42/03")))
		assertNull(c.kindOf(dev("046d:c31c", "03/01/01")))
		assertNull("only the listed Silicon Labs product", c.kindOf(dev("10c4:8108")))
	}

	@Test fun turnedOffTypesAreNotListed() {
		val c = BridgeConfig.of(BridgeSettings(types = setOf(DeviceKind.EDL)))
		assertNull(c.kindOf(dev("0e8d:0003")))
		assertEquals("edl", c.kindOf(dev("05c6:9008")))
	}

	@Test fun customDevicesMatchByIds() {
		val s = BridgeSettings(custom = listOf(CustomDevice(UsbId(0x1234, 0xabcd), "Gadget")))
		val c = BridgeConfig.of(s)
		assertEquals(CUSTOM_KIND, c.kindOf(dev("1234:abcd")))
		assertNull(c.kindOf(dev("1234:abce")))
	}

	@Test fun configRoundTripsAndNeverEmitsOffTypes() {
		val s = BridgeSettings(types = setOf(DeviceKind.MEDIATEK, DeviceKind.ESP), custom = listOf(CustomDevice(UsbId(0x1234, 0xabcd))), browsers = setOf("com.android.chrome", "com.chrome.beta"))
		val text = BridgeConfig.of(s).render()
		assertTrue(text.contains("browsers=com.android.chrome,com.chrome.beta\n"))
		assertTrue(text.contains("mediatek=0e8d:0003,0e8d:2000,0e8d:2001,0e8d:201c,0e8d:3000\n"))
		assertTrue(text.contains("esp=303a:*\n"))
		assertTrue(text.contains("custom=1234:abcd\n"))
		assertFalse(text.contains("edl="))
		val back = BridgeConfig.parse(text)
		assertEquals(BridgeConfig.of(s), back)
		assertTrue(back.serves("com.chrome.beta"))
		assertFalse(back.serves("org.mozilla.firefox"))
		assertFalse(back.serves(null))
	}

	@Test fun syntheticSerialIsStablePerVendorAndProduct() {
		assertEquals("BRIDGE-0E8D-0003", syntheticSerial(UsbId(0x0e8d, 0x0003)))
		assertEquals(syntheticSerial(UsbId(0x05c6, 0x9008)), syntheticSerial(UsbId.parse("05C6:9008")!!))
	}

	@Test fun malformedIdsAreRejected() {
		assertNull(UsbId.parse("0e8d"))
		assertNull(UsbId.parse("e8d:3"))
		assertNull(UsbId.parse("zzzz:0000"))
		assertNull(IfaceClass.parse("ff/42"))
		assertFalse(matchesPattern("0e8d:*:1", dev("0e8d:0003")))
		assertFalse(matchesPattern("class:ff/42", dev("0e8d:0003", "ff/42/03")))
	}

	@Test fun keyboardsStorageAudioAndNetworkAreLeftAlone() {
		fun left(vararg i: String) = isLeftAlone(i.map { IfaceClass.parse(it)!! })
		assertTrue(left("03/01/01"))
		assertTrue(left("08/06/50"))
		assertTrue(left("01/01/00", "01/02/00"))
		assertTrue(left("02/06/00", "0a/00/00"))
		assertFalse("a modem is not left alone", left("02/02/01", "0a/00/00"))
		assertFalse("a vendor interface is not left alone", left("ff/42/03"))
		assertFalse(left())
	}
}
