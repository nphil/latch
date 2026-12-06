package net.nateshome.rootmanager.feature.discover

/** A run of inline text with one style. [link] is an address when the run is a link. */
data class MdSpan(
	val text: String,
	val bold: Boolean = false,
	val italic: Boolean = false,
	val code: Boolean = false,
	val link: String? = null
)

sealed interface MdBlock {
	data class Heading(val level: Int, val spans: List<MdSpan>) : MdBlock
	data class Paragraph(val spans: List<MdSpan>) : MdBlock
	data class Bullet(val depth: Int, val spans: List<MdSpan>) : MdBlock
	data class Numbered(val number: Int, val depth: Int, val spans: List<MdSpan>) : MdBlock
	data class Quote(val spans: List<MdSpan>) : MdBlock
	data class Code(val text: String) : MdBlock
	data object Rule : MdBlock
}

/**
 * A small Markdown reader for module descriptions, readmes and changelogs: headings, lists,
 * quotes, fenced code, rules, and inline bold, italic, code and links. Images become links.
 * Tables are shown as plain lines. Inline HTML is dropped.
 */
object Markdown {
	/** Longest text read; the rest is cut so a huge readme cannot freeze the page. */
	const val MAX_CHARS = 60_000

	private val fence = Regex("^\\s*(```|~~~)")
	private val heading = Regex("^\\s{0,3}(#{1,6})\\s+(.*?)\\s*#*\\s*$")
	private val bullet = Regex("^(\\s*)[-*+]\\s+(.*)$")
	private val numbered = Regex("^(\\s*)(\\d{1,4})[.)]\\s+(.*)$")
	private val rule = Regex("^\\s{0,3}([-*_])(\\s*\\1){2,}\\s*$")
	private val tag = Regex("</?[A-Za-z][^>]*>|<!--.*?-->")

	fun parse(source: String): List<MdBlock> {
		val lines = source.take(MAX_CHARS).replace("\r\n", "\n").replace('\r', '\n').split('\n')
		val out = ArrayList<MdBlock>()
		val para = StringBuilder()
		fun flush() {
			if (para.isNotBlank()) out += MdBlock.Paragraph(inline(para.toString().trim()))
			para.clear()
		}
		var i = 0
		while (i < lines.size) {
			val line = lines[i]
			when {
				fence.containsMatchIn(line) -> {
					flush()
					val code = StringBuilder()
					i++
					while (i < lines.size && !fence.containsMatchIn(lines[i])) {
						code.append(lines[i]).append('\n')
						i++
					}
					out += MdBlock.Code(code.toString().trimEnd('\n'))
				}
				line.isBlank() -> flush()
				rule.matches(line) -> {
					flush()
					out += MdBlock.Rule
				}
				heading.matches(line) -> {
					flush()
					val m = heading.matchEntire(line)!!
					out += MdBlock.Heading(m.groupValues[1].length, inline(m.groupValues[2]))
				}
				bullet.matches(line) -> {
					flush()
					val m = bullet.matchEntire(line)!!
					out += MdBlock.Bullet(m.groupValues[1].length / 2, inline(m.groupValues[2]))
				}
				numbered.matches(line) -> {
					flush()
					val m = numbered.matchEntire(line)!!
					out += MdBlock.Numbered(m.groupValues[2].toInt(), m.groupValues[1].length / 2, inline(m.groupValues[3]))
				}
				line.trimStart().startsWith(">") -> {
					flush()
					out += MdBlock.Quote(inline(line.trimStart().removePrefix(">").trim()))
				}
				line.trimStart().startsWith("|") -> {
					flush()
					// Table rows stay as they are; the separator row adds nothing.
					if (!line.matches(Regex("^[\\s|:-]+$"))) out += MdBlock.Code(line.trim())
				}
				else -> {
					if (para.isNotEmpty()) para.append(' ')
					para.append(line.trim())
				}
			}
			i++
		}
		flush()
		return out.filter { it !is MdBlock.Paragraph || it.spans.isNotEmpty() }
	}

	/** Inline styles of one line. */
	fun inline(raw: String): List<MdSpan> {
		val text = tag.replace(raw) { m -> if (m.value.startsWith("<http")) m.value else "" }
		val spans = ArrayList<MdSpan>()
		scan(text, MdSpan(""), spans)
		return merge(spans).filter { it.text.isNotEmpty() }
	}

