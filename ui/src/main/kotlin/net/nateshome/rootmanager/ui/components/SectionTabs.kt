package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Badge
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow

/** One section of a screen. [badge] is a short count or mark ("3") shown beside the label. */
data class SectionTab(val id: String, val label: String, val badge: String? = null)

/**
 * The one tab style, for sections inside a screen (Xposed: modules, logs, settings; Discover:
 * browse, repos, updates). Equal-width up to four tabs; scrolls when there are more or the text is large.
 */
@Composable
fun SectionTabs(
	tabs: List<SectionTab>,
	selectedId: String,
	onSelect: (String) -> Unit,
	modifier: Modifier = Modifier
) {
	val index = tabs.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
	val tab: @Composable (SectionTab, Int) -> Unit = { t, i ->
		Tab(
			selected = i == index,
			onClick = { onSelect(t.id) },
			text = {
				Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
					Text(t.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
					if (t.badge != null) Badge { Text(t.badge) }
				}
			},
			modifier = Modifier.semantics { if (t.badge != null) contentDescription = "${t.label}, ${t.badge}" }
		)
	}
	if (tabs.size > 4 || LocalDensity.current.fontScale > 1.3f) {
		PrimaryScrollableTabRow(selectedTabIndex = index, modifier = modifier, containerColor = Color.Transparent, edgePadding = Space.S2) {
			tabs.forEachIndexed { i, t -> tab(t, i) }
		}
	} else {
		PrimaryTabRow(selectedTabIndex = index, modifier = modifier, containerColor = Color.Transparent) {
			tabs.forEachIndexed { i, t -> tab(t, i) }
		}
	}
}
