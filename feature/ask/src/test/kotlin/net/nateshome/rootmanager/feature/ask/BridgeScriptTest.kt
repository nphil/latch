package net.nateshome.rootmanager.feature.ask

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs the helper's real `bridge.sh` under `/bin/sh` against a fake `/sys` (devices, interfaces, driver
 * folders whose `unbind` is a plain file) and fake `cmd`, `am` and `settings` that record what they are asked.
 */
class BridgeScriptTest {
	@get:Rule val tmp = TemporaryFolder()

	private val script = File("src/helper/bridge.sh").absoluteFile
	private lateinit var sys: File
	private lateinit var dir: File
	private lateinit var state: File
	private lateinit var proc: File
	private lateinit var calls: File
	private lateinit var fakes: File

	@Before fun setUp() {
		assumeTrue("needs /bin/sh", File("/bin/sh").canExecute())
		sys = tmp.newFolder("sys")
		File(sys, "bus/usb/devices").mkdirs()
		dir = tmp.newFolder("hwbridge")
		state = tmp.newFolder("state")
		proc = tmp.newFolder("proc")
		File(proc, "4242").mkdirs()
		calls = File(tmp.root, "calls.log")
		fakes = tmp.newFolder("fakes")
		fake("cmd", """
			echo "cmd ${'$'}*" >> "${'$'}CALLS"
			case "${'$'}1 ${'$'}2" in
				"deviceidle whitelist") [ -n "${'$'}3" ] || echo "system-excidle,com.example.other,10001" ;;
				"appops get") echo "${'$'}FAKE_APPOP" ;;
			esac
		""")
		fake("am", """
			echo "am ${'$'}*" >> "${'$'}CALLS"
			case "${'$'}1" in get-standby-bucket) echo 40 ;; esac
		""")
		fake("settings", """
			echo "settings ${'$'}*" >> "${'$'}CALLS"
			case "${'$'}1" in
				get) cat "${'$'}SETTING_FILE" 2>/dev/null || echo 60000 ;;
				put) echo "${'$'}4" > "${'$'}SETTING_FILE" ;;
			esac
		""")
	}

	private fun fake(name: String, body: String) {
		File(fakes, name).apply { writeText("#!/bin/sh\n" + body.trimIndent() + "\n"); setExecutable(true) }
	}

	private fun config(vararg lines: String) = File(dir, "config").writeText(lines.joinToString("\n") + "\n")

	/** A device with its interfaces: `driver` names the kernel driver bound to each (null: none). */
	private fun device(name: String, vid: String, pid: String, product: String, vararg ifaces: Triple<String, String, String?>, devClass: String = "00") {
		val d = File(sys, "bus/usb/devices/$name").apply { mkdirs() }
		File(d, "idVendor").writeText("$vid\n")
		File(d, "idProduct").writeText("$pid\n")
		File(d, "bDeviceClass").writeText("$devClass\n")
		File(d, "product").writeText("$product\n")
		File(d, "power").mkdirs()
		File(d, "power/control").writeText("auto\n")
		ifaces.forEachIndexed { i, (cls, sub, driver) ->
			val f = File(d, "$name:1.$i").apply { mkdirs() }
			File(f, "bInterfaceClass").writeText("$cls\n")
			File(f, "bInterfaceSubClass").writeText("$sub\n")
			File(f, "bInterfaceProtocol").writeText("00\n")
			if (driver != null) {
				val drv = File(sys, "bus/usb/drivers/$driver").apply { mkdirs() }
				File(drv, "unbind").writeText("")
				java.nio.file.Files.createSymbolicLink(File(f, "driver").toPath(), drv.toPath())
			}
		}
	}

	private fun unbound(driver: String) = File(sys, "bus/usb/drivers/$driver/unbind").readText()

	private fun run(ticks: Int = 3, extra: Map<String, String> = emptyMap()): String {
		val pb = ProcessBuilder("/bin/sh", script.path).redirectErrorStream(true)
		pb.environment().putAll(
			mapOf(
				"BR_SYS" to sys.path, "BR_DIR" to dir.path, "BR_STATE" to state.path, "BR_PROC" to proc.path, "BR_PARENT" to "4242",
				"BR_IDLE" to "0.05", "BR_FAST" to "0.05", "BR_TICKS" to "$ticks", "BR_UEVENT" to "",
				"BR_CMD" to File(fakes, "cmd").path, "BR_AM" to File(fakes, "am").path, "BR_SETTINGS" to File(fakes, "settings").path,
				"CALLS" to calls.path, "SETTING_FILE" to File(tmp.root, "timeout").path, "FAKE_APPOP" to "RUN_IN_BACKGROUND: ignore; time=+1d"
			) + extra
		)
		val p = pb.start()
		val out = p.inputStream.bufferedReader().readText()
		assertTrue("script timed out", p.waitFor(60, TimeUnit.SECONDS))
		assertEquals("script failed:\n$out", 0, p.exitValue())
		return out
	}

