package net.nateshome.rootmanager.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import net.nateshome.rootmanager.core.Brand
import net.nateshome.rootmanager.ui.theme.AppPalettes
import net.nateshome.rootmanager.ui.theme.StatusColors
import net.nateshome.rootmanager.ui.theme.SOFT_TINT
import net.nateshome.rootmanager.ui.theme.brandPalette
import net.nateshome.rootmanager.ui.theme.softInk
import net.nateshome.rootmanager.ui.theme.tonesFor
import net.nateshome.rootmanager.ui.theme.toDarkScheme
import net.nateshome.rootmanager.ui.theme.toLightScheme
import org.junit.Assert.assertTrue
import org.junit.Test

/** Body text must reach WCAG AA (4.5:1) in every fallback palette, light and dark. */
class ContrastTest {
	private fun ratio(a: Color, b: Color): Double {
		val l1 = a.luminance().toDouble()
		val l2 = b.luminance().toDouble()
		return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
	}

	private fun surfaces(s: ColorScheme) = mapOf(
		"background" to s.background, "surface" to s.surface, "surfaceVariant" to s.surfaceVariant,
		"containerLowest" to s.surfaceContainerLowest, "containerLow" to s.surfaceContainerLow,
		"container" to s.surfaceContainer, "containerHigh" to s.surfaceContainerHigh,
		"containerHighest" to s.surfaceContainerHighest
	)

	private fun pairs(s: ColorScheme, spec: net.nateshome.rootmanager.ui.theme.PaletteSpec, dark: Boolean): List<Triple<String, Color, Color>> {
		val out = mutableListOf<Triple<String, Color, Color>>()
		for ((n, bg) in surfaces(s)) {
			out += Triple("onSurface on $n", s.onSurface, bg)
			out += Triple("onSurfaceVariant on $n", s.onSurfaceVariant, bg)
			out += Triple("primary on $n", s.primary, bg)
		}
		out += Triple("onBackground on background", s.onBackground, s.background)
		out += Triple("onSurface on selected row", s.onSurface, lerp(s.surfaceContainer, s.primaryContainer, 0.6f))
		out += Triple("onSurfaceVariant on selected row", s.onSurfaceVariant, lerp(s.surfaceContainer, s.primaryContainer, 0.6f))
		out += Triple("onPrimary on primary", s.onPrimary, s.primary)
		out += Triple("onPrimaryContainer on primaryContainer", s.onPrimaryContainer, s.primaryContainer)
		out += Triple("onSecondaryContainer on secondaryContainer", s.onSecondaryContainer, s.secondaryContainer)
		out += Triple("onTertiaryContainer on tertiaryContainer", s.onTertiaryContainer, s.tertiaryContainer)
		out += Triple("onError on error", s.onError, s.error)
		out += Triple("onErrorContainer on errorContainer", s.onErrorContainer, s.errorContainer)
		out += Triple("inverseOnSurface on inverseSurface", s.inverseOnSurface, s.inverseSurface)
		return out
	}

	private fun statusPairs(c: StatusColors, scheme: ColorScheme): List<Triple<String, Color, Color>> {
		val out = mutableListOf<Triple<String, Color, Color>>()
		listOf("ok" to (c.onOk to c.ok), "bad" to (c.onBad to c.bad), "warn" to (c.onWarn to c.warn),
			"info" to (c.onInfo to c.info), "off" to (c.onOff to c.off)).forEach { (n, p) ->
			out += Triple("status $n pill text", p.first, p.second)
		}
		// Status colours also draw text straight on cards (Deny button, stale banner).
		out += Triple("status bad on container", c.bad, scheme.surfaceContainerLow)
		out += Triple("status bad on background", c.bad, scheme.background)
		out += Triple("caution banner text", c.onWarnContainer, c.warnContainer)
		out += Triple("onSurface on warn banner", scheme.onSurface, c.warn.copy(alpha = 0.16f).compositeOver(scheme.surfaceContainer))
		return out
	}

	@Test fun `body text reaches 4_5 to 1 in every palette and variant`() {
		val failures = mutableListOf<String>()
		var worst = 99.0
		var checked = 0
		for (p in AppPalettes + brandPalette(Color(Brand.seedColor))) {
			for (dark in listOf(false, true)) {
				val spec = if (dark) p.dark else p.light
				val scheme = if (dark) spec.toDarkScheme() else spec.toLightScheme()
				val status = if (dark) StatusColors.Dark else StatusColors.Light
				for ((name, fg, bg) in pairs(scheme, spec, dark) + statusPairs(status, scheme)) {
					val r = ratio(fg, bg)
					checked++
					worst = minOf(worst, r)
					if (r < 4.5) failures += "${p.id} ${if (dark) "dark" else "light"}: $name = ${"%.2f".format(r)}"
				}
			}
		}
		println("contrast: $checked pairs, worst ${"%.2f".format(worst)}")
		assertTrue("Below 4.5:1:\n" + failures.joinToString("\n"), failures.isEmpty())
	}

