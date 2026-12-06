package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import net.nateshome.rootmanager.ui.theme.MonoTextStyle
import net.nateshome.rootmanager.ui.theme.status

/** Lines of module or engine output in a monospace well on a tinted surface (never pure black). Follows the tail while lines arrive. */
@Composable
fun ConsoleView(lines: List<String>, modifier: Modifier = Modifier, followTail: Boolean = true) {
	val state = rememberLazyListState()
	LaunchedEffect(lines.size, followTail) {
		if (followTail && lines.isNotEmpty()) state.scrollToItem(lines.lastIndex)
	}
	val status = MaterialTheme.status
	Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest,
		border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))) {
		SelectionContainer {
			LazyColumn(state = state, contentPadding = PaddingValues(Space.S3)) {
				itemsIndexed(lines, key = { i, _ -> i }) { _, line ->
					Text(
						line,
						style = MonoTextStyle,
						color = when {
							line.startsWith("! ") || line.startsWith("E/") -> status.bad
							line.startsWith("W/") -> status.warn
							else -> MaterialTheme.colorScheme.onSurface
						}
					)
				}
			}
		}
	}
}