	private fun events() = File(dir, "events").takeIf { it.exists() }?.readLines().orEmpty()
	private fun callLog() = calls.takeIf { it.exists() }?.readLines().orEmpty()

	private val modem = Triple("02", "02", "cdc_acm")
	private val data = Triple("0a", "00", "ftdi_sio")

	@Test fun frees_only_serial_drivers_of_a_listed_device_and_sets_power_on() {
		config("browsers=com.android.chrome", "mediatek=0e8d:0003,0e8d:2000")
		device("1-1", "0e8d", "2000", "MT65xx Preloader", modem, data)
		// A keyboard, a USB disk and a hub on the same bus must be left alone, whatever their drivers.
		device("1-2", "046d", "c31c", "Keyboard", Triple("03", "01", "usbhid"))
		device("1-3", "0781", "5581", "Disk", Triple("08", "06", "usb-storage"))
		device("1-4", "05e3", "0610", "Hub", Triple("09", "00", "hub"), devClass = "09")
		run()
		assertEquals("1-1:1.0", unbound("cdc_acm"))
		assertEquals("1-1:1.1", unbound("ftdi_sio"))
		assertEquals("", unbound("usbhid"))
		assertEquals("", unbound("usb-storage"))
		assertEquals("", unbound("hub"))
		assertEquals("on", File(sys, "bus/usb/devices/1-1/power/control").readText().trim())
		assertEquals("auto", File(sys, "bus/usb/devices/1-2/power/control").readText().trim())
		val ev = events()
		assertTrue(ev.any { it.contains("|attach|0e8d:2000|02/02/00,0a/00/00|MT65xx Preloader|mediatek|") })
		assertEquals("each interface is freed once", 1, ev.count { it.endsWith("|unbind:cdc_acm@0") })
		assertEquals(1, ev.count { it.endsWith("|unbind:ftdi_sio@1") })
		assertTrue(ev.any { it.contains("|attach|046d:c31c|") && it.contains("|Keyboard||") })
		assertFalse(ev.any { it.contains("|attach|05e3:0610|") })
	}

	@Test fun does_nothing_without_a_config() {
		device("1-1", "0e8d", "2000", "MT65xx Preloader", modem)
		run()
		assertEquals("", unbound("cdc_acm"))
		assertEquals("auto", File(sys, "bus/usb/devices/1-1/power/control").readText().trim())
		assertEquals("", File(dir, "active").readText().trim())
		assertTrue(events().any { it.contains("|attach|0e8d:2000|") })
	}

	@Test fun matches_vendor_wildcards_and_interface_classes() {
		config("browsers=com.android.chrome", "esp=303a:*", "fastboot=class:ff/42/03")
		device("1-1", "303a", "1001", "ESP32-S3", Triple("02", "02", "cdc_acm"))
		device("1-2", "18d1", "4ee0", "Pixel", Triple("ff", "42", null))
		File(sys, "bus/usb/devices/1-2/1-2:1.0/bInterfaceProtocol").writeText("03\n")
		run()
		val ev = events()
		assertTrue(ev.any { it.contains("|attach|303a:1001|") && it.contains("|esp|") })
		assertTrue(ev.any { it.contains("|attach|18d1:4ee0|") && it.contains("|fastboot|") })
	}

