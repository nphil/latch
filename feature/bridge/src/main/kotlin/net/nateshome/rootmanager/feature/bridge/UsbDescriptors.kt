package net.nateshome.rootmanager.feature.bridge

/**
 * The device's identity from its raw USB descriptors, as system_server's `UsbHostManager.usbDeviceAdded` gets them
 * (device descriptor, then every configuration with its interfaces), before any `UsbDevice` exists. Only
 * alternate setting 0 of each interface counts, the same as the helper reads from sysfs. Null when the bytes do
 * not start with a device descriptor.
 */
fun signatureFromDescriptors(bytes: ByteArray?): DeviceSignature? {
	if (bytes == null || bytes.size < 18 || bytes[1].toInt() != 1) return null
	fun u8(i: Int) = bytes[i].toInt() and 0xff
	val id = UsbId(u8(8) or (u8(9) shl 8), u8(10) or (u8(11) shl 8))
	val ifaces = ArrayList<IfaceClass>()
	var i = 0
	while (i + 1 < bytes.size) {
		val len = u8(i)
		if (len < 2 || i + len > bytes.size) break
		if (u8(i + 1) == 4 && len >= 9 && u8(i + 3) == 0) ifaces += IfaceClass(u8(i + 5), u8(i + 6), u8(i + 7))
		i += len
	}
	return DeviceSignature(id, ifaces)
}

/** The helper's "ready" file name for a usbfs address like `/dev/bus/usb/001/005`, or null for any other form. */
fun readyFileName(address: String?): String? {
	val parts = address?.trimEnd('/')?.split('/') ?: return null
	if (parts.size < 2) return null
	val bus = parts[parts.size - 2].toIntOrNull() ?: return null
	val dev = parts.last().toIntOrNull() ?: return null
	return "ready-%03d-%03d".format(bus, dev)
}
