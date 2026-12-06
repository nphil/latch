package net.nateshome.rootmanager.feature.ask

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter

/** What only the package manager knows about an asking app: its icon and how to open it. */
internal class AppLauncher(private val pm: PackageManager) {
	/** Launcher icon of the first package that has one. */
	fun icon(app: AppIdentity): Painter? =
		app.packages.firstNotNullOfOrNull { pkg ->
			try {
				pm.getApplicationIcon(pkg)
			} catch (_: PackageManager.NameNotFoundException) {
				null
			}
		}?.toPainter()

	/** Intent that opens the app (first package with a launcher activity), or null when it has none. */
	fun launchIntent(app: AppIdentity): Intent? =
		if (app.isAdbShell) null else app.packages.firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }
}

private const val ICON_PX = 192

/** Draws any drawable (adaptive icons included) once into a bitmap the window can show. */
internal fun Drawable.toPainter(sizePx: Int = ICON_PX): Painter {
	val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
	setBounds(0, 0, sizePx, sizePx)
	draw(Canvas(bitmap))
	return BitmapPainter(bitmap.asImageBitmap())
}