	@Test fun rockchip_is_listed_by_vendor_and_rockusb_interface_only() {
		config("browsers=com.android.chrome", "rockchip=2207:*:ff/06/05")
		device("1-1", "2207", "350e", "RK3576", Triple("ff", "06", null))
		File(sys, "bus/usb/devices/1-1/1-1:1.0/bInterfaceProtocol").writeText("05\n")
		// The same vendor in Android: ADB (ff/42/01) must stay untouched.
		device("1-2", "2207", "0006", "Rockchip ADB", Triple("ff", "42", null))
		File(sys, "bus/usb/devices/1-2/1-2:1.0/bInterfaceProtocol").writeText("01\n")
		// The same interface class from another vendor is not Rockchip.
		device("1-3", "1234", "350e", "Other", Triple("ff", "06", null))
		File(sys, "bus/usb/devices/1-3/1-3:1.0/bInterfaceProtocol").writeText("05\n")
		run()
		val ev = events()
		assertTrue(ev.any { it.contains("|attach|2207:350e|ff/06/05|RK3576|rockchip|") })
		assertTrue(ev.any { it.contains("|attach|2207:0006|ff/42/01|Rockchip ADB||") })
		assertTrue(ev.any { it.contains("|attach|1234:350e|ff/06/05|Other||") })
		assertEquals("on", File(sys, "bus/usb/devices/1-1/power/control").readText().trim())
		assertEquals("auto", File(sys, "bus/usb/devices/1-2/power/control").readText().trim())
		assertEquals("auto", File(sys, "bus/usb/devices/1-3/power/control").readText().trim())
		uevent("ACTION" to "bind", "DEVTYPE" to "usb_device", "DEVPATH" to "/bus/usb/devices/1-1", "BUSNUM" to "001", "DEVNUM" to "007")
		assertTrue("a Rockchip with no driver to free is shown to apps at once", File(dir, "ready-001-007").exists())
		uevent("ACTION" to "bind", "DEVTYPE" to "usb_device", "DEVPATH" to "/bus/usb/devices/1-2", "BUSNUM" to "001", "DEVNUM" to "008")
		assertFalse(File(dir, "ready-001-008").exists())
	}

	@Test fun a_device_that_is_not_listed_is_only_logged() {
		config("browsers=com.android.chrome", "edl=05c6:9008")
		device("1-1", "1234", "abcd", "Gadget", modem)
		run()
		assertEquals("", unbound("cdc_acm"))
		assertEquals("", File(dir, "active").readText().trim())
		assertTrue(callLog().none { it.startsWith("cmd deviceidle whitelist +") })
		assertTrue(events().any { it.contains("|attach|1234:abcd|") && it.contains("|Gadget||") })
	}

	@Test fun keepalive_is_set_while_attached_and_put_back_after_detach() {
		config("browsers=com.android.chrome", "mediatek=0e8d:2000")
		device("1-1", "0e8d", "2000", "MT65xx Preloader", modem)
		// Phase one: the device is there. The worker stops after three passes, as if the helper ended: it restores on exit,
		// so check the calls it made in order.
		run()
		val c = callLog()
		val on = c.indexOfFirst { it == "cmd deviceidle whitelist +com.android.chrome" }
		val off = c.indexOfFirst { it == "cmd deviceidle whitelist -com.android.chrome" }
		assertTrue("whitelisted: $c", on >= 0)
		assertTrue("removed after it ended: $c", off > on)
		assertTrue(c.any { it == "cmd appops set com.android.chrome RUN_IN_BACKGROUND allow" })
		assertTrue(c.any { it == "cmd appops set com.android.chrome RUN_IN_BACKGROUND ignore" })
		assertTrue(c.any { it == "am set-standby-bucket com.android.chrome active" })
		assertTrue(c.any { it == "am set-standby-bucket com.android.chrome rare" })
		assertTrue(c.any { it == "settings put system screen_off_timeout 1800000" })
		assertTrue(c.any { it == "settings put system screen_off_timeout 60000" })
		assertFalse(File(state, "saved").exists())
		assertEquals("", File(dir, "active").readText().trim())
		assertTrue(events().any { it.contains("|hook|0e8d:2000|") && it.endsWith("|keepalive") })
	}

	@Test fun leftovers_from_a_crash_are_undone_at_start() {
		File(state, "saved").writeText("doze|com.android.chrome|\nscreen||1800000|60000\n")
		run(ticks = 1)
		val c = callLog()
		assertTrue(c.any { it == "cmd deviceidle whitelist -com.android.chrome" })
		assertFalse(File(state, "saved").exists())
	}

