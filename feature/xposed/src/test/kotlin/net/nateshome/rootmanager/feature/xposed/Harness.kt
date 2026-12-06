package net.nateshome.rootmanager.feature.xposed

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.core.fake.FakeInstalledApps
import net.nateshome.rootmanager.core.shell.ShellEvent
import net.nateshome.rootmanager.core.xposed.FrameworkCapability
import net.nateshome.rootmanager.core.xposed.LogKind
import net.nateshome.rootmanager.core.xposed.XposedFramework
import net.nateshome.rootmanager.ui.shell.AdaptiveShell
import net.nateshome.rootmanager.ui.shell.Destinations
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Rule
import java.io.File

/** Devices of the screenshot matrix (dp), density fixed at 2x. */
object Devices {
	const val PHONE = "w412dp-h915dp-xhdpi"
	const val TABLET_LANDSCAPE = "w1358dp-h906dp-xhdpi"
	const val TABLET_PORTRAIT = "w906dp-h1358dp-xhdpi"
}

/** Log with a warning and an error naming a module, around the fake daemon's own lines. */
val testLog = FakeData.vectorLog + listOf(
	"[ 2026-12-05T15:35:07.310 W/Vector ] module com.example.app4 has no scope",
	"[ 2026-12-05T15:35:08.004 E/Vector ] module com.example.app5 failed to load: NoSuchMethodError",
)

/** [FakeFramework] with a log that has an error line in it. */
class LoggedFramework(val fake: FakeFramework, private val lines: List<String> = testLog) : XposedFramework by fake {
	override suspend fun readLog(kind: LogKind): Outcome<List<String>> = Outcome.ok(lines)
	override fun followLog(kind: LogKind): Flow<ShellEvent> = flow {
		lines.forEach { emit(ShellEvent.Line(it)) }
		emit(ShellEvent.Exit(0))
	}
}

/** Hints for module `com.example.app2`: asks for four apps, can auto-add, one game. */
class TestHints(
	private val recommended: Map<String, List<String>> = mapOf(
		"com.example.app2" to listOf("system", "com.android.settings", "com.example.bank", "com.example.maps", "com.android.phone"),
	),
	private val static: Set<String> = emptySet(),
	private var autoAdd: Boolean? = false,
) : XposedHints {
	override suspend fun recommendedScope(module: String) = recommended[module]
	override suspend fun isStaticScope(module: String) = module in static
	override fun isGame(packageName: String) = packageName == "com.example.probe"
	override suspend fun autoAdd(module: String) = autoAdd
	override suspend fun setAutoAdd(module: String, enabled: Boolean): Outcome<Unit> { autoAdd = enabled; return Outcome.unit }
}

object Fixtures {
	private val systemApps = listOf(
		AppInfo("com.android.systemui", "System UI", 10010, isSystem = true, installTime = 10),
		AppInfo("com.android.camera", "Camera", 10011, isSystem = true, installTime = 11),
		AppInfo("com.android.phone", "Phone", 1001, isSystem = true, installTime = 12),
		AppInfo("com.android.thememanager", "Themes", 10012, isSystem = true, installTime = 13),
	)

	/** Module apps, minus `app6` (so it shows as missing). */
	private val moduleApps = FakeData.xModules.filter { it.packageName != "com.example.app6" }.mapIndexed { i, m ->
		AppInfo(m.packageName, listOf("Hook Pack", "Status Tweaks", "Call Helper", "Quiet Mode", "Theme Engine", "Camera Plus", "Gesture Kit")[i % 7], m.uid, installTime = 600L + i)
	}

	val apps: List<AppInfo> = FakeData.apps + systemApps + moduleApps

	fun audit(): AuditLog = AuditLog(File.createTempFile("xposed-audit", ".jsonl").also { it.deleteOnExit() })

	fun env(
		framework: XposedFramework = LoggedFramework(FakeFramework()),
		hints: XposedHints = TestHints(),
		installed: InstalledApps = FakeInstalledApps(apps),
		callbacks: XposedCallbacks = XposedCallbacks(onSoftReboot = {}),
	) = XposedEnvironment(framework, installed, audit(), callbacks, hints, clockMillis = { 42L })

	/** View models on a scope that runs inline, so state is ready when the constructor returns. */
	fun inline() = CoroutineScope(Dispatchers.Unconfined)
}

/** Waits (up to 5 s) for [cond]: audit writes finish on another thread. */
fun eventually(cond: () -> Boolean) = runBlocking {
	repeat(500) { if (cond()) return@runBlocking; delay(10) }
	check(cond()) { "condition not met in time" }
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
	AdaptiveShell(Destinations.all, XposedDestinations.ID, onSelect = {}, Modifier.fillMaxSize()) {
		Box(Modifier.fillMaxSize()) { content() }
	}
}
