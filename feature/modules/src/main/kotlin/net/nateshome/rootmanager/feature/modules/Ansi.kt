package net.nateshome.rootmanager.feature.modules

/*
 * ANSI handling for the module console. The idea follows Magisk's terminal package
 * (app/apk/.../terminal, GPL-3.0, Copyright John Wu): colours and bold survive, every other
 * escape sequence is dropped so it can never garble the screen. Lines arrive one at a time, so
 * this keeps only the text style between lines, not a screen grid.
 */

/** Colour code: [NONE], a palette index 0..255, or [rgb] for a true colour. */
object AnsiColorCode {
	const val NONE = -1
	private const val RGB_FLAG = 0x0100_0000

	fun rgb(r: Int, g: Int, b: Int): Int = RGB_FLAG or ((r and 255) shl 16) or ((g and 255) shl 8) or (b and 255)

	/** ARGB for [code], or null for [NONE]. [dark] picks the palette that reads on a dark surface. */
	fun argb(code: Int, dark: Boolean): Int? = when {
		code == NONE -> null
		code and RGB_FLAG != 0 -> 0xFF000000.toInt() or (code and 0xFFFFFF)
		code < 16 -> (if (dark) DARK else LIGHT)[code]
		code < 232 -> {
			val i = code - 16
			fun level(v: Int) = if (v == 0) 0 else 55 + v * 40
			0xFF000000.toInt() or (level(i / 36) shl 16) or (level(i / 6 % 6) shl 8) or level(i % 6)
		}
		else -> {
			val v = 8 + (code - 232) * 10
			0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
		}
	}

	private val LIGHT = intArrayOf(
		0xFF1B1B1B.toInt(), 0xFFB3261E.toInt(), 0xFF1B7F3B.toInt(), 0xFF8A6D00.toInt(),
		0xFF1F5FBF.toInt(), 0xFF8E3FA8.toInt(), 0xFF0B7A83.toInt(), 0xFF6E6E6E.toInt(),
		0xFF4A4A4A.toInt(), 0xFFD0372D.toInt(), 0xFF2A9D4F.toInt(), 0xFFA88100.toInt(),
		0xFF3B7AE0.toInt(), 0xFFA855C7.toInt(), 0xFF1496A1.toInt(), 0xFF8C8C8C.toInt(),
	)
	private val DARK = intArrayOf(
		0xFF6B6B6B.toInt(), 0xFFFF6B60.toInt(), 0xFF6FD68B.toInt(), 0xFFF2CB4A.toInt(),
		0xFF7AA7FF.toInt(), 0xFFD79BF0.toInt(), 0xFF62D2DB.toInt(), 0xFFD8D8D8.toInt(),
		0xFF8E8E8E.toInt(), 0xFFFF8A80.toInt(), 0xFF8FE8A6.toInt(), 0xFFFFE07A.toInt(),
		0xFF9DBEFF.toInt(), 0xFFE6B8F7.toInt(), 0xFF8AE3EA.toInt(), 0xFFFFFFFF.toInt(),
	)
}

/** One style run over [start, end) of [AnsiLine.text]. */
data class AnsiSpan(
	val start: Int,
	val end: Int,
	val fg: Int = AnsiColorCode.NONE,
	val bg: Int = AnsiColorCode.NONE,
	val bold: Boolean = false,
	val underline: Boolean = false,
)

/** One console line with escapes removed. [error] marks a line the shell wrote to stderr. */
data class AnsiLine(val text: String, val spans: List<AnsiSpan> = emptyList(), val error: Boolean = false)

/** Turns raw output lines into [AnsiLine]s, carrying colour state from one line to the next. */
class AnsiDecoder {
	private var fg = AnsiColorCode.NONE
	private var bg = AnsiColorCode.NONE
	private var bold = false
	private var underline = false

	fun decode(raw: String, error: Boolean = false): AnsiLine {
		val out = StringBuilder(raw.length)
		val spans = ArrayList<AnsiSpan>()
		var spanStart = 0
		var overwrite = false

		fun styled() = fg != AnsiColorCode.NONE || bg != AnsiColorCode.NONE || bold || underline
		fun closeSpan() {
			if (out.length > spanStart && styled()) spans += AnsiSpan(spanStart, out.length, fg, bg, bold, underline)
			spanStart = out.length
		}

		var i = 0
		while (i < raw.length) {
			val c = raw[i]
			when {
				c == '\r' -> { overwrite = true; i++ }
				c == '\u001B' -> i = skipEscape(raw, i, ::closeSpan)
				c == '\u009B' -> i = skipCsi(raw, i + 1, ::closeSpan)
				c == '\t' -> { if (overwrite) { out.clear(); spans.clear(); spanStart = 0; overwrite = false }; out.append("    "); i++ }
				c < ' ' || c == '\u007F' -> i++
				else -> {
					// A carriage return not followed by a newline redraws the line (progress bars).
					if (overwrite) { out.clear(); spans.clear(); spanStart = 0; overwrite = false }
					out.append(c); i++
				}
			}
		}
		closeSpan()
		return AnsiLine(out.toString(), spans, error)
	}

	private fun skipEscape(s: String, at: Int, closeSpan: () -> Unit): Int {
		val n = at + 1
		if (n >= s.length) return n
		return when (s[n]) {
			'[' -> skipCsi(s, n + 1, closeSpan)
			']' -> { // OSC: ends at BEL or ESC \
				var j = n + 1
				while (j < s.length && s[j] != '\u0007' && !(s[j] == '\u001B' && j + 1 < s.length && s[j + 1] == '\\')) j++
				if (j < s.length && s[j] == '\u001B') j + 2 else j + 1
			}
			'(', ')', '*', '+', '#' -> n + 2
			else -> n + 1
		}
	}

	/** [from] is the first parameter byte. Applies SGR (`m`), ignores every other command. */
	private fun skipCsi(s: String, from: Int, closeSpan: () -> Unit): Int {
		var j = from
		while (j < s.length && s[j] !in '@'..'~') j++
		if (j >= s.length) return j
		if (s[j] == 'm') {
			closeSpan()
			applySgr(s.substring(from, j))
		}
		return j + 1
	}

	private fun applySgr(params: String) {
		val p = if (params.isEmpty()) listOf(0) else params.split(';', ':').map { it.toIntOrNull() ?: 0 }
		var i = 0
		while (i < p.size) {
			when (val v = p[i]) {
				0 -> { fg = AnsiColorCode.NONE; bg = AnsiColorCode.NONE; bold = false; underline = false }
				1 -> bold = true
				22 -> bold = false
				4 -> underline = true
				24 -> underline = false
				in 30..37 -> fg = v - 30
				39 -> fg = AnsiColorCode.NONE
				in 40..47 -> bg = v - 40
				49 -> bg = AnsiColorCode.NONE
				in 90..97 -> fg = v - 90 + 8
				in 100..107 -> bg = v - 100 + 8
				38, 48 -> {
					val color = when (p.getOrNull(i + 1)) {
						5 -> p.getOrNull(i + 2)?.also { i += 2 }?.coerceIn(0, 255)
						2 -> if (i + 4 < p.size) AnsiColorCode.rgb(p[i + 2], p[i + 3], p[i + 4]).also { i += 4 } else null
						else -> null
					}
					if (color != null) { if (v == 38) fg = color else bg = color }
				}
			}
			i++
		}
	}
}