	@Test fun detach_is_logged_and_clears_the_active_file() {
		config("browsers=com.android.chrome", "edl=05c6:9008")
		device("1-1", "05c6", "9008", "QUSB__BULK", Triple("ff", "ff", null))
		val pb = ProcessBuilder("/bin/sh", script.path).redirectErrorStream(true)
		pb.environment().putAll(
			mapOf(
				"BR_SYS" to sys.path, "BR_DIR" to dir.path, "BR_STATE" to state.path, "BR_PROC" to proc.path, "BR_PARENT" to "4242",
				"BR_IDLE" to "0.05", "BR_FAST" to "0.05", "BR_UEVENT" to "",
				"BR_CMD" to File(fakes, "cmd").path, "BR_AM" to File(fakes, "am").path, "BR_SETTINGS" to File(fakes, "settings").path,
				"CALLS" to calls.path, "SETTING_FILE" to File(tmp.root, "timeout").path, "FAKE_APPOP" to "RUN_IN_BACKGROUND: allow"
			)
		)
		val p = pb.start()
		try {
			val active = File(dir, "active")
			assertTrue("device seen", waitFor { active.exists() && active.readText().trim() == "05c6:9008" })
			File(sys, "bus/usb/devices/1-1").deleteRecursively()
			assertTrue("detach logged", waitFor { events().any { it.contains("|detach|05c6:9008|") } })
			assertTrue("active cleared", waitFor { active.readText().trim().isEmpty() })
		} finally {
			File(proc, "4242").deleteRecursively()
			assertTrue("ends with its parent", p.waitFor(30, TimeUnit.SECONDS))
		}
	}

	/** Runs [body] with the script's functions loaded (BR_LIB_ONLY) against the fake sysfs. */
	private fun lib(body: String, env: Map<String, String> = emptyMap()): String {
		val pb = ProcessBuilder("/bin/sh", "-c", ". \"${script.path}\"\n$body").redirectErrorStream(true)
		pb.environment().putAll(
			mapOf("BR_SYS" to sys.path, "BR_DIR" to dir.path, "BR_STATE" to state.path, "BR_PROC" to proc.path, "BR_LIB_ONLY" to "1", "BR_UEVENT" to "") + env
		)
		val p = pb.start()
		val out = p.inputStream.bufferedReader().readText()
		assertTrue("script timed out", p.waitFor(60, TimeUnit.SECONDS))
		assertEquals("script failed:\n$out", 0, p.exitValue())
		return out
	}

	@Test fun the_cdc_control_interface_is_freed_before_the_data_interface() {
		config("browsers=com.android.chrome", "mediatek=0e8d:2000")
		// Data interface first in sysfs order, control second: the control one must still go first.
		device("1-1", "0e8d", "2000", "MT65xx Preloader", Triple("0a", "00", "ftdi_sio"), Triple("02", "02", "cdc_acm"))
		run(ticks = 1)
		val tags = events().filter { it.contains("|unbind:") }.map { it.substringAfterLast('|') }
		assertEquals(listOf("unbind:cdc_acm@1", "unbind:ftdi_sio@0"), tags)
	}

	@Test fun a_failed_unbind_is_logged_with_its_driver_and_error() {
		config("browsers=com.android.chrome", "mediatek=0e8d:2000")
		device("1-1", "0e8d", "2000", "MT65xx Preloader", modem)
		// A folder where the kernel's write-only file would be: the write fails, as for any root.
		File(sys, "bus/usb/drivers/cdc_acm/unbind").apply { delete(); mkdirs() }
		run(ticks = 1)
		val failed = events().map { it.substringAfterLast('|') }.single { it.startsWith("unbind-failed:") }
		assertTrue(failed, failed.startsWith("unbind-failed:cdc_acm@0:") && failed.length > "unbind-failed:cdc_acm@0:".length)
		assertFalse(failed.contains(','))
	}

	@Test fun a_driver_that_is_not_ours_is_named_once_and_left_alone() {
		config("browsers=com.android.chrome", "mediatek=0e8d:2000")
		device("1-1", "0e8d", "2000", "Odd", Triple("03", "00", "usbhid"))
		run(ticks = 3)
		assertEquals("", unbound("usbhid"))
		assertEquals(1, events().count { it.endsWith("|driver:usbhid@0") })
	}

	@Test fun a_driver_that_binds_again_is_freed_again() {
		config("browsers=com.android.chrome", "mediatek=0e8d:2000")
		device("1-1", "0e8d", "2000", "MT65xx Preloader", modem)
		val iface = File(sys, "bus/usb/devices/1-1/1-1:1.0")
		val d = File(sys, "bus/usb/devices/1-1").path
		lib(
			"""
			free_interfaces "$d" 1-1 0e8d:2000 mediatek
			free_interfaces "$d" 1-1 0e8d:2000 mediatek
			rm "${iface.path}/driver"
			free_interfaces "$d" 1-1 0e8d:2000 mediatek
			ln -s "${File(sys, "bus/usb/drivers/cdc_acm").path}" "${iface.path}/driver"
			free_interfaces "$d" 1-1 0e8d:2000 mediatek
			"""
		)
		assertEquals("freed on the first bind and again after the rebind", 2, events().count { it.endsWith("|unbind:cdc_acm@0") })
	}

