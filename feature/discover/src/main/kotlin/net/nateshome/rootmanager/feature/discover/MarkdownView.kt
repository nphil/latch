package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.theme.tones

/** Draws parsed Markdown. Links call [onLink]; the app decides what opens. */
@Composable
internal fun MarkdownView(blocks: List<MdBlock>, onLink: (String) -> Unit, modifier: Modifier = Modifier) {
	val colors = MaterialTheme.colorScheme
	val type = MaterialTheme.typography
	val tones = MaterialTheme.tones
	val linkStyle = TextLinkStyles(SpanStyle(color = colors.primary, fontWeight = FontWeight.SemiBold))
	val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, background = tones.well)

	fun text(spans: List<MdSpan>): AnnotatedString = buildAnnotatedString {
		for (s in spans) {
			val style = SpanStyle(
				fontWeight = if (s.bold) FontWeight.Bold else null,
				fontStyle = if (s.italic) FontStyle.Italic else null
			)
			val run: () -> Unit = {
				val at = length
				append(s.text)
				if (s.code) addStyle(codeStyle, at, length)
			}
			if (s.link != null) {
				withLink(LinkAnnotation.Clickable(s.link, linkStyle) { onLink(s.link) }) { withStyle(style) { run() } }
			} else {
				withStyle(style) { run() }
			}
		}
	}

	val shown = remember(blocks) { blocks.take(MAX_BLOCKS) }
	Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
		for (b in shown) {
			when (b) {
				is MdBlock.Heading -> Text(
					text(b.spans),
					style = when (b.level) {
						1 -> type.titleLarge
						2 -> type.titleMedium
						else -> type.titleSmall
					},
					color = colors.onSurface
				)
				is MdBlock.Paragraph -> Text(text(b.spans), style = type.bodyMedium, color = colors.onSurface)
				is MdBlock.Bullet -> Row(Modifier.padding(start = Space.S4 * b.depth), horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
					Text("•", style = type.bodyMedium, color = colors.onSurfaceVariant)
					Text(text(b.spans), Modifier.weight(1f), style = type.bodyMedium, color = colors.onSurface)
				}
				is MdBlock.Numbered -> Row(Modifier.padding(start = Space.S4 * b.depth), horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
					Text("${b.number}.", style = type.bodyMedium, color = colors.onSurfaceVariant)
					Text(text(b.spans), Modifier.weight(1f), style = type.bodyMedium, color = colors.onSurface)
				}
				is MdBlock.Quote -> Text(
					text(b.spans),
					Modifier.fillMaxWidth().background(tones.well, MaterialTheme.shapes.medium).padding(Space.S3),
					style = type.bodyMedium, color = colors.onSurfaceVariant
				)
				is MdBlock.Code -> Text(
					b.text,
					Modifier.fillMaxWidth().background(tones.well, MaterialTheme.shapes.medium)
						.horizontalScroll(rememberScrollState()).padding(Space.S3),
					style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = type.bodySmall.fontSize, lineHeight = type.bodySmall.lineHeight),
					color = colors.onSurface
				)
				MdBlock.Rule -> Spacer(Modifier.height(Space.S2))
			}
		}
		if (blocks.size > MAX_BLOCKS) {
			Text("…", style = type.bodyMedium, color = colors.onSurfaceVariant)
		}
	}
}

private const val MAX_BLOCKS = 300
