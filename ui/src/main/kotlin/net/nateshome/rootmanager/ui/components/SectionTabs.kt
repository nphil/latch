package net.nateshome.rootmanager.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.theme.AppMotion
import net.nateshome.rootmanager.ui.theme.tones

/** One section of a screen. [badge] is a short count or mark ("3") shown beside the label. */
data class SectionTab(val id: String, val label: String, val badge: String? = null)

/**
 * The one tab style, for sections inside a screen (Xposed: modules, logs, settings; Discover:
 * browse, repos, updates). One quiet pill; the open section is raised by tone (no underline, no shadow).
 * Equal-width up to four tabs; scrolls when there are more or the text is large.
 */
@Composable
fun SectionTabs(
	tabs: List<SectionTab>,
	selectedId: String,
	onSelect: (String) -> Unit,
	modifier: Modifier = Modifier
) {
	val tones = MaterialTheme.tones
	val scrolling = tabs.size > 4 || LocalDensity.current.fontScale > 1.3f
	val pill = modifier
		.fillMaxWidth()
		.background(tones.track, CircleShape)
		.padding(horizontal = Space.S1)
	val items: @Composable RowScope.() -> Unit = {
		tabs.forEach { t -> Tab(t, t.id == selectedId, if (scrolling) Modifier else Modifier.weight(1f)) { onSelect(t.id) } }
	}
	if (scrolling) {
		Row(pill.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(Space.S1), Alignment.CenterVertically, items)
	} else {
		Row(pill, Arrangement.spacedBy(Space.S1), Alignment.CenterVertically, items)
	}
}

@Composable
private fun Tab(tab: SectionTab, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val tones = MaterialTheme.tones
	val fill by animateColorAsState(if (on) tones.selected else tones.selected.copy(alpha = 0f), AppMotion.effects(), label = "tab fill")
	// A 48 dp touch box around a 40 dp segment.
	val source = remember { MutableInteractionSource() }
	Box(
		modifier
			.heightIn(min = Space.Target)
			.selectable(selected = on, interactionSource = source, indication = null, role = Role.Tab, onClick = onClick)
			.padding(vertical = Space.S1)
			.semantics { if (tab.badge != null) contentDescription = "${tab.label}, ${tab.badge}" },
		contentAlignment = Alignment.Center
	) {
		Row(
			Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(CircleShape).background(fill).indication(source, LocalIndication.current).padding(horizontal = Space.S4),
			Arrangement.spacedBy(Space.S2, Alignment.CenterHorizontally),
			Alignment.CenterVertically
		) {
			Text(
				tab.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
				color = if (on) colors.onSurface else colors.onSurfaceVariant
			)
			if (tab.badge != null) {
				Box(Modifier.heightIn(min = 22.dp).background(if (on) colors.primaryContainer else tones.well, CircleShape).padding(horizontal = Space.S2), Alignment.Center) {
					Text(tab.badge, style = MaterialTheme.typography.labelMedium, color = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant, maxLines = 1)
				}
			}
		}
	}
}