	private fun uevent(vararg env: Pair<String, String>) {
		val pb = ProcessBuilder("/bin/sh", script.path, "uevent").redirectErrorStream(true)
		pb.environment().putAll(mapOf("BR_SYS" to sys.path, "BR_DIR" to dir.path, "BR_STATE" to state.path, "BR_UEVENT" to "", "SUBSYSTEM" to "usb") + env)
		val p = pb.start()
		val out = p.inputStream.bufferedReader().readText()
		assertTrue(p.waitFor(30, TimeUnit.SECONDS))
		assertEquals("uevent failed:\n$out", 0, p.exitValue())
	}

	@Test fun a_kernel_bind_event_frees_a_listed_device_at_once_and_marks_it_ready() {
		config("browsers=com.android.chrome", "mediatek=0e8d:2000")
		device("1-1", "0e8d", "2000", "MT65xx Preloader", modem, Triple("0a", "00", null))
		uevent("ACTION" to "bind", "DEVTYPE" to "usb_interface", "DRIVER" to "cdc_acm", "DEVPATH" to "/bus/usb/devices/1-1/1-1:1.0")
		assertEquals("1-1:1.0", unbound("cdc_acm"))
		assertTrue(events().any { it.endsWith("|unbind:cdc_acm@0") })
		assertFalse("not ready before all interfaces are probed", File(dir, "ready-001-005").exists())
		uevent("ACTION" to "bind", "DEVTYPE" to "usb_device", "DEVPATH" to "/bus/usb/devices/1-1", "BUSNUM" to "001", "DEVNUM" to "005")
		assertTrue(File(dir, "ready-001-005").exists())
		uevent("ACTION" to "remove", "DEVTYPE" to "usb_device", "DEVPATH" to "/bus/usb/devices/1-1", "BUSNUM" to "001", "DEVNUM" to "005")
		assertFalse(File(dir, "ready-001-005").exists())
	}

	@Test fun a_kernel_event_for_an_unlisted_device_does_nothing() {
		config("browsers=com.android.chrome", "edl=05c6:9008")
		device("1-1", "1234", "abcd", "Gadget", modem)
		uevent("ACTION" to "bind", "DEVTYPE" to "usb_device", "DEVPATH" to "/bus/usb/devices/1-1", "BUSNUM" to "001", "DEVNUM" to "006")
		assertEquals("", unbound("cdc_acm"))
		assertFalse(File(dir, "ready-001-006").exists())
		assertTrue(events().isEmpty())
	}

	@Test fun the_loop_marks_a_probed_listed_device_ready() {
		config("browsers=com.android.chrome", "mediatek=0e8d:2000")
		device("1-1", "0e8d", "2000", "MT65xx Preloader", modem)
		val d = File(sys, "bus/usb/devices/1-1")
		File(d, "busnum").writeText("1\n")
		File(d, "devnum").writeText("12\n")
		File(sys, "bus/usb/drivers/usb").mkdirs()
		java.nio.file.Files.createSymbolicLink(File(d, "driver").toPath(), File(sys, "bus/usb/drivers/usb").toPath())
		lib("scan", mapOf("BR_CMD" to File(fakes, "cmd").path, "BR_AM" to File(fakes, "am").path, "BR_SETTINGS" to File(fakes, "settings").path, "CALLS" to calls.path))
		assertTrue(File(dir, "ready-001-012").exists())
		assertEquals("1-1:1.0", unbound("cdc_acm"))
	}

	private fun waitFor(check: () -> Boolean): Boolean {
		val end = System.nanoTime() + 20_000_000_000L
		while (System.nanoTime() < end) {
			if (check()) return true
			Thread.sleep(50)
		}
		return false
	}

	@Test fun stops_when_its_parent_is_gone() {
		config("browsers=com.android.chrome", "edl=05c6:9008")
		File(proc, "4242").deleteRecursively()
		// No ticks limit: it must return by itself because the parent folder is gone.
		run(ticks = 0)
	}
}
