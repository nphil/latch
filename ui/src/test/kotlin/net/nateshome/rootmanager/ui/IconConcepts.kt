package net.nateshome.rootmanager.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.nateshome.rootmanager.core.Brand
import net.nateshome.rootmanager.ui.R
import net.nateshome.rootmanager.ui.screens.AskPhase
import net.nateshome.rootmanager.ui.screens.AskRequest
import net.nateshome.rootmanager.ui.screens.AskWindow
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One icon concept: its three layers from `brand/res`. */
enum class Concept(val slug: String, val backdrop: Color, val bg: Int, val fg: Int, val mono: Int) {
	A("concept-a", Color(0xFF3D6A8A), R.drawable.concept_a_background, R.drawable.concept_a_foreground, R.drawable.concept_a_monochrome),
	B("concept-b", Color(0xFF17222B), R.drawable.concept_b_background, R.drawable.concept_b_foreground, R.drawable.concept_b_monochrome),
	C("concept-c", Color(0xFFEAF0F4), R.drawable.concept_c_background, R.drawable.concept_c_foreground, R.drawable.concept_c_monochrome)
}

/**
 * Draws an adaptive icon the way a launcher does: layers are 108dp canvases, the mask shows the
 * middle 72dp. [themed] shows the monochrome layer on the theme's container, as themed icons do.
 */
@Composable
fun AdaptiveIcon(concept: Concept, size: Dp, mask: Shape, themed: Boolean = false) {
	val layer = size * 1.5f
	Box(Modifier.size(size).clip(mask), contentAlignment = Alignment.Center) {
		if (themed) {
			Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer))
			Image(
				painterResource(concept.mono), null, Modifier.requiredSize(layer),
				colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimaryContainer)
			)
		} else {
			Image(painterResource(concept.bg), null, Modifier.requiredSize(layer))
			Image(painterResource(concept.fg), null, Modifier.requiredSize(layer))
		}
	}
}

private val squircle = RoundedCornerShape(30)

@Composable
private fun HomeTile(label: String, icon: @Composable () -> Unit) {
	Column(Modifier.size(76.dp, 92.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
		icon()
		Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1)
	}
}

@Composable
private fun PlainApp(tint: Color) {
	Box(Modifier.size(58.dp).clip(squircle).background(tint))
}

/** A launcher screen: wallpaper, a row of neutral apps, the concept in colour and themed, and a dock. */
@Composable
fun MockHomeScreen(concept: Concept) {
	val neutral = listOf(Color(0xFF8E9AAF), Color(0xFFB8A9C9), Color(0xFF9DB4A0), Color(0xFFD4A5A5), Color(0xFF9CB4CC), Color(0xFFC9B79C), Color(0xFFA0A0B8))
	Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1B2A41), Color(0xFF324A5F), Color(0xFF5C4B73))))) {
		Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
			Text("9:41", color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(bottom = 32.dp))
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
				HomeTile("Phone") { PlainApp(neutral[0]) }
				HomeTile("Camera") { PlainApp(neutral[1]) }
				HomeTile(Brand.name) { AdaptiveIcon(concept, 58.dp, squircle) }
				HomeTile("Notes") { PlainApp(neutral[2]) }
			}
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
				HomeTile("Maps") { PlainApp(neutral[3]) }
				HomeTile("Photos") { PlainApp(neutral[4]) }
				HomeTile("Themed") { AdaptiveIcon(concept, 58.dp, squircle, themed = true) }
				HomeTile("Files") { PlainApp(neutral[5]) }
			}
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
				HomeTile("Circle") { AdaptiveIcon(concept, 58.dp, CircleShape) }
				HomeTile("Clock") { PlainApp(neutral[6]) }
			}
		}
		Row(
			Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Color.White.copy(alpha = 0.18f)).padding(14.dp),
			horizontalArrangement = Arrangement.SpaceEvenly
		) {
			PlainApp(neutral[0]); PlainApp(neutral[1]); AdaptiveIcon(concept, 58.dp, squircle); PlainApp(neutral[4])
		}
	}
}

/** The 1280x640 social banner: the icon, the name and the tagline from brand.properties. */
@Composable
fun GithubBanner(concept: Concept) {
	Box(
		Modifier.fillMaxSize().background(Brush.linearGradient(listOf(lerp(concept.backdrop, Color.Black, 0.7f), MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background))),
		contentAlignment = Alignment.Center
	) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(56.dp)) {
			Box(Modifier.shadow(24.dp, squircle)) { AdaptiveIcon(concept, 280.dp, squircle) }
			Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
				Text(Brand.name, fontSize = 124.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
				Text(Brand.tagline, fontSize = 34.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
			}
		}
	}
}

private val iconAsk = AskRequest("Probe", "com.example.probe", 10357)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = Devices.PHONE)
class IconConceptsOnPhone : ScreenshotTest("phone") {
	private fun home(c: Concept) = shoot("icons", "${c.slug}-home", dark = true) { MockHomeScreen(c) }

	private fun ask(c: Concept) = shoot("icons", "${c.slug}-ask", dark = false) {
		AskStage {
			AskWindow(
				iconAsk, AskPhase.Asking(secondsLeft = 24), remember = false, onRememberChange = {}, onChoice = {}, onReopen = {}, onClose = {},
				brandMark = { AdaptiveIcon(c, 28.dp, squircle) }
			)
		}
	}

	@Test fun a_home() = home(Concept.A)
	@Test fun b_home() = home(Concept.B)
	@Test fun c_home() = home(Concept.C)
	@Test fun a_ask() = ask(Concept.A)
	@Test fun b_ask() = ask(Concept.B)
	@Test fun c_ask() = ask(Concept.C)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h640dp-mdpi")
class IconConceptsOnBanner : ScreenshotTest("banner") {
	private fun banner(c: Concept) = shoot("icons", "${c.slug}-github-banner", dark = true) { GithubBanner(c) }

	@Test fun a() = banner(Concept.A)
	@Test fun b() = banner(Concept.B)
	@Test fun c() = banner(Concept.C)
}
