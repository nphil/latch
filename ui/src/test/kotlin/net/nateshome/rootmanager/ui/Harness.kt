package net.nateshome.rootmanager.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import net.nateshome.rootmanager.ui.shell.AdaptiveShell
import net.nateshome.rootmanager.ui.shell.Destinations
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Rule

/** Devices of the screenshot matrix (dp). Density is fixed at 2x so every run draws the same pixels. */
object Devices {
	const val PHONE = "w412dp-h915dp-xhdpi"
	const val TABLET_LANDSCAPE = "w1358dp-h906dp-xhdpi"
	const val TABLET_PORTRAIT = "w906dp-h1358dp-xhdpi"
}

/** Base for every screenshot test: one composition, themed, at a font scale, captured to `src/test/snapshots/<group>/<name>`. */
abstract class ScreenshotTest(private val device: String) {
	@get:Rule val compose = createComposeRule()

	protected fun shoot(group: String, name: String, dark: Boolean, fontScale: Float = 1f, before: () -> Unit = {}, path: String? = null, content: @Composable () -> Unit) {
		compose.setContent {
			val d = LocalDensity.current
			CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
				AppTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) { content() }
			}
		}
		before()
		val suffix = (if (dark) "dark" else "light") + (if (fontScale > 1f) "-${(fontScale * 100).toInt()}" else "")
		compose.onRoot().captureRoboImage(path ?: "src/test/snapshots/$group/$device-$name-$suffix.png")
	}
}

/** A screen inside the real adaptive shell. */
@Composable
fun InShell(selected: String, content: @Composable () -> Unit) {
	AdaptiveShell(Destinations.all, selected, onSelect = {}, Modifier.fillMaxSize()) {
		Box(Modifier.fillMaxSize()) { content() }
	}
}

/** The Ask window floated over a dimmed backdrop, as the Ask activity shows it. */
@Composable
fun AskStage(content: @Composable () -> Unit) {
	Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
		Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) { content() }
	}
}