	/**
	 * The Calm Lucent look as drawn: tone tiers, tinted tiles and pills, the raised open row, the rail's wash.
	 * Text pairs need 4.5:1, glyph pairs 3:1, in every palette, light and dark.
	 */
	@Test fun `calm lucent pairs hold in every palette and variant`() {
		val failures = mutableListOf<String>()
		var checked = 0
		for (p in AppPalettes + brandPalette(Color(Brand.seedColor))) {
			for (dark in listOf(false, true)) {
				val spec = if (dark) p.dark else p.light
				val cs = if (dark) spec.toDarkScheme() else spec.toLightScheme()
				val st = if (dark) StatusColors.Dark else StatusColors.Light
				val t = tonesFor(cs)
				val where = "${p.id} ${if (dark) "dark" else "light"}"
				fun check(what: String, fg: Color, bg: Color, min: Double = 4.5) {
					checked++
					val r = ratio(fg.compositeOver(bg), bg)
					if (r < min) failures += "$where: $what = ${"%.2f".format(r)} < $min"
				}
				val inks = listOf("ok" to st.ok, "warn" to st.warn, "info" to st.info, "bad" to st.bad, "off" to st.off)
				val tiers = listOf("canvas" to cs.surface, "card" to t.card, "raised" to t.raised, "well" to t.well, "track" to t.track, "open row" to t.selected)
				for ((n, bg) in tiers) {
					check("onSurface on $n", cs.onSurface, bg)
					check("onSurfaceVariant on $n", cs.onSurfaceVariant, bg)
					check("primary glyph on $n", cs.primary, bg, 3.0)
					check("error glyph on $n", cs.error, bg, 3.0)
					for ((kn, ink) in inks) {
						check("$kn glyph on $n", ink, bg, 3.0)
						// A status pill: soft ink over the ink's own 18% tint.
						check("$kn pill text on $n", cs.softInk(ink), ink.copy(alpha = SOFT_TINT).compositeOver(bg))
					}
					// DangerTonal button and the hold button (tint, and the hold wash on top of it).
					val danger = cs.error.copy(alpha = SOFT_TINT).compositeOver(bg)
					check("danger button text on $n", cs.softInk(cs.error), danger)
					check("hold button text mid-hold on $n", cs.softInk(cs.error), cs.error.copy(alpha = 0.12f).compositeOver(danger))
					// Tinted icon tiles: container role at 60%.
					check("primary tile glyph on $n", cs.onPrimaryContainer, cs.primaryContainer.copy(alpha = 0.6f).compositeOver(bg))
					check("secondary tile glyph on $n", cs.onSecondaryContainer, cs.secondaryContainer.copy(alpha = 0.6f).compositeOver(bg))
					check("tertiary tile glyph on $n", cs.onTertiaryContainer, cs.tertiaryContainer.copy(alpha = 0.6f).compositeOver(bg))
					check("error tile glyph on $n", cs.onErrorContainer, cs.errorContainer.copy(alpha = 0.6f).compositeOver(bg))
				}
				check("neutral tile glyph", cs.onSurfaceVariant, cs.surfaceContainerHighest)
				check("header action glyph", cs.onSurfaceVariant, cs.surfaceContainerHigh, 3.0)
				// Home status pills: a faint container wash over the card.
				for ((n, c) in listOf("primary" to cs.primaryContainer, "tertiary" to cs.tertiaryContainer)) {
					val wash = c.copy(alpha = 0.4f).compositeOver(t.card)
					check("onSurface on $n pill wash", cs.onSurface, wash)
					check("onSurfaceVariant glyph on $n pill wash", cs.onSurfaceVariant, wash)
					for ((kn, ink) in inks) check("$kn tick on $n pill wash", ink, wash, 3.0)
				}
				// Open rail item and bottom-bar item: raised, plus the primaryContainer wash.
				check("rail glyph on open item", cs.onPrimaryContainer, cs.primaryContainer.copy(alpha = 0.55f).compositeOver(t.raised))
				check("open label on bar", cs.onSurface, t.card)
				// Open filter/tab segment and its badge.
				check("badge on open tab", cs.onPrimaryContainer, cs.primaryContainer)
				check("badge on rest tab", cs.onSurfaceVariant, t.well)
				// Info banner glyph (soft info on the card) and the warn glyph of the attention card.
				check("info banner glyph", cs.softInk(st.info), t.card, 3.0)
			}
		}
		println("calm lucent contrast: $checked pairs")
		assertTrue("Below threshold:\n" + failures.joinToString("\n"), failures.isEmpty())
	}
}
