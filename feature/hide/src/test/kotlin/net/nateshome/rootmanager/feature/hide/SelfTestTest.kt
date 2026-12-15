package net.nateshome.rootmanager.feature.hide

import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.ui.components.StatusKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfTestTest {
	private val app = AppInfo("com.example.bank", "Bank", 10400)
	private val unlocked = mapOf("ro.boot.verifiedbootstate" to "orange", "ro.boot.flash.locked" to "0")

	private fun input(
		denyListed: Boolean = false, enforced: Boolean = true, zygisk: Boolean = true, hmaInstalled: Boolean = true,
		rule: HmaRule? = HmaRule.NONE, hidden: Set<String> = emptySet(), roots: Set<String> = setOf("com.topjohnwu.magisk", "com.termux"),
		pif: Boolean = false, props: Map<String, String> = unlocked
	) = SelfTestInput(app, true, denyListed, enforced, zygisk, hmaInstalled, rule, hidden, roots, pif, props)

	private fun kinds(i: SelfTestInput) = SelfTest.evaluate(i).associate { it.title to it.kind }

	@Test fun `an unprotected app can see everything`() {
		val k = kinds(input())
		assertEquals(StatusKind.Bad, k["Magisk traces"]); assertEquals(StatusKind.Bad, k["App list"]); assertEquals(StatusKind.Bad, k["Root apps"])
		assertEquals(StatusKind.Bad, k["su command"]); assertEquals(StatusKind.Warn, k["Zygisk"]); assertEquals(StatusKind.Warn, k["Bootloader"])
		assertEquals(6, SelfTest.problems(SelfTest.evaluate(input())))
	}

	@Test fun `a hidden app sees nothing but the bootloader`() {
		val i = input(denyListed = true, rule = HmaRule.HIDDEN, hidden = setOf("com.topjohnwu.magisk", "com.termux"))
		val k = kinds(i)
		assertEquals(StatusKind.Ok, k["Magisk traces"]); assertEquals(StatusKind.Ok, k["App list"]); assertEquals(StatusKind.Ok, k["Root apps"])
		assertEquals(StatusKind.Ok, k["su command"]); assertEquals(StatusKind.Ok, k["Zygisk"])
		assertEquals(1, SelfTest.problems(SelfTest.evaluate(i)))
	}

	@Test fun `being on the DenyList does nothing while Enforce is off`() {
		val i = input(denyListed = true, enforced = false)
		val k = kinds(i)
		assertEquals(StatusKind.Warn, k["Magisk traces"]); assertEquals(StatusKind.Bad, k["su command"]); assertEquals(StatusKind.Warn, k["Zygisk"])
	}

	@Test fun `root apps the rule does not cover are named`() {
		val f = SelfTest.evaluate(input(rule = HmaRule.HIDDEN, hidden = setOf("com.termux"))).first { it.title == "Root apps" }
		assertEquals(StatusKind.Bad, f.kind)
		assertEquals("Visible: com.topjohnwu.magisk", f.detail)
	}

	@Test fun `no HMA-OSS, an unreadable config and a custom rule are told apart`() {
		assertEquals(StatusKind.Bad, kinds(input(hmaInstalled = false, rule = null))["App list"])
		assertEquals(StatusKind.Warn, kinds(input(rule = null))["App list"])
		assertEquals(StatusKind.Info, kinds(input(rule = HmaRule.CUSTOM))["App list"])
		assertEquals(StatusKind.Info, kinds(input(rule = HmaRule.CUSTOM))["Root apps"])
	}

	@Test fun `the bootloader reading is honest about spoofing`() {
		val locked = mapOf("ro.boot.verifiedbootstate" to "green", "ro.boot.flash.locked" to "1")
		assertEquals(StatusKind.Ok, kinds(input(props = locked))["Bootloader"])
		val spoofed = SelfTest.evaluate(input(props = locked, pif = true)).first { it.title == "Bootloader" }
		assertEquals(StatusKind.Info, spoofed.kind)
		assertTrue(spoofed.detail.contains("proves nothing"))
		assertTrue(SelfTest.evaluate(input()).first { it.title == "Bootloader" }.detail.contains("basic verdict at best"))
		assertEquals(StatusKind.Info, kinds(input(props = emptyMap()))["Bootloader"])
	}

	@Test fun `detectors are linked, not bundled`() {
		assertEquals(3, Detectors.size)
		assertTrue(Detectors.all { it.url.startsWith("https://") })
	}
}
