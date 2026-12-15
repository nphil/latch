package net.nateshome.rootmanager.ui.theme

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * The motion pair, as springs: [spatial] moves, lifts and resizes things (buttery: about 260 ms to
 * settle, no overshoot); [effects] fades and recolours. Retargetable mid-flight, so nothing snaps.
 */
object AppMotion {
	fun <T> spatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 580f)
	fun <T> effects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 1600f)

	/** A selection marker fading in or out: a short tween that ends exactly at 150 ms (a spring's tail would leave a ghost on the old item). */
	fun <T> indicator(): FiniteAnimationSpec<T> = tween(150, easing = LinearOutSlowInEasing)
}

/**
 * How screens change (M3 motion). Switching top-level place = [fadeThrough]; going one step in =
 * [sharedAxisX] forward; Back = the same slide reversed. [drill] picks between the last two from
 * a depth. Compose scales every tween by the system animator duration scale, so 0 means no motion.
 */
object Motion {
	val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
	private const val SLIDE_MS = 250
	private const val OUT_MS = 90
	private const val IN_MS = 160

	fun fadeThrough(): ContentTransform =
		(fadeIn(tween(IN_MS, OUT_MS, LinearOutSlowInEasing)) + scaleIn(tween(IN_MS + OUT_MS, easing = Emphasized), initialScale = 0.92f)) togetherWith
			fadeOut(tween(OUT_MS, easing = FastOutLinearInEasing))

	fun sharedAxisX(forward: Boolean, offsetPx: Int): ContentTransform {
		val sign = if (forward) 1 else -1
		val enter = slideInHorizontally(tween(SLIDE_MS, easing = Emphasized)) { sign * offsetPx } + fadeIn(tween(IN_MS, OUT_MS, LinearOutSlowInEasing))
		val exit = slideOutHorizontally(tween(SLIDE_MS, easing = Emphasized)) { -sign * offsetPx } + fadeOut(tween(OUT_MS, easing = FastOutLinearInEasing))
		return enter togetherWith exit
	}

	/** Deeper target: slide forward; shallower: slide back; same level: fade through. */
	fun <S> AnimatedContentTransitionScope<S>.drill(depth: (S) -> Int, offsetPx: Int): ContentTransform {
		val from = depth(initialState)
		val to = depth(targetState)
		return if (from == to) fadeThrough() else sharedAxisX(to > from, offsetPx)
	}

	/** The 30dp slide distance of the shared axis, in pixels. */
	@Composable
	fun rememberAxisOffset(): Int {
		val density = LocalDensity.current
		return remember(density) { with(density) { 30.dp.roundToPx() } }
	}
}
