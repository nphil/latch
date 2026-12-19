package net.nateshome.rootmanager.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The icon set: 24x24 line glyphs, 2 wide, round caps. Built from circles, bars
 * and chevrons only, so the family stays quiet. Tint at the call site. One glyph per concept: never
 * borrow another concept's glyph (Xposed, Engines, HideRoot, Apps, Sources, Updates, Refresh, AddApp,
 * Diagnostics, Usb each have their own).
 */
object AppIcons {
	private fun glyph(name: String, vararg paths: String): ImageVector =
		ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
			for (p in paths) {
				addPath(
					pathData = addPathNodes(p),
					stroke = SolidColor(Color.Black),
					strokeLineWidth = 2f,
					strokeLineCap = StrokeCap.Round,
					strokeLineJoin = StrokeJoin.Round
				)
			}
		}.build()

	private const val CIRCLE = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0 -18Z"

	val Home by lazy { glyph("Home", "M4 11L12 4L20 11V19a1 1 0 0 1 -1 1H5a1 1 0 0 1 -1 -1Z", "M10 20v-5h4v5") }
	val Modules by lazy { glyph("Modules", "M5 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1H5a1 1 0 0 1 -1 -1V5a1 1 0 0 1 1 -1Z", "M15 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1V5a1 1 0 0 1 1 -1Z", "M5 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1H5a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1Z", "M15 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1Z") }
	val Root by lazy { glyph("Root", "M5 7l5 5l-5 5", "M12 18h7") }
	/** Xposed (Vector): two linked rings. Means Xposed and nothing else. */
	val Xposed by lazy { glyph("Xposed", "M9 7a5 5 0 1 0 0 10a5 5 0 1 0 0 -10Z", "M15 7a5 5 0 1 0 0 10a5 5 0 1 0 0 -10Z") }
	@Deprecated("Hooks meant five things. Use Xposed, Engines, HideRoot or Apps by concept.", ReplaceWith("AppIcons.Xposed"))
	val Hooks: ImageVector get() = Xposed
	/** An engine (Magisk, Vector): a chip with pins. */
	val Engines by lazy { glyph("Engines", "M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2H8a2 2 0 0 1 -2 -2V8a2 2 0 0 1 2 -2Z", "M10 3v3", "M14 3v3", "M10 18v3", "M14 18v3", "M3 10h3", "M3 14h3", "M18 10h3", "M18 14h3") }
	/** Hide root: a crossed-out eye. */
	val HideRoot by lazy { glyph("HideRoot", "M3 12s3.5 -6 9 -6s9 6 9 6s-3.5 6 -9 6s-9 -6 -9 -6Z", "M12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0 -5Z", "M4 4l16 16") }
	/** Apps (a module's scope, chosen apps): four dots. Modules keeps the four squares. */
	val Apps by lazy { glyph("Apps", "M7 4.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0 -5Z", "M17 4.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0 -5Z", "M7 14.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0 -5Z", "M17 14.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0 -5Z") }
	/** Sources (repositories): a database cylinder. */
	val Sources by lazy { glyph("Sources", "M5 6c0 -1.7 3.1 -3 7 -3s7 1.3 7 3s-3.1 3 -7 3s-7 -1.3 -7 -3Z", "M5 6v6c0 1.7 3.1 3 7 3s7 -1.3 7 -3V6", "M5 12v6c0 1.7 3.1 3 7 3s7 -1.3 7 -3v-6") }
	/** Updates: an up arrow in a circle. */
	val Updates by lazy { glyph("Updates", CIRCLE, "M12 16V8", "M8.5 11.5L12 8l3.5 3.5") }
	/** Add an app to Root: an app tile with a plus. A bare Plus stays for generic adds. */
	val AddApp by lazy { glyph("AddApp", "M5 4h14a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1H5a1 1 0 0 1 -1 -1V5a1 1 0 0 1 1 -1Z", "M12 8.5v7", "M8.5 12h7") }
	/** Diagnostics (setup checks, audit): a pulse line. */
	val Diagnostics by lazy { glyph("Diagnostics", "M3 12h4l3 -7l4 14l3 -7h4") }
	val Discover by lazy { glyph("Discover", "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0 -14Z", "M16 16l4.5 4.5") }
	val Settings by lazy { glyph("Settings", "M4 7h9", "M17 7h3", "M4 17h3", "M11 17h9", "M15 4v6", "M9 14v6") }
	val Computer by lazy { glyph("Computer", "M4 5h16a1 1 0 0 1 1 1v9a1 1 0 0 1 -1 1H4a1 1 0 0 1 -1 -1V6a1 1 0 0 1 1 -1Z", "M12 16v4", "M8 20h8") }
	val Check by lazy { glyph("Check", "M5 12.5l4.5 4.5L19 7") }
	val Close by lazy { glyph("Close", "M6 6l12 12", "M18 6L6 18") }
	val SelectAll by lazy { glyph("SelectAll", "M5 5h14v14H5Z", "M8.5 12.5l2.5 2.5l4.5 -5") }
	val Dash by lazy { glyph("Dash", "M6 12h12") }
	val Warning by lazy { glyph("Warning", "M12 4L21 19H3Z", "M12 10v4", "M12 16.8v0.2") }
	val Info by lazy { glyph("Info", CIRCLE, "M12 11v5", "M12 8v0.1") }
	val ChevronRight by lazy { glyph("ChevronRight", "M9 6l6 6l-6 6") }
	val ChevronDown by lazy { glyph("ChevronDown", "M6 9l6 6l6 -6") }
	val Back by lazy { glyph("Back", "M19 12H5", "M11 6l-6 6l6 6") }
	val Refresh by lazy { glyph("Refresh", "M20 12a8 8 0 1 1 -2.5 -5.8", "M20 4v5h-5") }
	val Power by lazy { glyph("Power", "M12 3v8", "M7 6.5a7.5 7.5 0 1 0 10 0") }
	val Clock by lazy { glyph("Clock", CIRCLE, "M12 7v5l3 2") }
	val Download by lazy { glyph("Download", "M12 4v11", "M7 11l5 5l5 -5", "M5 20h14") }
	val Trash by lazy { glyph("Trash", "M5 7h14", "M9 7V4h6v3", "M7 7l1 13h8l1 -13") }
	val Play by lazy { glyph("Play", "M8 5v14l11 -7Z") }
	val OpenOut by lazy { glyph("OpenOut", "M14 4h6v6", "M20 4l-9 9", "M18 14v5H5V6h5") }
	val More by lazy { glyph("More", "M12 6v0.01", "M12 12v0.01", "M12 18v0.01") }
	/** A USB plug: stem, arrow tip, and the circle, square and dot the symbol is known by. */
	val Usb by lazy { glyph("Usb", "M12 3.5v15", "M10 5.5l2 -2l2 2", "M12 18.5a2 2 0 1 0 0 4a2 2 0 1 0 0 -4Z", "M12 14l-4 -3v-2", "M8 6.2a1.4 1.4 0 1 0 0 2.8a1.4 1.4 0 1 0 0 -2.8Z", "M12 11l4 -2.5V7.4", "M14.8 5h2.4v2.4h-2.4Z") }
	val Plus by lazy { glyph("Plus", "M12 5v14", "M5 12h14") }
}
