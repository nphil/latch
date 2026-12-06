package net.nateshome.rootmanager.app.audit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.ScreenTitle
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Entries newest first, optionally only those from [source]. */
fun auditRows(entries: List<AuditEntry>, source: String?): List<AuditEntry> =
	entries.asReversed().filter { source == null || it.source == source }

/** The sources that appear in [entries], in order of first use, for the filter chips. */
fun auditSources(entries: List<AuditEntry>): List<String> = entries.map { it.source }.distinct().sorted()

/** The audit log: every change the app made, newest first, with a filter by source (root, modules, ask...). */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AuditScreen(
	entries: List<AuditEntry>,
	filter: String?,
	onFilter: (String?) -> Unit,
	onBack: () -> Unit,
	modifier: Modifier = Modifier,
	zone: ZoneId = ZoneId.systemDefault()
) {
	val rows = auditRows(entries, filter)
	val format = DateTimeFormatter.ofPattern("d MMM HH:mm:ss", Locale.getDefault()).withZone(zone)
	BoxWithConstraints(modifier.fillMaxSize()) {
		val side = if (maxWidth >= 720.dp) Space.S6 else Space.S4
		LazyColumn(
			Modifier.fillMaxSize(),
			contentPadding = PaddingValues(horizontal = side, vertical = Space.S4),
			verticalArrangement = Arrangement.spacedBy(Space.S2)
		) {
			item {
				Column(verticalArrangement = Arrangement.spacedBy(Space.S4)) {
					ScreenTitle(
						"Audit log",
						summary = "${entries.size} entries",
						trailing = { IconButton(onClick = onBack, Modifier.size(52.dp)) { Icon(AppIcons.Back, "Back") } }
					)
					FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
						FilterChip(selected = filter == null, onClick = { onFilter(null) }, label = { Text("All") }, modifier = Modifier.heightIn(min = 48.dp))
						auditSources(entries).forEach { source ->
							FilterChip(selected = filter == source, onClick = { onFilter(source) }, label = { Text(source) }, modifier = Modifier.heightIn(min = 48.dp))
						}
					}
				}
			}
			if (rows.isEmpty()) {
				item {
					EmptyState(
						"Nothing logged", if (filter == null) "Changes made in this app show up here." else "No entries from $filter.",
						Modifier.padding(top = Space.S7), icon = AppIcons.Clock
					)
				}
			}
			itemsIndexed(rows, key = { index, _ -> index }) { _, entry ->
				Row(
					Modifier.fillMaxWidth().heightIn(min = 56.dp),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(Space.S3)
				) {
					StatusPill(if (entry.ok) StatusKind.Ok else StatusKind.Bad, if (entry.ok) "Done" else "Failed", labelVisible = false)
					Column(Modifier.weight(1f)) {
						Text(
							listOf(entry.action, entry.target).filter { it.isNotBlank() }.joinToString(" "),
							style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1
						)
						Text(
							listOf(entry.source, format.format(Instant.ofEpochMilli(entry.timeMillis)), entry.detail).filter { it.isNotBlank() }.joinToString(" · "),
							style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1
						)
					}
				}
			}
		}
	}
}
