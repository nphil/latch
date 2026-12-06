package net.nateshome.rootmanager.ui.components

import androidx.compose.ui.unit.dp

/** The one spacing scale. Cards and rows keep at least [Inset] from their content (Lucent rule 13). */
object Space {
	val S1 = 4.dp
	val S2 = 8.dp
	val S3 = 12.dp
	val S4 = 16.dp
	val S5 = 20.dp
	val S6 = 24.dp
	val S7 = 32.dp
	val S8 = 48.dp

	/** Inner inset of every card and row. */
	val Inset = S4

	/** Smallest touch target. */
	val Target = 48.dp
}
