package net.nateshome.rootmanager.feature.bridge

import io.github.libxposed.api.XposedInterface
import net.nateshome.rootmanager.feature.bridge.hook.ChainHooker
import net.nateshome.rootmanager.feature.bridge.hook.HookReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.lang.reflect.Executable
import java.lang.reflect.Proxy

class ChainHookerTest {
	@get:Rule val tmp = TemporaryFolder()

	private class Stock(val result: Any?, val throws: Throwable? = null) {
		var calls = 0
	}

	/** A framework chain whose stock method answers [stock]. */
	private fun chain(stock: Stock): XposedInterface.Chain = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, m, _ ->
		when (m.name) {
			"proceed", "proceedWith" -> { stock.calls++; stock.throws?.let { throw it }; stock.result }
			"getArgs" -> emptyList<Any?>()
			else -> null
		}
	} as XposedInterface.Chain

	private fun rig(body: (XposedInterface.Chain) -> Any?): Pair<ChainHooker, HookReport> {
		val report = HookReport(tmp.newFolder())
		report.installed(HookStatus(HookIds.PERMISSION, HookState.ON, 1))
		return ChainHooker(HookIds.PERMISSION, "hasPermission", report, body) to report
	}

	private fun state(r: HookReport) = r.current().single().state

	@Test fun aWorkingHookAnswersAndStaysOn() {
		val (h, r) = rig { "mine" }
		assertEquals("mine", h.intercept(chain(Stock("stock"))))
		assertEquals(HookState.ON, state(r))
	}

	@Test fun whatTheStockMethodThrowsIsNotTheHooksFailure() {
		val denied = SecurityException("no permission")
		repeat(10) {
			val (h, r) = rig { it.proceed() }
			val e = runCatching { h.intercept(chain(Stock(null, denied))) }.exceptionOrNull()
			assertSame("the system sees its own exception", denied, e)
			assertEquals(HookState.ON, state(r))
		}
		// the same hooker, ten times over
		val (h, r) = rig { it.proceed() }
		repeat(10) { runCatching { h.intercept(chain(Stock(null, denied))) } }
		assertEquals(HookState.ON, state(r))
	}

	@Test fun aFailureInTheHookIsReportedAndPassedOnSoTheFrameworkRunsTheStockMethod() {
		val (h, r) = rig { error("bug") }
		val e = runCatching { h.intercept(chain(Stock("stock"))) }.exceptionOrNull()
		assertTrue(e is IllegalStateException)
		assertEquals(HookState.FAILING, state(r))
	}

	@Test fun aHookThatKeepsFailingIsSwitchedOffAndThenOnlyPassesThrough() {
		var ran = 0
		val (h, r) = rig { ran++; error("bug") }
		val stock = Stock("stock")
		repeat(ChainHooker.LIMIT) { runCatching { h.intercept(chain(stock)) } }
		assertEquals(HookState.DISABLED, state(r))
		assertEquals("stock answer, body not run any more", "stock", h.intercept(chain(stock)))
		assertEquals(ChainHooker.LIMIT, ran)
	}

	@Test fun aGoodCallInBetweenResetsTheCount() {
		var bad = true
		val (h, r) = rig { if (bad) error("bug") else "ok" }
		repeat(ChainHooker.LIMIT - 1) { runCatching { h.intercept(chain(Stock("s"))) } }
		bad = false
		assertEquals("ok", h.intercept(chain(Stock("s"))))
		assertEquals(HookState.ON, state(r))
		bad = true
		repeat(ChainHooker.LIMIT - 1) { runCatching { h.intercept(chain(Stock("s"))) } }
		assertEquals(HookState.FAILING, state(r))
	}
}
