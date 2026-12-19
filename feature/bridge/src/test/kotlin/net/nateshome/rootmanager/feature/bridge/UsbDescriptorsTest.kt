package net.nateshome.rootmanager.feature.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsbDescriptorsTest {
	private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

	/** The MediaTek preloader as the kernel reports it: CDC control (02/02/01) with functional descriptors, then data (0a/00/00). */
	private val preloader = bytes(
		18, 1, 0x00, 0x02, 0x02, 0x00, 0x00, 64, 0x8d, 0x0e, 0x00, 0x20, 0x00, 0x01, 1, 2, 0, 1,
		9, 2, 67, 0, 2, 1, 0, 0x80, 50,
		9, 4, 0, 0, 1, 0x02, 0x02, 0x01, 0,
		5, 0x24, 0x00, 0x10, 0x01,
		7, 5, 0x81, 3, 16, 0, 10,
		9, 4, 1, 0, 2, 0x0a, 0x00, 0x00, 0,
		9, 4, 1, 1, 2, 0xff, 0x00, 0x00, 0,
		7, 5, 0x82, 2, 0, 2, 0,
		7, 5, 0x02, 2, 0, 2, 0
	)

	@Test fun readsIdAndTheFirstSettingOfEachInterface() {
		val sig = signatureFromDescriptors(preloader)!!
		assertEquals(UsbId(0x0e8d, 0x2000), sig.id)
		assertEquals("alternate setting 1 is not what sysfs shows", listOf(IfaceClass(2, 2, 1), IfaceClass(10, 0, 0)), sig.ifaces)
	}

	@Test fun rejectsWhatIsNotADeviceDescriptor() {
		assertNull(signatureFromDescriptors(null))
		assertNull(signatureFromDescriptors(bytes(9, 2, 0, 0)))
		// A truncated tail is ignored, the device itself still counts.
		assertEquals(UsbId(0x0e8d, 0x2000), signatureFromDescriptors(preloader.copyOf(30))!!.id)
	}

	@Test fun readyNamesMatchTheHelpers() {
		assertEquals("ready-001-005", readyFileName("/dev/bus/usb/001/005"))
		assertEquals("ready-002-120", readyFileName("/dev/bus/usb/2/120"))
		assertNull(readyFileName("usb"))
		assertNull(readyFileName(null))
	}
}
