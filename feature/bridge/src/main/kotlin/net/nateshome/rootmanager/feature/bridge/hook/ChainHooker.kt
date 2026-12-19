package net.nateshome.rootmanager.feature.bridge.hook

import io.github.libxposed.api.XposedInterface

/**
 * The one class that implements the framework's `Hooker` for every hook. It is a named class on purpose: a Kotlin
 * lambda turned into a `Hooker` is a synthetic class that R8 once stripped of its `intercept` method (release 0.1.8),
 * and `app/proguard-rules.pro` plus `tools/check-hooks.py` now keep and check this one class.
 *
 * Fail open: if [body] throws (not the original method: that one's exception is the system's own), the failure is
 * reported to the app and rethrown, and the framework, in protective mode, runs the stock method instead. After
 * [LIMIT] failures in a row this hooker stops doing anything but `proceed()`.
 */
class ChainHooker(
	private val id: String,
	private val method: String,
	private val report: HookReport,
	private val body: (XposedInterface.Chain) -> Any?
) : XposedInterface.Hooker {
	private val key = "$id/$method"

	@Volatile private var failures = 0

	@Volatile private var off = false

	override fun intercept(chain: XposedInterface.Chain): Any? {
		if (off) return chain.proceed()
		val tracked = TrackedChain(chain)
		try {
			val result = body(tracked)
			if (failures != 0) {
				failures = 0
				report.recovered(key)
			}
			return result
		} catch (t: Throwable) {
			// What the stock method threw is not ours to count: permission errors are part of normal use.
			if (t !== tracked.thrown) {
				failures++
				off = failures >= LIMIT
				report.failed(key, t, off)
			}
			throw t
		}
	}

	/** Remembers what `proceed` threw, so [intercept] can tell the stock method's exception from its own. */
	private class TrackedChain(private val inner: XposedInterface.Chain) : XposedInterface.Chain by inner {
		var thrown: Throwable? = null

		private inline fun <T> track(run: () -> T): T = try { run() } catch (t: Throwable) { thrown = t; throw t }

		override fun proceed(): Any? = track { inner.proceed() }
		override fun proceed(args: Array<out Any?>): Any? = track { inner.proceed(args) }
		override fun proceedWith(thisObject: Any): Any? = track { inner.proceedWith(thisObject) }
		override fun proceedWith(thisObject: Any, args: Array<out Any?>): Any? = track { inner.proceedWith(thisObject, args) }
	}

	companion object {
		const val LIMIT = 5
	}
}
