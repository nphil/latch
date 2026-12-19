package net.nateshome.rootmanager.feature.bridge.hook

import android.hardware.usb.UsbDevice
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import net.nateshome.rootmanager.feature.bridge.BridgeFiles
import net.nateshome.rootmanager.feature.bridge.DeviceSignature
import net.nateshome.rootmanager.feature.bridge.HookIds
import net.nateshome.rootmanager.feature.bridge.HookState
import net.nateshome.rootmanager.feature.bridge.HookStatus
import net.nateshome.rootmanager.feature.bridge.IfaceClass
import net.nateshome.rootmanager.feature.bridge.UsbId
import net.nateshome.rootmanager.feature.bridge.signatureFromDescriptors
import java.io.File
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * The Hardware bridge's part inside system_server (scope `system`). Four small jobs, each fail-soft: a class or
 * method that is not there on this Android is logged and skipped, never an error for the system.
 *
 *  1. USB permission: a chosen browser has permission for a listed device without the "Allow?" dialog.
 *  2. Serial number: a listed device that reports none gets [net.nateshome.rootmanager.feature.bridge.syntheticSerial].
 *  3. No "Open with" picker for a listed device.
 *  4. While a listed device is plugged in, a chosen browser is not frozen (Android's and Xiaomi's freezers) and
 *     not killed as a cached or empty process.
 *  5. A listed device is announced to apps only once the helper has taken serial drivers off it.
 *
 * What counts as "listed" comes from [HookPolicy] (the app's config file). The class and method names are
 * Android 16's (read from the device's own services.jar and miui-services.jar).
 */
class BridgeModule : XposedModule() {
	private val dir = File(BridgeFiles.DIR)
	private val policy = HookPolicy(dir)
	private val report = HookReport(dir)
	private val uidCache = HashMap<Int, Pair<Long, Boolean>>()

	/** Set while one hook is being installed: the parts of it this firmware does not have. */
	private val notFound = ArrayList<String>()

	/** Set while one hook is being installed: its id, for the hookers it creates. */
	private var installing = ""

