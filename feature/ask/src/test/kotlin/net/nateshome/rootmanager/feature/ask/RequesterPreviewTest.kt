package net.nateshome.rootmanager.feature.ask

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RequesterPreviewTest {
	@Test fun nothingKnownShowsNothing() {
		assertNull(RequesterPreview.clean(null))
		assertNull(RequesterPreview.clean(""))
		assertNull(RequesterPreview.clean("   \n\u0000 "))
	}

	@Test fun secretsAreMaskedLikeTheSuHistory() {
		assertEquals("sh -c su --password ***", RequesterPreview.clean("sh -c su --password hunter2"))
		assertEquals("env TOKEN=*** su", RequesterPreview.clean("env TOKEN=abc su"))
		assertEquals("curl Bearer ***", RequesterPreview.clean("curl Bearer abc"))
	}

	@Test fun controlCharactersAndBidiTricksBecomeSpaces() {
		assertEquals("adb shell su", RequesterPreview.clean("adb\u0000shell\r\nsu"))
		assertEquals("a b", RequesterPreview.clean("a\u202Eb"))
	}

	@Test fun longTextIsCutToSixtyCharactersWithAnEllipsis() {
		val out = RequesterPreview.clean("x".repeat(500))!!
		assertEquals(60, out.length)
		assertEquals("x".repeat(59) + "\u2026", out)
		assertEquals("y".repeat(60), RequesterPreview.clean("y".repeat(60)))
	}

	@Test fun aCutThroughAMultiByteCharacterLeavesNoReplacementMark() {
		assertEquals("sh -c", RequesterPreview.clean("sh -c \uFFFD"))
	}
}