	private fun scan(s: String, base: MdSpan, out: MutableList<MdSpan>) {
		val plain = StringBuilder()
		fun emit() {
			if (plain.isNotEmpty()) out += base.copy(text = plain.toString())
			plain.clear()
		}
		var i = 0
		while (i < s.length) {
			val c = s[i]
			when {
				c == '\\' && i + 1 < s.length && s[i + 1] in "\\`*_{}[]()#+-.!<>|" -> {
					plain.append(s[i + 1])
					i += 2
				}
				c == '`' -> {
					val end = s.indexOf('`', i + 1)
					if (end > i) {
						emit()
						out += base.copy(text = s.substring(i + 1, end), code = true)
						i = end + 1
					} else {
						plain.append(c)
						i++
					}
				}
				s.startsWith("**", i) || s.startsWith("__", i) -> {
					val mark = s.substring(i, i + 2)
					val end = s.indexOf(mark, i + 2)
					if (end > i + 2) {
						emit()
						scan(s.substring(i + 2, end), base.copy(bold = true), out)
						i = end + 2
					} else {
						plain.append(mark)
						i += 2
					}
				}
				(c == '*' || (c == '_' && wordBoundary(s, i))) -> {
					val end = s.indexOf(c, i + 1)
					if (end > i + 1 && s[i + 1] != ' ') {
						emit()
						scan(s.substring(i + 1, end), base.copy(italic = true), out)
						i = end + 1
					} else {
						plain.append(c)
						i++
					}
				}
				c == '!' && s.startsWith("![", i) || c == '[' -> {
					val start = if (c == '!') i + 1 else i
					val close = s.indexOf(']', start + 1)
					val open = if (close > 0 && close + 1 < s.length && s[close + 1] == '(') close + 1 else -1
					val end = if (open > 0) s.indexOf(')', open + 1) else -1
					if (end > 0) {
						emit()
						val label = s.substring(start + 1, close).ifBlank { if (c == '!') "image" else s.substring(open + 1, end) }
						val url = s.substring(open + 1, end).trim().substringBefore(' ')
						// A badge or screenshot inside a link: keep the label, use the link address.
						out += base.copy(text = label.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "").ifBlank { label }, link = url)
						i = end + 1
					} else {
						plain.append(c)
						i++
					}
				}
				c == '<' && s.startsWith("<http", i) -> {
					val end = s.indexOf('>', i)
					if (end > 0) {
						emit()
						val url = s.substring(i + 1, end)
						out += base.copy(text = url, link = url)
						i = end + 1
					} else {
						plain.append(c)
						i++
					}
				}
				s.startsWith("https://", i) && base.link == null -> {
					var end = i
					while (end < s.length && !s[end].isWhitespace() && s[end] != ')' && s[end] != '>') end++
					emit()
					val url = s.substring(i, end).trimEnd('.', ',', ';', ':')
					out += base.copy(text = url, link = url)
					i += url.length
				}
				else -> {
					plain.append(c)
					i++
				}
			}
		}
		emit()
	}

	private fun wordBoundary(s: String, i: Int): Boolean = i == 0 || !s[i - 1].isLetterOrDigit()

	private fun merge(spans: List<MdSpan>): List<MdSpan> {
		val out = ArrayList<MdSpan>()
		for (s in spans) {
			val last = out.lastOrNull()
			if (last != null && last.link == null && s.link == null && last.copy(text = "") == s.copy(text = "")) {
				out[out.size - 1] = last.copy(text = last.text + s.text)
			} else {
				out += s
			}
		}
		return out
	}
}

/** Where a readme or changelog address really points at text. */
object ReadmeUrl {
	private val repo = Regex("^https://github\\.com/([^/]+)/([^/#?]+)/?(?:[#?].*)?$")
	private val blob = Regex("^https://github\\.com/([^/]+)/([^/]+)/blob/(.+?)(?:[#?].*)?$")

	/** GitHub page addresses become raw file addresses; anything else is returned as is. */
	fun toRaw(url: String): String {
		blob.matchEntire(url)?.let { return "https://raw.githubusercontent.com/${it.groupValues[1]}/${it.groupValues[2]}/${it.groupValues[3]}" }
		repo.matchEntire(url)?.let { return "https://raw.githubusercontent.com/${it.groupValues[1]}/${it.groupValues[2]}/HEAD/README.md" }
		return url
	}

	/** A fetched text that is an HTML page rather than markdown. */
	fun looksLikeHtml(text: String): Boolean {
		val head = text.trimStart().take(200).lowercase()
		return head.startsWith("<!doctype html") || head.startsWith("<html")
	}
}
