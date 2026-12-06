package net.nateshome.rootmanager.feature.ask

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.ui.components.Backdrop
import net.nateshome.rootmanager.ui.theme.AppTheme
import net.nateshome.rootmanager.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Devices of the screenshot matrix (dp). Density is fixed at 2x so every run draws the same pixels. */
private object Devices {
	const val PHONE = "w412dp-h915dp-xhdpi"
	const val TABLET_LANDSCAPE = "w1358dp-h906dp-xhdpi"
	const val TABLET_PORTRAIT = "w906dp-h1358dp-xhdpi"
}

/** A stand-in launcher icon: a rounded square with a dot. */
private object FakeIcon : Painter() {
	override val intrinsicSize = Size(96f, 96f)
	override fun DrawScope.onDraw() {
		drawRoundRect(Color(0xFF2E7D32), cornerRadius = CornerRadius(size.minDimension * 0.22f))
		drawCircle(Color.White, radius = size.minDimension * 0.22f)
	}
}

/**
 * The Ask screen (dimmed backdrop, window on top) in its states on fake data, light and dark plus 200% font
 * in light. Captured to `src/test/snapshots/ask/<device>-<name>-<light|dark|light-200>.png`.
 */
abstract class AskScreenshots(private val device: String) {
	@get:Rule val compose = createComposeRule()

	private val apps = FakeData.apps
	private val probe = AppIdentity.of(10357, apps)!!
	private val terminal = AppIdentity.of(10350, apps)!!
	private val files = AppIdentity.of(10322, apps)!!
	private val maps = AppIdentity.of(1010402, apps)!!

	private fun asking(secondsLeft: Int = 24) = AskState(Stage.ASKING, secondsLeft = secondsLeft, remember = true)
	private val allowed = AskState(Stage.ALLOWED, secondsLeft = 27, decision = Decision.ALLOWED_10_MIN)
	private val allowedAlways = AskState(Stage.ALLOWED, secondsLeft = 27, decision = Decision.ALLOWED_ALWAYS)

	private fun shoot(
		name: String,
		app: AppIdentity,
		state: AskState,
		dark: Boolean,
		fontScale: Float = 1f,
		remember: Boolean = true,
		canReopen: Boolean = true,
		icon: Painter? = null,
		brand: Boolean = false,
	) {
		compose.setContent {
			val d = LocalDensity.current
			CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
				AppTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
					Backdrop {
						AskScreen(
							ui = AskUi(app.toRequest(icon), requireNotNull(state.phase(canReopen)), remember),
							onRememberChange = {},
							onChoice = {},
							onReopen = {},
							onClose = {},
							brandMark = if (brand) ({ Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))) }) else null,
						)
					}
				}
			}
		}
		val suffix = (if (dark) "dark" else "light") + (if (fontScale > 1f) "-${(fontScale * 100).toInt()}" else "")
		compose.onRoot().captureRoboImage("src/test/snapshots/ask/$device-$name-$suffix.png")
	}

	@Test fun asking_light() = shoot("asking", probe, asking(), dark = false)
	@Test fun asking_dark() = shoot("asking", probe, asking(), dark = true)
	@Test fun asking_light_200() = shoot("asking", probe, asking(), dark = false, fontScale = 2f)

	@Test fun askingWithIcon_light() = shoot("asking-icon", terminal, asking(), dark = false, icon = FakeIcon, brand = true)
	@Test fun askingWithIcon_dark() = shoot("asking-icon", terminal, asking(), dark = true, icon = FakeIcon, brand = true)

	@Test fun thisTime_light() = shoot("this-time", probe, asking(9), dark = false, remember = false)
	@Test fun thisTime_dark() = shoot("this-time", probe, asking(9), dark = true, remember = false)
	@Test fun thisTime_light_200() = shoot("this-time", probe, asking(9), dark = false, fontScale = 2f, remember = false)

	@Test fun allowed_light() = shoot("allowed", probe, allowed, dark = false)
	@Test fun allowed_dark() = shoot("allowed", probe, allowed, dark = true)
	@Test fun allowed_light_200() = shoot("allowed", probe, allowed, dark = false, fontScale = 2f)
	@Test fun allowedAlwaysNoReopen_light() = shoot("allowed-always", probe, allowedAlways, dark = false, canReopen = false)

	@Test fun sharedUid_light() = shoot("shared-uid", files, asking(), dark = false, icon = FakeIcon)
	@Test fun sharedUid_dark() = shoot("shared-uid", files, asking(), dark = true, icon = FakeIcon)
	@Test fun sharedUid_light_200() = shoot("shared-uid", files, asking(), dark = false, fontScale = 2f, icon = FakeIcon)

	@Test fun secondAndroidUser_light() = shoot("user-10", maps, asking(), dark = false, icon = FakeIcon)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class PhoneAskScreenshots : AskScreenshots("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_LANDSCAPE)
class TabletLandscapeAskScreenshots : AskScreenshots("tablet-landscape")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.TABLET_PORTRAIT)
class TabletPortraitAskScreenshots : AskScreenshots("tablet-portrait")
