package net.nateshome.rootmanager.feature.modules

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.ui.shell.AdaptiveShell
import net.nateshome.rootmanager.ui.shell.Destinations
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Rule

/** Devices of the screenshot matrix (dp), density fixed at 2x. */
object Devices {
	const val PHONE = "w412dp-h915dp-xhdpi"
	const val TABLET_LANDSCAPE = "w1358dp-h906dp-xhdpi"
	const val TABLET_PORTRAIT = "w906dp-h1358dp-xhdpi"
}

object Fixtures {
	private val engine = FakeEngine()
	private val framework = FakeFramework()

	fun items(): List<ModuleItem> = runBlocking {
		moduleItems(engine.modules().getOrThrow(), framework.modules().getOrThrow(), FakeData.moduleUpdates, scopeCounts = FakeData.xScopes.mapValues { it.value.size })
	}

	fun state(filter: ModuleFilter = ModuleFilter.ALL, rebootPending: Boolean = false) = ModulesState(
		items = items(), filter = filter, hasFramework = true, rebootPending = rebootPending,
		canUpdate = true, canOpenWebUi = true, canOpenScope = true, canBrowse = true,
	)

	private fun lines(vararg raw: String, error: Boolean = false): List<AnsiLine> {
		val d = AnsiDecoder()
		return raw.map { d.decode(it, error) }
	}

	private val installLog = lines(
		"- Copying zip to temp directory",
		"- Installing StevenBlock",
		"\u001B[1;32m✔\u001B[0m Extracting module files",
		"\u001B[33mWarning:\u001B[0m replacing existing hosts",
		"- Setting permissions",
	)

	fun job(id: Int, title: String, phase: JobPhase, lines: List<AnsiLine> = installLog) =
		ConsoleJob(id, title, JobKind.INSTALL, phase, lines)

	val running = ConsoleState(listOf(job(1, "StevenBlock.zip", JobPhase.Running, installLog.take(3))), open = true)
	val done = ConsoleState(listOf(job(1, "StevenBlock.zip", JobPhase.Done, installLog + lines("- Done"))), open = true)
	val failed = ConsoleState(
		listOf(
			job(
				1, "StevenBlock.zip", JobPhase.Failed(1),
				installLog.take(2) + lines("! Unzip error", "! Module is not valid", error = true),
			),
		),
		open = true,
	)
	val queue = ConsoleState(
		listOf(
			job(1, "StevenBlock.zip", JobPhase.Done, installLog + lines("- Done")),
			job(2, "Encore-5.2.2.zip", JobPhase.Running, installLog.take(3)),
			job(3, "QS-Icon-Fix.zip", JobPhase.Queued, emptyList()),
		),
		open = true, selected = 1,
	)
}

/** One composition, themed, captured to `src/test/snapshots/<group>/<device>-<name>-<mode>.png`. */
abstract class ScreenshotTest(private val device: String) {
	@get:Rule val compose = createComposeRule()

	protected fun shoot(group: String, name: String, dark: Boolean, fontScale: Float = 1f, content: @Composable () -> Unit) {
		compose.setContent {
			val d = LocalDensity.current
			CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
				AppTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) { content() }
			}
		}
		val suffix = (if (dark) "dark" else "light") + (if (fontScale > 1f) "-${(fontScale * 100).toInt()}" else "")
		compose.onRoot().captureRoboImage("src/test/snapshots/$group/$device-$name-$suffix.png")
	}
}

@Composable
fun InShell(content: @Composable () -> Unit) {
	AdaptiveShell(Destinations.all, Destinations.MODULES, onSelect = {}, Modifier.fillMaxSize()) {
		Box(Modifier.fillMaxSize()) { content() }
	}
}
