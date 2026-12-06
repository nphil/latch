package net.nateshome.rootmanager.feature.modules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.filter
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.MonoTextStyle
import net.nateshome.rootmanager.ui.theme.status

internal fun AnsiLine.annotated(dark: Boolean): AnnotatedString = buildAnnotatedString {
	append(text)
	for (s in spans) {
		addStyle(
			SpanStyle(
				color = AnsiColorCode.argb(s.fg, dark)?.let { Color(it) } ?: Color.Unspecified,
				background = AnsiColorCode.argb(s.bg, dark)?.let { Color(it) } ?: Color.Unspecified,
				fontWeight = if (s.bold) FontWeight.Bold else null,
				textDecoration = if (s.underline) TextDecoration.Underline else null,
			),
			s.start, s.end,
		)
	}
}

/**
 * Console output with ANSI colours. Follows the tail while lines arrive; scrolling up stops
 * following, and the jump button (or scrolling back to the end) resumes it.
 */
@Composable
fun AnsiConsole(lines: List<AnsiLine>, modifier: Modifier = Modifier) {
	val state = rememberLazyListState()
	var follow by remember { mutableStateOf(true) }
	LaunchedEffect(lines.size, follow) {
		if (follow && lines.isNotEmpty()) state.scrollToItem(lines.lastIndex)
	}
	LaunchedEffect(state) {
		androidx.compose.runtime.snapshotFlow { state.isScrollInProgress }.filter { !it }.collect {
			follow = !state.canScrollForward
		}
	}
	val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
	val bad = MaterialTheme.status.bad
	val normal = MaterialTheme.colorScheme.onSurface
	Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
		Box {
			SelectionContainer {
				LazyColumn(state = state, contentPadding = PaddingValues(Space.S3), modifier = Modifier.fillMaxSize()) {
					itemsIndexed(lines, key = { i, _ -> i }) { _, line ->
						val text = remember(line, dark) { line.annotated(dark) }
						Text(text, style = MonoTextStyle, color = if (line.error) bad else normal)
					}
				}
			}
			if (!follow) {
				FilledTonalIconButton(
					onClick = { follow = true },
					Modifier.align(Alignment.BottomEnd).padding(Space.S3),
				) { Icon(AppIcons.ChevronDown, "Jump to end") }
			}
		}
	}
}

private fun JobPhase.pill(): Triple<StatusKind, String, androidx.compose.ui.graphics.vector.ImageVector> = when (this) {
	JobPhase.Queued -> Triple(StatusKind.Off, "Waiting", AppIcons.Clock)
	JobPhase.Running -> Triple(StatusKind.Info, "Running", AppIcons.Play)
	JobPhase.Done -> Triple(StatusKind.Ok, "Done", AppIcons.Check)
	is JobPhase.Failed -> Triple(StatusKind.Bad, "Failed", AppIcons.Close)
}

/**
 * The full console: title and status, the install queue when there is more than one job, the output,
 * then Save log and Close (and Reboot when an install finished and something waits for a reboot).
 * Leaving while a job runs asks first; the job keeps running either way.
 */
@Composable
fun ConsoleScreen(
	console: ConsoleState,
	rebootPending: Boolean,
	onClose: () -> Unit,
	onSelectJob: (Int) -> Unit,
	onSaveLog: () -> Unit,
	onReboot: () -> Unit,
	modifier: Modifier = Modifier,
) {
	var warn by remember { mutableStateOf(false) }
	val leave = { if (console.running) warn = true else onClose() }
	BackHandler(onBack = leave)
	val job = console.current
	Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
		Column(Modifier.padding(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
				IconButton(onClick = leave) { Icon(AppIcons.Back, "Back") }
				Text(
					job?.title.orEmpty(),
					Modifier.weight(1f),
					style = MaterialTheme.typography.titleLarge,
					color = MaterialTheme.colorScheme.onBackground,
					maxLines = 2,
					overflow = TextOverflow.Ellipsis,
				)
				if (job != null) {
					val (kind, label, glyph) = job.phase.pill()
					StatusPill(kind, label, glyph = glyph)
				}
			}
			if (console.jobs.size > 1) {
				Row(
					Modifier.horizontalScroll(rememberScrollState()),
					horizontalArrangement = Arrangement.spacedBy(Space.S2),
				) {
					console.jobs.forEachIndexed { i, j ->
						FilterChip(
							selected = i == console.selected,
							onClick = { onSelectJob(i) },
							label = { Text(j.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp)) },
							leadingIcon = { Icon(j.phase.pill().third, j.phase.pill().second, Modifier.size(18.dp)) },
						)
					}
				}
			}
			if (job?.phase == JobPhase.Running) LinearProgressIndicator(Modifier.fillMaxWidth())
			AnsiConsole(job?.lines.orEmpty(), Modifier.weight(1f))
			val finished = job?.phase?.finished == true
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				FilledTonalButton(onClick = onSaveLog, Modifier.weight(1f).heightIn(min = 52.dp)) {
					Icon(AppIcons.Download, null, Modifier.size(20.dp))
					Text("Save log", Modifier.padding(start = Space.S2), maxLines = 1)
				}
				if (finished && rebootPending && !console.running) {
					Button(onClick = onReboot, Modifier.weight(1f).heightIn(min = 52.dp)) {
						Icon(AppIcons.Power, null, Modifier.size(20.dp))
						Text("Reboot", Modifier.padding(start = Space.S2), maxLines = 1)
					}
				}
				if (finished) {
					FilledTonalButton(onClick = leave, Modifier.weight(1f).heightIn(min = 52.dp)) {
						Icon(AppIcons.Check, null, Modifier.size(20.dp))
						Text("Close", Modifier.padding(start = Space.S2), maxLines = 1)
					}
				}
			}
		}
	}
	if (warn) {
		AlertDialog(
			onDismissRequest = { warn = false },
			icon = { Icon(AppIcons.Warning, null, tint = MaterialTheme.status.warn) },
			title = { Text("Still running") },
			text = { Text("Leaving does not stop it. Open it again from the list.") },
			confirmButton = { TextButton(onClick = { warn = false }) { Text("Stay") } },
			dismissButton = { TextButton(onClick = { warn = false; onClose() }) { Text("Leave") } },
		)
	}
}
