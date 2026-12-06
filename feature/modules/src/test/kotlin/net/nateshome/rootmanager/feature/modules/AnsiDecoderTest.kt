package net.nateshome.rootmanager.feature.modules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnsiDecoderTest {
	@Test fun plainTextPassesThrough() {
		val l = AnsiDecoder().decode("- Installing")
		assertEquals("- Installing", l.text)
		assertTrue(l.spans.isEmpty())
	}

	@Test fun colourAndResetBecomeSpans() {
		val l = AnsiDecoder().decode("a\u001B[1;31mred\u001B[0mb")
		assertEquals("aredb", l.text)
		assertEquals(listOf(AnsiSpan(1, 4, fg = 1, bold = true)), l.spans)
	}

	@Test fun styleCarriesToNextLine() {
		val d = AnsiDecoder()
		d.decode("\u001B[32mone")
		val l = d.decode("two")
		assertEquals(listOf(AnsiSpan(0, 3, fg = 2)), l.spans)
	}

	@Test fun otherEscapesAreDropped() {
		val l = AnsiDecoder().decode("\u001B[2K\u001B[1Ahello\u001B]0;title\u0007 world\u001B(B\u0007")
		assertEquals("hello world", l.text)
	}

	@Test fun brightAnd256AndTrueColour() {
		val l = AnsiDecoder().decode("\u001B[92ma\u001B[38;5;196mb\u001B[38;2;1;2;3mc")
		assertEquals(10, l.spans[0].fg)
		assertEquals(196, l.spans[1].fg)
		assertEquals(AnsiColorCode.rgb(1, 2, 3), l.spans[2].fg)
	}

	@Test fun carriageReturnRedrawsLineButTrailingOneIsIgnored() {
		val d = AnsiDecoder()
		assertEquals("100%", d.decode("10%\r50%\r100%").text)
		assertEquals("done", d.decode("done\r").text)
	}

	@Test fun incompleteEscapeAtEndDoesNotCrash() {
		assertEquals("x", AnsiDecoder().decode("x\u001B[31").text)
		assertEquals("x", AnsiDecoder().decode("x\u001B").text)
	}
}
