package net.nateshome.rootmanager.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Status colours live outside the Material scheme. Material You can recolour
 * the whole app from the wallpaper, but "allowed", "denied" and "needs a
 * reboot" must keep meaning the same thing on every device, so they only vary
 * with light or dark. Every status is also shown as a glyph, never by colour alone.
 */
@Immutable
data class StatusColors(
	/** Healthy, enabled, allowed. */
	val ok: Color,
	val onOk: Color,
	/** Denied, failed, removed. */
	val bad: Color,
	val onBad: Color,
	/** Needs attention: update ready, reboot needed, grant about to expire. */
	val warn: Color,
	val onWarn: Color,
	/** Caution banners: a pale amber container with dark text (light) or a deep amber one with pale text (dark). */
	val warnContainer: Color,
	val onWarnContainer: Color,
	/** Neutral facts: restricted, queued. */
	val info: Color,
	val onInfo: Color,
	/** Off, disabled, unknown. */
	val off: Color,
	val onOff: Color
) {
	companion object {
		val Light = StatusColors(
			ok = Color(0xFF116B3C), onOk = Color(0xFFCFF3DD),
			bad = Color(0xFFB3261E), onBad = Color(0xFFFFE1DD),
			warn = Color(0xFF8A5200), onWarn = Color(0xFFFFE0B2),
			warnContainer = Color(0xFFFFE8BF), onWarnContainer = Color(0xFF3D2500),
			info = Color(0xFF1E6091), onInfo = Color(0xFFD6EAFA),
			off = Color(0xFF5F5F6B), onOff = Color(0xFFE3E2EA)
		)

		val Dark = StatusColors(
			ok = Color(0xFF6FE0A2), onOk = Color(0xFF00391D),
			bad = Color(0xFFFF8A80), onBad = Color(0xFF4A0A06),
			warn = Color(0xFFFFC46B), onWarn = Color(0xFF3A2400),
			warnContainer = Color(0xFF4A3200), onWarnContainer = Color(0xFFFFE2B0),
			info = Color(0xFF7FC4F5), onInfo = Color(0xFF062A47),
			off = Color(0xFFAFAAB8), onOff = Color(0xFF2A2830)
		)
	}
}
