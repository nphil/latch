package net.nateshome.rootmanager.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring

/**
 * The Expressive motion pair, as springs: [spatial] moves and resizes things (a little
 * overshoot, then settles); [effects] fades and recolours (no overshoot). Retargetable
 * mid-flight, so nothing snaps.
 */
object AppMotion {
	fun <T> spatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)
	fun <T> effects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 1600f)
}
