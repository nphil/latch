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
 * Every style pins `LineHeightStyle` so dense rows (a module list, a log) align on their optical
 * baseline instead of drifting by a few pixels per row.
 */
private val Trim = LineHeightStyle(
	alignment = LineHeightStyle.Alignment.Center,
	trim = LineHeightStyle.Trim.None
)

private fun TextStyle.tuned() = copy(lineHeightStyle = Trim)

private val Default = Typography()

/**
 * The Calm Lucent scale: larger and lighter than stock M3. Page titles are 34 sp Medium, body is
 * 17 sp, numerals are Normal weight at 40 to 52 sp; no style is heavier than SemiBold.
 */
val AppTypography = Typography(
	displayLarge = Default.displayLarge.copy(fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Normal).tuned(),
	displayMedium = Default.displayMedium.copy(fontSize = 52.sp, lineHeight = 56.sp, fontWeight = FontWeight.Normal).tuned(),
	displaySmall = Default.displaySmall.copy(fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.Normal).tuned(),
	headlineLarge = Default.headlineLarge.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Medium).tuned(),
	headlineMedium = Default.headlineMedium.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium).tuned(),
	headlineSmall = Default.headlineSmall.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium).tuned(),
	titleLarge = Default.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium).tuned(),
	titleMedium = Default.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp).tuned(),
	titleSmall = Default.titleSmall.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp).tuned(),
	bodyLarge = Default.bodyLarge.copy(fontSize = 17.sp, lineHeight = 26.sp, letterSpacing = 0.sp).tuned(),
	bodyMedium = Default.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.sp).tuned(),
	bodySmall = Default.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp).tuned(),
	labelLarge = Default.labelLarge.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp).tuned(),
	labelMedium = Default.labelMedium.copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp).tuned(),
	labelSmall = Default.labelSmall.copy(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp).tuned()
)

/** Logs, IPs, ports and byte rates — anything that must not reflow while it ticks. */
val MonoTextStyle = TextStyle(
	fontFamily = FontFamily.Monospace,
	fontSize = 13.sp,
	lineHeight = 19.sp,
	lineHeightStyle = Trim
)

/** The Calm Lucent shape scale: 8, 12, 20, 28, 36. Cards and tiles use `large`/`extraLarge`; pills and buttons are circles. */
val AppShapes = Shapes(
	extraSmall = RoundedCornerShape(8.dp),
	small = RoundedCornerShape(12.dp),
	medium = RoundedCornerShape(20.dp),
	large = RoundedCornerShape(28.dp),
	extraLarge = RoundedCornerShape(36.dp)
)
