package net.nateshome.rootmanager.feature.engines

import net.nateshome.rootmanager.core.registry.VersionRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TestedRangeTest {
	private val range = VersionRange("31.1", "31.1")
	private val wide = VersionRange("2.0", "2.4")

	@Test fun `inside, newer and older`() {
		assertEquals(TestedState.WITHIN, TestedRange.of("31.1", range))
		assertEquals(TestedState.NEWER, TestedRange.of("31.2", range))
		assertEquals(TestedState.OLDER, TestedRange.of("30.7", range))
		assertEquals(TestedState.WITHIN, TestedRange.of("2.4", wide))
		assertEquals(TestedState.NEWER, TestedRange.of("2.4.1", wide))
		assertEquals(TestedState.UNKNOWN, TestedRange.of("", range))
	}

	@Test fun `versions compare as numbers`() {
		assertEquals(TestedState.NEWER, TestedRange.of("31.10", range))
		assertEquals(TestedState.OLDER, TestedRange.of("9.0", range))
		assertEquals(TestedState.WITHIN, TestedRange.of("v31.1", range))
	}

	@Test fun `warning only outside the range and names the range`() {
		assertNull(TestedRange.warning("Magisk", "31.1", range))
		assertNull(TestedRange.warning("Magisk", "", range))
		val newer = TestedRange.warning("Magisk", "31.2", range)!!
		assertTrue("31.2" in newer && "31.1" in newer && "newer" in newer)
		assertTrue("older" in TestedRange.warning("Magisk", "30.0", range)!!)
		assertTrue("2.0 to 2.4" in TestedRange.warning("Vector", "3.0", wide)!!)
	}

	@Test fun `an update is offered only for a strictly newer release`() {
		assertTrue(TestedRange.isNewer("31.2", "31.1"))
		assertFalse(TestedRange.isNewer("31.1", "31.1"))
		assertFalse(TestedRange.isNewer("31.0", "31.1"))
		assertFalse(TestedRange.isNewer("31.2", ""))
	}

	@Test fun `age and size words`() {
		assertEquals("just now", ageText(1_000_000, 1_000_000 - 30_000))
		assertEquals("5 min ago", ageText(1_000_000_000, 1_000_000_000 - 5 * 60_000))
		assertEquals("2 d ago", ageText(1_000_000_000, 1_000_000_000 - 49L * 3_600_000))
		assertEquals("just now", ageText(10, 99))
		assertEquals("11.4 MB", sizeText(12_000_000))
		assertEquals("", sizeText(-1))
	}
}
