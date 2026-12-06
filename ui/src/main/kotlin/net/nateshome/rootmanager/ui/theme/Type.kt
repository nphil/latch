package net.nateshome.rootmanager.ui.theme

import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Material 3's default type scale, with two deliberate departures for a tablet:
 *
 *  - Display and headline sizes are dialled back. At tablet viewing distance the
 *    stock 57sp display style is billboard-scale and pushes real content below
 *    the fold; 45/36 reads as "large" without eating the pane.
 *  - Every style pins `LineHeightStyle` to trim the first/last line's extra
 *    leading, so dense rows (a container list, a log) align on their optical
 *    baseline instead of drifting by a few pixels per row.
 */
private val Trim = LineHeightStyle(
	alignment = LineHeightStyle.Alignment.Center,
	trim = LineHeightStyle.Trim.None
)

private fun TextStyle.tuned() = copy(lineHeightStyle = Trim)

private val Default = Typography()

val AppTypography = Typography(
	displayLarge = Default.displayLarge.copy(fontSize = 45.sp, lineHeight = 52.sp).tuned(),
	displayMedium = Default.displayMedium.copy(fontSize = 36.sp, lineHeight = 44.sp).tuned(),
	displaySmall = Default.displaySmall.copy(fontSize = 32.sp, lineHeight = 40.sp).tuned(),
	headlineLarge = Default.headlineLarge.copy(fontWeight = FontWeight.SemiBold).tuned(),
	headlineMedium = Default.headlineMedium.copy(fontWeight = FontWeight.SemiBold).tuned(),
	headlineSmall = Default.headlineSmall.copy(fontWeight = FontWeight.SemiBold).tuned(),
	titleLarge = Default.titleLarge.copy(fontWeight = FontWeight.SemiBold).tuned(),
	titleMedium = Default.titleMedium.tuned(),
	titleSmall = Default.titleSmall.tuned(),
	bodyLarge = Default.bodyLarge.tuned(),
	bodyMedium = Default.bodyMedium.tuned(),
	bodySmall = Default.bodySmall.tuned(),
	labelLarge = Default.labelLarge.tuned(),
	labelMedium = Default.labelMedium.tuned(),
	labelSmall = Default.labelSmall.tuned()
)

/** Logs, IPs, ports and byte rates — anything that must not reflow while it ticks. */
val MonoTextStyle = TextStyle(
	fontFamily = FontFamily.Monospace,
	fontSize = 13.sp,
	lineHeight = 19.sp,
	lineHeightStyle = Trim
)

/**
 * Slightly rounder than stock M3. The dashboard is mostly cards on cards, and
 * the extra radius separates a card from its container without needing a border.
 */
val AppShapes = Shapes(
	extraSmall = RoundedCornerShape(6.dp),
	small = RoundedCornerShape(10.dp),
	medium = RoundedCornerShape(16.dp),
	large = RoundedCornerShape(22.dp),
	extraLarge = RoundedCornerShape(30.dp)
)