	override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
		val cl = param.classLoader
		install(HookIds.PERMISSION) { hookPermission(cl) }
		install(HookIds.SERIAL) { hookSerial(cl) }
		install(HookIds.PICKER) { hookPicker(cl) }
		install(HookIds.FREEZER) { hookAndroidFreezer(cl) }
		install(HookIds.GREEZE) { hookGreeze(cl) }
		install(HookIds.KILL) { hookKill(cl) }
		install(HookIds.ATTACH) { hookAttach(cl) }
		// After the report, so "alive" always comes with a `hooks` file that says what loaded.
		policy.markAlive()
	}

	/** Installs one hook and tells the app how it went. A failure here is logged and reported, never thrown. */
	private fun install(id: String, block: () -> Int) {
		notFound.clear()
		installing = id
		val status = try {
			val n = block()
			if (n > 0) {
				HookStatus(id, HookState.ON, n, notFound.joinToString(", ").let { if (it.isEmpty()) "" else "not found: $it" })
			} else {
				HookStatus(id, HookState.MISSING, 0, notFound.joinToString(", ").ifEmpty { "nothing to hook" })
			}
		} catch (t: Throwable) {
			HookStatus(id, HookState.ERROR, 0, HookReport.describe(t))
		}
		report.installed(status)
		log(if (status.healthy) Log.INFO else Log.WARN, TAG, "$id: ${status.state.word} ${status.count} ${status.detail}")
	}

	/** A class this hook needs; when it is not in this firmware the hook is reported as missing. */
	private fun load(cl: ClassLoader, name: String): Class<*>? =
		runCatching { Class.forName(name, false, cl) }.getOrNull().also { if (it == null) notFound += "class ${name.substringAfterLast('.')}" }

	private fun methods(cls: Class<*>, name: String, accept: (Method) -> Boolean = { true }): List<Method> =
		cls.declaredMethods.filter { it.name == name && accept(it) }.also { if (it.isEmpty()) notFound += "method $name" }

	private fun hookAll(list: List<Method>, body: (XposedInterface.Chain) -> Any?): Int {
		for (m in list) hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(ChainHooker(installing, m.name, report, body))
		return list.size
	}

	private fun signature(d: UsbDevice?): DeviceSignature? = runCatching {
		d ?: return null
		DeviceSignature(
			UsbId(d.vendorId, d.productId),
			(0 until d.interfaceCount).map { i -> d.getInterface(i).let { IfaceClass(it.interfaceClass, it.interfaceSubclass, it.interfaceProtocol) } }
		)
	}.getOrNull()

	// 1. Permission. hasPermission answers Chrome's own check; checkPermission guards opening the device. Either can be
	// compiled into the other, so both are hooked.

	private fun grants(chain: XposedInterface.Chain): Boolean {
		val pkg = chain.getArg(1) as? String
		val sig = signature(chain.getArg(0) as? UsbDevice) ?: return false
		if (!policy.serves(sig, pkg)) return false
		policy.record(sig, "grant:$pkg")
		return true
	}

	private fun hookPermission(cl: ClassLoader): Int {
		val cls = load(cl, "com.android.server.usb.UsbUserPermissionManager") ?: return 0
		val shape = { m: Method -> m.parameterTypes.map { it.name } == listOf("android.hardware.usb.UsbDevice", "java.lang.String", "int", "int") }
		var n = hookAll(methods(cls, "hasPermission", shape)) { chain ->
			val result = chain.proceed()
			if (result == true || !grants(chain)) result else true
		}
		n += hookAll(methods(cls, "checkPermission", shape)) { chain -> if (grants(chain)) null else chain.proceed() }
		return n
	}

	// 2. Serial number, read by the browser through UsbDevice.getSerialNumber, answered here in system_server.

	private fun hookSerial(cl: ClassLoader): Int {
		val cls = load(cl, "com.android.server.usb.UsbSerialReader") ?: return 0
		val device: Field = runCatching { cls.getDeclaredField("mDevice").apply { isAccessible = true } }.getOrNull()
			?: return 0.also { notFound += "field mDevice" }
		return hookAll(methods(cls, "getSerial") { it.parameterTypes.size == 1 }) { chain ->
			val reported = chain.proceed() as? String
			val sig = signature(device.get(chain.thisObject) as? UsbDevice)
			val serial = sig?.let { policy.serialFor(it, chain.getArg(0) as? String, reported) }
			if (serial != null) policy.record(sig, "serial")
			serial ?: reported
		}
	}

	// 3. The "Open with" picker.

	private fun hookPicker(cl: ClassLoader): Int {
		val cls = load(cl, "com.android.server.usb.UsbProfileGroupSettingsManager") ?: return 0
		return hookAll(methods(cls, "resolveActivity") { m -> m.parameterTypes.getOrNull(1)?.name == "android.hardware.usb.UsbDevice" }) { chain ->
			val sig = signature(chain.getArg(1) as? UsbDevice)
			if (sig != null && policy.kindOf(sig) != null) {
				policy.record(sig, "picker")
				null
			} else {
				chain.proceed()
			}
		}
	}

	// 4. Keep a chosen browser running while a listed device is plugged in.

	private fun packagesForUid(uid: Int): Array<*>? = runCatching {
		val at = Class.forName("android.app.ActivityThread").getMethod("getPackageManager").invoke(null)
		Class.forName("android.content.pm.IPackageManager").getMethod("getPackagesForUid", Int::class.javaPrimitiveType).invoke(at, uid) as? Array<*>
	}.getOrNull()

	/** True when [uid] belongs to a chosen browser and a listed device is plugged in. Cached for half a minute per uid. */
	private fun uidServed(uid: Int): Boolean {
		if (!policy.deviceAttached()) return false
		val now = System.currentTimeMillis()
		synchronized(uidCache) { uidCache[uid]?.takeIf { now - it.first < 30_000 }?.let { return it.second } }
		val served = packagesForUid(uid)?.any { policy.keepAlive(it as? String) } == true
		synchronized(uidCache) { uidCache[uid] = now to served }
		return served
	}

	private fun processServed(record: Any?): Boolean = runCatching {
		if (record == null || !policy.deviceAttached()) return false
		val info = record.javaClass.getField("info").get(record) as android.content.pm.ApplicationInfo
		policy.keepAlive(info.packageName)
	}.getOrDefault(false)

	/** Android's own freezer: every way of freezing one process record. */
	private fun hookAndroidFreezer(cl: ClassLoader): Int {
		val cls = load(cl, "com.android.server.am.CachedAppOptimizer") ?: return 0
		val names = listOf("freezeAppAsyncLSP", "freezeAppAsyncInternalLSP", "freezeAppAsyncAtEarliestLSP", "freezeAppAsyncImmediateLSP", "forceFreezeAppAsyncLSP")
		return names.sumOf { name ->
			hookAll(methods(cls, name) { it.returnType == Void.TYPE && it.parameterTypes.firstOrNull()?.name == "com.android.server.am.ProcessRecord" }) { chain ->
				if (processServed(chain.getArg(0))) null else chain.proceed()
			}
		}
	}

	/** Xiaomi's freezer (Greeze, "Millet"): it freezes whole uids when the screen is off or an app goes to the background. */
	private fun hookGreeze(cl: ClassLoader): Int {
		val cls = load(cl, "com.miui.server.greeze.GreezeManagerService") ?: return 0
		var n = hookAll(methods(cls, "freezeUids") { it.parameterTypes.firstOrNull() == IntArray::class.java }) { chain ->
			val uids = chain.getArg(0) as? IntArray
			val keep = uids?.filter { !uidServed(it) }?.toIntArray()
			if (uids == null || keep == null || keep.size == uids.size) {
				chain.proceed()
			} else {
				val args = chain.args.toTypedArray()
				args[0] = keep
				chain.proceed(args)
			}
		}
		// freezeUid answers with a word for why it did not freeze; "INVALID" is the one it uses for a uid it cannot freeze.
		n += hookAll(methods(cls, "freezeUid") { it.returnType == String::class.java && it.parameterTypes.firstOrNull() == Int::class.javaPrimitiveType }) { chain ->
			if (uidServed(chain.getArg(0) as Int)) "INVALID" else chain.proceed()
		}
		n += hookAll(methods(cls, "freezeAction") { it.returnType == Boolean::class.javaPrimitiveType && it.parameterTypes.firstOrNull() == Int::class.javaPrimitiveType }) { chain ->
			if (uidServed(chain.getArg(0) as Int)) false else chain.proceed()
		}
		return n
	}

	/** Killing a browser only because it is a cached or empty process; real memory pressure (lmkd) is not stopped. */
	private fun hookKill(cl: ClassLoader): Int {
		val cls = load(cl, "com.android.server.am.ProcessRecord") ?: return 0
		val exit = Class.forName("android.app.ApplicationExitInfo")
		val other = exit.getField("REASON_OTHER").getInt(null)
		val trimmed = listOf("SUBREASON_TOO_MANY_CACHED", "SUBREASON_TOO_MANY_EMPTY", "SUBREASON_TRIM_EMPTY", "SUBREASON_LARGE_CACHED", "SUBREASON_CACHED_IDLE_FORCED_APP_STANDBY")
			.mapNotNull { name -> runCatching { exit.getField(name).getInt(null) }.getOrNull() }.toSet()
		if (trimmed.isEmpty()) return 0.also { notFound += "exit reasons" }
		return hookAll(methods(cls, "killLocked") { m -> m.parameterTypes.count { it == Int::class.javaPrimitiveType } >= 2 }) { chain ->
			val ints = chain.executable.parameterTypes.indices.filter { chain.executable.parameterTypes[it] == Int::class.javaPrimitiveType }
			val reason = chain.getArg(ints[0]) as Int
			val sub = chain.getArg(ints[1]) as Int
			if (reason == other && sub in trimmed && processServed(chain.thisObject)) null else chain.proceed()
		}
	}

	// 5. A listed device reaches apps only after the helper took the serial drivers off it. A browser claims the
	// device a few milliseconds after Android announces it, while cdc_acm binds up to a fifth of a second after the
	// device appears; held here (on the USB host thread, before the device is added), the browser never races it.

	private fun hookAttach(cl: ClassLoader): Int {
		val cls = load(cl, "com.android.server.usb.UsbHostManager") ?: return 0
		val shape = { m: Method -> m.parameterTypes.map { it.name } == listOf("java.lang.String", "int", "int", "[B") }
		return hookAll(methods(cls, "usbDeviceAdded", shape)) { chain ->
			val sig = signatureFromDescriptors(chain.getArg(3) as? ByteArray)
			if (sig != null && policy.kindOf(sig) != null) {
				when (val waited = policy.awaitReady(chain.getArg(0) as? String)) {
					null -> Unit
					-1L -> policy.record(sig, "gate-timeout")
					else -> policy.record(sig, "gate:$waited")
				}
			}
			chain.proceed()
		}
	}

	private companion object {
		const val TAG = "hwbridge"
	}
}
