package net.nateshome.rootmanager.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import net.nateshome.rootmanager.core.Brand
import net.nateshome.rootmanager.ui.theme.AppPalettes
import net.nateshome.rootmanager.ui.theme.StatusColors
import net.nateshome.rootmanager.ui.theme.brandPalette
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
}
