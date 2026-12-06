package net.nateshome.rootmanager.feature.discover

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Glyphs this feature needs that the shared set lacks; same style (24 grid, 2 wide, round caps). */
internal object Glyphs {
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

	/** A stack of records: a repository. */
	val Repo by lazy {
		glyph(
			"Repo",
			"M5 6c0 -1.7 3.1 -3 7 -3s7 1.3 7 3s-3.1 3 -7 3s-7 -1.3 -7 -3Z",
			"M5 6v12c0 1.7 3.1 3 7 3s7 -1.3 7 -3V6",
			"M5 12c0 1.7 3.1 3 7 3s7 -1.3 7 -3"
		)
	}
	val Star by lazy { glyph("Star", "M12 4l2.5 5l5.5 0.8l-4 3.9l1 5.5L12 16.6L7 19.2l1 -5.5l-4 -3.9L9.5 9Z") }
	val Image by lazy { glyph("Image", "M4 5h16v14H4Z", "M4 16l5 -5l4 4l3 -3l4 4", "M9 9v0.01") }
	val Verified by lazy { glyph("Verified", "M12 3l7 3v5c0 5 -3 8 -7 10c-4 -2 -7 -5 -7 -10V6Z", "M9 12l2.2 2.2L15.5 10") }
	val Muted by lazy { glyph("Muted", "M6 16h12l-1.5 -2v-3a4.5 4.5 0 0 0 -9 0v3Z", "M10 19a2 2 0 0 0 4 0", "M4 4l16 16") }
	val Sort by lazy { glyph("Sort", "M4 7h16", "M4 12h11", "M4 17h6") }
	val Link by lazy { glyph("Link", "M10 14a4 4 0 0 0 5.7 0l3 -3a4 4 0 0 0 -5.7 -5.7l-1 1", "M14 10a4 4 0 0 0 -5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1 -1") }
	val Queue by lazy { glyph("Queue", "M4 6h12", "M4 11h12", "M4 16h7", "M17 14v6", "M14 17h6") }
}
