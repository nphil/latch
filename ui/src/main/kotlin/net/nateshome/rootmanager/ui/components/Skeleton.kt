package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.theme.tones

/**
 * A quiet placeholder where a value will go, for the one moment nothing has been read yet (the very first run).
 * Sized like the text it stands in for, so the real value lands without moving anything. Still, never animated:
 * motion on a placeholder reads as "stuck".
 */
@Composable
fun SkeletonBar(width: Dp, modifier: Modifier = Modifier, height: Dp = 14.dp) {
	Box(modifier.width(width).height(height).background(MaterialTheme.tones.well, CircleShape))
}
