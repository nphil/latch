package net.nateshome.rootmanager.feature.bridge

import net.nateshome.rootmanager.feature.bridge.hook.HookReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HookStatusTest {
	@get:Rule val tmp = TemporaryFolder()

	@Test fun aLineSurvivesWritingAndReading() {
		val s = HookStatus(HookIds.KILL, HookState.MISSING, 0, "method killLocked | not found\nline two")
		val back = HookStatus.parse(s.render())!!
		assertEquals(s.id, back.id)
		assertEquals(HookState.MISSING, back.state)
		assertEquals("method killLocked / not found line two", back.detail)
	}

	@Test fun badLinesAreSkipped() {
		val text = "permission|on|2|\nnonsense\nserial|exploded|1|x\n|on|1|\npicker|missing|0|class X\n"
		assertEquals(listOf("permission", "picker"), HookStatus.parseAll(text).map { it.id })
	}

	@Test fun onlyAHealthyHookHasNoProblem() {
		assertNull(HookStatus("a", HookState.ON, 1).problem)
		assertEquals("not supported on this firmware", HookStatus("a", HookState.MISSING).problem)
		assertTrue(HookStatus("a", HookState.FAILING, 1, "X: y").problem!!.contains("stock Android is used"))
		assertTrue(HookStatus("a", HookState.DISABLED, 1).problem!!.contains("stopped"))
		assertEquals("could not start (Boom)", HookStatus("a", HookState.ERROR, 0, "Boom").problem)
	}

	@Test fun theReportFileIsWhatTheAppParses() {
		val dir = tmp.newFolder("hwbridge")
		var now = 1_000L
		val report = HookReport(dir) { now }
		report.installed(HookStatus(HookIds.PERMISSION, HookState.ON, 2))
		report.installed(HookStatus(HookIds.PICKER, HookState.MISSING, 0, "class UsbProfileGroupSettingsManager"))
		val read = { HookStatus.parseAll(File(dir, "hooks").readText()) }
		assertEquals(listOf(HookState.ON, HookState.MISSING), read().map { it.state })

		report.failed("permission/hasPermission", IllegalStateException("boom"), off = false)
		assertEquals(HookState.FAILING, read().first { it.id == HookIds.PERMISSION }.state)
		assertEquals("IllegalStateException: boom", read().first { it.id == HookIds.PERMISSION }.detail)

		report.recovered("permission/hasPermission")
		now += 6_000
		report.failed("serial/getSerial", RuntimeException("x"), off = false)
		assertEquals("a hook that is not installed is not shown as failing", HookState.ON, read().first { it.id == HookIds.PERMISSION }.state)

		report.failed("permission/checkPermission", RuntimeException("again"), off = true)
		assertEquals("switching off is written at once", HookState.DISABLED, read().first { it.id == HookIds.PERMISSION }.state)
		assertEquals("a missing hook stays missing", HookState.MISSING, read().first { it.id == HookIds.PICKER }.state)
	}

	@Test fun aFailureStormWritesTheFileOnceEveryFewSeconds() {
		val dir = tmp.newFolder("hwbridge")
		var now = 1_000L
		val report = HookReport(dir) { now }
		report.installed(HookStatus(HookIds.PERMISSION, HookState.ON, 1))
		report.failed("permission/hasPermission", RuntimeException("1"), off = false)
		val first = File(dir, "hooks").readText()
		now += 100
		report.failed("permission/hasPermission", RuntimeException("2"), off = false)
		assertEquals(first, File(dir, "hooks").readText())
		now += 6_000
		report.recovered("permission/hasPermission")
		assertEquals(HookState.ON, HookStatus.parseAll(File(dir, "hooks").readText()).single().state)
	}
}
