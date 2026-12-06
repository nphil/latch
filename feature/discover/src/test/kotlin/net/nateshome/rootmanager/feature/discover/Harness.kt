package net.nateshome.rootmanager.feature.discover

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Rule

/** Devices of the screenshot matrix (dp), density fixed at 2x. */
object Devices {
	const val PHONE = "w412dp-h915dp-xhdpi"
	const val TABLET_LANDSCAPE = "w1358dp-h906dp-xhdpi"
	const val TABLET_PORTRAIT = "w906dp-h1358dp-xhdpi"
}

/** One composition, themed, captured to `src/test/snapshots/<group>/<device>-<name>-<mode>.png`. No network: Coil is in inspection mode. */
abstract class ScreenshotTest(private val device: String) {
	@get:Rule val compose = createComposeRule()

	protected fun shoot(group: String, name: String, dark: Boolean, fontScale: Float = 1f, content: @Composable () -> Unit) {
		compose.setContent {
			val d = LocalDensity.current
			CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale), LocalInspectionMode provides true) {
				AppTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
					// The app shell supplies the surface in production.
					Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
				}
			}
		}
		val suffix = (if (dark) "dark" else "light") + (if (fontScale > 1f) "-${(fontScale * 100).toInt()}" else "")
		compose.onRoot().captureRoboImage("src/test/snapshots/$group/$device-$name-$suffix.png")
	}
}
